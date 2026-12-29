package com.fileshare.transfer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fileshare.contracts.config.AppConfig;
import com.fileshare.contracts.model.FileMetadata;
import com.fileshare.contracts.model.Peer;
import com.fileshare.contracts.model.TransferSession;
import com.fileshare.contracts.model.TransferStatus;
import com.fileshare.contracts.port.ApprovalDecision;
import com.fileshare.contracts.port.FileService;
import com.fileshare.contracts.port.PeerConnection;
import com.fileshare.contracts.port.TaskRunner;
import com.fileshare.contracts.port.TransferTransport;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** Sender and receiver engines in one JVM, connected through real loopback sockets. */
@Timeout(20)
class NetworkTransferEngineTest {

    @TempDir
    Path dir;

    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final InMemoryTransferStore sendStore = new InMemoryTransferStore();
    private final InMemoryTransferStore receiveStore = new InMemoryTransferStore();
    private final SocketTransport receiverTransport = new SocketTransport();
    private NetworkTransferEngine sender;
    private NetworkTransferEngine receiver;
    private Path source;
    private Peer peer;
    private byte[] data;

    @BeforeEach
    void setUp() throws Exception {
        data = new byte[200_000];
        new Random(28).nextBytes(data);
        source = Files.write(dir.resolve("source.bin"), data);
        sender = engine(sendStore, new SocketTransport(), 5_000);
        receiver = engine(receiveStore, receiverTransport, 5_000);
        receiver.start();
        peer = Peer.manual("127.0.0.1", receiverTransport.boundPort(), "receiver");
    }

    @AfterEach
    void tearDown() {
        sender.stop();
        receiver.stop();
        pool.shutdownNow();
    }

    @Test
    void transfersFileEndToEnd() throws Exception {
        receiver.setIncomingRequestHandler((file, from) -> ApprovalDecision.accept(dir.resolve("in")));

        TransferSession session = sender.send(peer, source);

        await(session, sendStore);
        assertEquals(TransferStatus.COMPLETED, session.status());
        assertArrayEquals(data, Files.readAllBytes(dir.resolve("in").resolve("source.bin")));
    }

    @Test
    void rejectionReachesTheSenderWithItsReason() throws Exception {
        receiver.setIncomingRequestHandler((file, from) -> ApprovalDecision.reject("No thanks"));

        TransferSession session = sender.send(peer, source);

        await(session, sendStore);
        assertEquals(TransferStatus.REJECTED, session.status());
        assertEquals("No thanks", session.message().orElseThrow());
    }

    @Test
    void unansweredRequestTimesOutAsRejected() throws Exception {
        receiver.stop();
        receiver = engine(receiveStore, receiverTransport, 200);
        receiver.setIncomingRequestHandler((file, from) -> {
            sleep(10_000);
            return ApprovalDecision.accept(dir);
        });
        receiver.start();
        peer = Peer.manual("127.0.0.1", receiverTransport.boundPort(), "receiver");

        TransferSession session = sender.send(peer, source);

        await(session, sendStore);
        assertEquals(TransferStatus.REJECTED, session.status());
    }

    @Test
    void cancelWhileAwaitingApprovalCancelsBothSides() throws Exception {
        CountDownLatch asked = new CountDownLatch(1);
        CountDownLatch answer = new CountDownLatch(1);
        receiver.setIncomingRequestHandler((file, from) -> {
            asked.countDown();
            try {
                answer.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return ApprovalDecision.accept(dir.resolve("in"));
        });
        TransferSession session = sender.send(peer, source);
        asked.await();

        sender.cancel(session.transferId());
        sleep(100);
        answer.countDown();

        await(session, sendStore);
        TransferSession received = receiveStore.all().get(0);
        await(received, receiveStore);
        assertEquals(TransferStatus.CANCELLED, session.status());
        assertEquals(TransferStatus.CANCELLED, received.status());
    }

    @Test
    void unreachablePeerFails() throws Exception {
        receiver.stop();

        TransferSession session = sender.send(peer, source);

        await(session, sendStore);
        assertEquals(TransferStatus.FAILED, session.status());
    }

    private NetworkTransferEngine engine(InMemoryTransferStore store, TransferTransport transport, long timeoutMs) {
        AppConfig config = AppConfig.defaults();
        TaskRunner runner = new TaskRunner() {
            @Override public Future<?> submit(Runnable task) { return pool.submit(task); }
            @Override public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, long delay, long period) {
                throw new UnsupportedOperationException();
            }
            @Override public void shutdown() { pool.shutdownNow(); }
        };
        return new NetworkTransferEngine(config, runner, store, new TestFiles(), transport, timeoutMs);
    }

    private static void await(TransferSession session, InMemoryTransferStore store) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!session.status().isTerminal() && System.nanoTime() < deadline) {
            sleep(10);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Same behaviour as the shared test file service, plus describe(). */
    private static final class TestFiles implements FileService {
        private final FileService shared = new UploadDownloadLoopbackTest.LocalFiles();

        @Override public FileMetadata describe(Path file, String id) throws IOException {
            try {
                byte[] bytes = Files.readAllBytes(file);
                String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
                return new FileMetadata(id, file.getFileName().toString(), bytes.length, hash);
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override public ChunkReader openChunkReader(Path file, int size) throws IOException {
            return shared.openChunkReader(file, size);
        }

        @Override public Path partFileFor(Path dir, String name) throws IOException {
            return shared.partFileFor(dir, name);
        }

        @Override public Path finalizeDownload(Path part, Path dir, String name) throws IOException {
            return shared.finalizeDownload(part, dir, name);
        }

        @Override public void confirmFinalizedDownload(Path file) throws IOException {
            shared.confirmFinalizedDownload(file);
        }

        @Override public void rollbackFinalizedDownload(Path file) throws IOException {
            shared.rollbackFinalizedDownload(file);
        }

        @Override public void deletePartFile(Path part) {
            shared.deletePartFile(part);
        }
    }

    /** Test-only transport; transfer must not depend on the network module. */
    private final class SocketTransport implements TransferTransport {
        private volatile ServerSocket server;

        @Override public void start(Consumer<PeerConnection> handler) throws IOException {
            ServerSocket opened = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
            server = opened;
            pool.submit(() -> {
                while (!opened.isClosed()) {
                    try {
                        Socket socket = opened.accept();
                        pool.submit(() -> handler.accept(new UploadDownloadLoopbackTest.SocketConnection(socket)));
                    } catch (IOException e) {
                        return;
                    }
                }
            });
        }

        @Override public void stop() {
            try {
                if (server != null) {
                    server.close();
                }
            } catch (IOException ignored) {
                // test teardown
            }
        }

        @Override public PeerConnection connect(InetAddress address, int port, int timeoutMs) throws IOException {
            return new UploadDownloadLoopbackTest.SocketConnection(new Socket(address, port));
        }

        @Override public int boundPort() { return server.getLocalPort(); }
    }
}
