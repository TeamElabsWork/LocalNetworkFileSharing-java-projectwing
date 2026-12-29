package com.fileshare.transfer;

import com.fileshare.contracts.config.AppConfig;
import com.fileshare.contracts.model.FileMetadata;
import com.fileshare.contracts.model.Peer;
import com.fileshare.contracts.model.TransferDirection;
import com.fileshare.contracts.model.TransferSession;
import com.fileshare.contracts.model.TransferStatus;
import com.fileshare.contracts.port.ApprovalDecision;
import com.fileshare.contracts.port.FileService;
import com.fileshare.contracts.port.IncomingRequestHandler;
import com.fileshare.contracts.port.PeerConnection;
import com.fileshare.contracts.port.TaskRunner;
import com.fileshare.contracts.port.TransferEngine;
import com.fileshare.contracts.port.TransferStore;
import com.fileshare.contracts.port.TransferTransport;
import com.fileshare.contracts.protocol.MessageType;
import com.fileshare.contracts.protocol.ProtocolException;
import com.fileshare.contracts.protocol.ProtocolMessage;

import java.io.IOException;
import java.util.concurrent.FutureTask;
import java.nio.file.NoSuchFileException;
import java.net.SocketTimeoutException;
import java.io.OutputStream;
import java.io.InputStream;
import java.io.FilterInputStream;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * REAL backend ("network"). Outgoing: describe the file, connect, send TRANSFER_REQUEST, wait for the decision, run an
 * {@link UploadTask}. Incoming: validate the request, ask the {@link IncomingRequestHandler}, reply ACCEPT/REJECT, run
 * a {@link DownloadTask}. Select with {@code backend.engine=network}.
 */
public class NetworkTransferEngine implements TransferEngine {

    private static final int CONNECT_TIMEOUT_MS = 5_000;
    /** Just under the sender's 60 s deadline, so that our TRANSFER_REJECT still reaches it. */
    static final long DEFAULT_APPROVAL_TIMEOUT_MS = 55_000;

    private static final String UNHASHED = "0".repeat(64);
    private static final long DATA_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(30);

    private final AppConfig config;
    private final TaskRunner executor;
    private final TransferStore store;
    private final FileService files;
    private final TransferTransport transport;
    private final long approvalTimeoutMs;
    private final Map<String, Active> active = new ConcurrentHashMap<>();
    private volatile IncomingRequestHandler handler =
            (file, sender) -> ApprovalDecision.reject("No handler installed");

    public NetworkTransferEngine(AppConfig config, TaskRunner executor, TransferStore store, FileService files,
                                 TransferTransport transport) {
        this(config, executor, store, files, transport, DEFAULT_APPROVAL_TIMEOUT_MS);
    }

    public NetworkTransferEngine(AppConfig config, TaskRunner executor, TransferStore store, FileService files,
                                 TransferTransport transport, long approvalTimeoutMs) {
        if (approvalTimeoutMs <= 0) {
            throw new IllegalArgumentException("approvalTimeoutMs must be positive");
        }
        this.config = config;
        this.executor = executor;
        this.store = store;
        this.files = files;
        this.transport = transport;
        this.approvalTimeoutMs = approvalTimeoutMs;
    }

    @Override
    public void start() throws IOException {
        transport.start(this::handleIncoming);
    }

    @Override
    public void stop() {
        // Cancel first: stopping the transport closes connections, which would record FAILED instead.
        active.keySet().forEach(this::cancel);
        transport.stop();
    }

    @Override
    public void setIncomingRequestHandler(IncomingRequestHandler newHandler) {
        this.handler = newHandler;
    }

    @Override
    public TransferSession send(Peer peer, Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            throw new NoSuchFileException(file.toString(), null, "Not a readable file");
        }
        // Hashing reads the whole file, so it happens on the worker. Until then the session's hash is a placeholder.
        FileMetadata metadata = new FileMetadata(UUID.randomUUID().toString(), file.getFileName().toString(),
                Files.size(file), UNHASHED);
        TransferSession session = new TransferSession(metadata, peer, TransferDirection.UPLOAD);
        Active transfer = new Active(session);
        active.put(session.transferId(), transfer);
        try {
            store.register(session);
            transfer.task = executor.submit(() -> upload(transfer, peer, file));
        } catch (RuntimeException e) {
            active.remove(session.transferId());
            fail(session, "Could not start transfer: " + e.getMessage());
        }
        return session;
    }

    @Override
    public void cancel(String transferId) {
        Active transfer = active.get(transferId);
        if (transfer == null || transfer.session.status().isTerminal()) {
            return;
        }
        synchronized (transfer) {
            transfer.cancelled = true;
            if (transfer.decisionPending) {
                // A framed CANCEL is only legal before ACCEPT/REJECT (protocol section 5).
                trySend(transfer.connection, ProtocolMessage.cancel(transferId, "Cancelled by user"));
                transfer.decisionPending = false;
            }
        }
        store.transition(transfer.session, TransferStatus.CANCELLED);
        if (transfer.connection != null) {
            transfer.connection.close();
        }
        if (transfer.task != null) {
            transfer.task.cancel(true);
        }
        if (transfer.session.direction() == TransferDirection.UPLOAD) {
            // A task cancelled before it started never reaches its own cleanup.
            active.remove(transferId, transfer);
        }
    }

    private void upload(Active transfer, Peer peer, Path file) {
        TransferSession session = transfer.session;
        try {
            if (!store.transition(session, TransferStatus.CONNECTING)) {
                return;
            }
            FileMetadata offered = files.describe(file, session.transferId());
            if (offered.sizeBytes() != session.file().sizeBytes()) {
                throw new IOException("File changed before it could be sent");
            }
            if (session.status().isTerminal()) {
                return;
            }
            try (PeerConnection connection =
                         transport.connect(peer.address(), peer.tcpPort(), CONNECT_TIMEOUT_MS)) {
                transfer.connection = connection;
                synchronized (transfer) {
                    if (transfer.cancelled) {
                        return;
                    }
                    connection.send(ProtocolMessage.request(offered));
                    transfer.decisionPending = true;
                }
                ProtocolMessage reply = connection.receive();
                synchronized (transfer) {
                    transfer.decisionPending = false;
                    if (transfer.cancelled) {
                        return;
                    }
                }
                if (!reply.transferId().equals(session.transferId())) {
                    throw new IOException("Transfer ID mismatch");
                }
                reply.validate();
                switch (reply.type()) {
                    case TRANSFER_ACCEPT -> new UploadTask(
                            session, connection, file, config.bufferSizeBytes(), store, files, offered).run();
                    case TRANSFER_REJECT -> {
                        session.setMessage(reply.rejectionReason());
                        store.transition(session, TransferStatus.REJECTED);
                    }
                    case CANCEL -> store.transition(session, TransferStatus.CANCELLED);
                    default -> throw new IOException("Unexpected reply: " + reply.type());
                }
            }
        } catch (IOException | ProtocolException | RuntimeException e) {
            fail(session, "Upload failed: " + e.getMessage());
        } finally {
            active.remove(session.transferId());
        }
    }

    /** Runs on the transport's worker and returns only when done: the server closes the connection afterwards. */
    private void handleIncoming(PeerConnection connection) {
        Active transfer = null;
        try (connection) {
            ProtocolMessage request = connection.receive();
            // Validates the ID, the file name (no path parts), the size format and the hash.
            FileMetadata metadata = request.toFileMetadata();
            TransferSession session = new TransferSession(metadata, null, TransferDirection.DOWNLOAD);
            Active incoming = new Active(session);
            incoming.connection = connection;
            incoming.decisionPending = true;
            if (active.putIfAbsent(session.transferId(), incoming) != null) {
                return;
            }
            transfer = incoming;
            store.register(session);
            receiveFile(transfer);
        } catch (IOException | ProtocolException | RuntimeException e) {
            if (transfer != null) {
                fail(transfer.session, "Download failed: " + e.getMessage());
            } else {
                System.getLogger(NetworkTransferEngine.class.getName())
                        .log(System.Logger.Level.WARNING, "Ignored invalid incoming request", e);
            }
        } finally {
            if (transfer != null) {
                active.remove(transfer.session.transferId(), transfer);
            }
        }
    }

    private void receiveFile(Active transfer) throws IOException, ProtocolException {
        TransferSession session = transfer.session;
        PeerConnection connection = transfer.connection;

        // The only thing a sender may do before our answer is CANCEL, so listen while the user decides. An empty file
        // has no raw bytes (the next byte belongs to TRANSFER_COMPLETE); DownloadTask reads any CANCEL there.
        FutureTask<Integer> firstByte = null;
        if (session.file().sizeBytes() > 0) {
            InputStream input = connection.rawInput();
            firstByte = new FutureTask<>(() -> watch(transfer, input));
            executor.submit(firstByte);
        }

        long limit = config.maxFileSizeBytes();
        ApprovalDecision decision = limit > 0 && session.file().sizeBytes() > limit
                ? ApprovalDecision.reject("File too large")
                : askUser(transfer);

        Path directory = null;
        if (decision.accepted()) {
            directory = decision.destinationDir() == null ? config.downloadDir() : decision.destinationDir();
            Files.createDirectories(directory);
        }

        // Deciding and answering are one step: a byte that arrives before the answer is sent must be a CANCEL.
        synchronized (transfer) {
            if (transfer.cancelled) {
                return;
            }
            transfer.decisionPending = false;
            if (!decision.accepted()) {
                String reason = decision.reason() == null || decision.reason().isBlank()
                        ? "Rejected by user" : decision.reason();
                connection.send(ProtocolMessage.reject(session.transferId(), reason));
                session.setMessage(reason);
                store.transition(session, TransferStatus.REJECTED);
                return;
            }
            transfer.acceptedAtNanos = System.nanoTime();
            connection.send(ProtocolMessage.accept(session.transferId()));
        }

        PeerConnection data = firstByte == null ? connection : new PrefixedConnection(connection, firstByte);
        new DownloadTask(session, data, files, directory, config.bufferSizeBytes(), store).run();
    }

    /**
     * Blocks for the sender's next byte. Before our answer it means the sender cancelled or disconnected; after
     * TRANSFER_ACCEPT it is the first byte of the file and is handed to the download.
     */
    private int watch(Active transfer, InputStream input) throws IOException {
        int next;
        while (true) {
            try {
                next = input.read();
                break;
            } catch (SocketTimeoutException e) {
                // Silence is normal while the user decides.
                synchronized (transfer) {
                    if (!transfer.decisionPending
                            && System.nanoTime() - transfer.acceptedAtNanos >= DATA_TIMEOUT_NANOS) {
                        throw e;
                    }
                }
            } catch (IOException e) {
                senderLeft(transfer, -1);
                throw e;
            }
        }
        senderLeft(transfer, next);
        return next;
    }

    private void senderLeft(Active transfer, int next) {
        synchronized (transfer) {
            if (!transfer.decisionPending || transfer.cancelled) {
                return;
            }
            transfer.decisionPending = false;
            transfer.cancelled = true;
        }
        // TCP delivers the CANCEL frame as bytes; the in-memory transport queues it and just ends the byte stream.
        if (next >= 0 || queuedCancel(transfer.connection)) {
            store.transition(transfer.session, TransferStatus.CANCELLED);
        } else {
            fail(transfer.session, "Sender disconnected");
        }
        Future<?> prompt = transfer.task;
        if (prompt != null) {
            prompt.cancel(true);
        }
    }

    private static boolean queuedCancel(PeerConnection connection) {
        try {
            return connection.receive().type() == MessageType.CANCEL;
        } catch (IOException | ProtocolException e) {
            return false;
        }
    }

    private ApprovalDecision askUser(Active transfer) throws IOException {
        InetAddress sender = senderAddress(transfer.connection.remoteDescription());
        ApprovalDecision[] answer = new ApprovalDecision[1];
        IncomingRequestHandler current = handler;
        Future<?> prompt = executor.submit(
                () -> answer[0] = current.onIncomingRequest(transfer.session.file(), sender));
        synchronized (transfer) {
            transfer.task = prompt;
            if (transfer.cancelled) {
                prompt.cancel(true);
            }
        }
        try {
            prompt.get(approvalTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            prompt.cancel(true);
            return ApprovalDecision.reject("Acceptance timed out");
        } catch (java.util.concurrent.CancellationException e) {
            return ApprovalDecision.reject("Cancelled");
        } catch (ExecutionException e) {
            throw new IOException("Approval handler failed", e.getCause());
        } catch (InterruptedException e) {
            prompt.cancel(true);
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for approval", e);
        } finally {
            transfer.task = null;
        }
        return answer[0] == null ? ApprovalDecision.reject("No decision") : answer[0];
    }

    /**
     * {@link PeerConnection} exposes only a description such as "/192.168.1.5:50000". Only IP literals are parsed
     * (no DNS lookup); anything else (the in-memory transport) is reported as loopback.
     */
    static InetAddress senderAddress(String description) {
        String text = description.substring(description.indexOf('/') + 1);
        int colon = text.lastIndexOf(':');
        String host = colon < 0 ? text : text.substring(0, colon);
        host = host.replace("[", "").replace("]", "");
        if (host.matches("[0-9.]+") || (host.contains(":") && host.matches("[0-9a-fA-F:.%\\w]+"))) {
            try {
                return InetAddress.getByName(host);
            } catch (UnknownHostException ignored) {
                // fall through to loopback
            }
        }
        return InetAddress.getLoopbackAddress();
    }

    private void fail(TransferSession session, String reason) {
        if (!session.status().isTerminal()) {
            session.setMessage(reason);
            store.transition(session, TransferStatus.FAILED);
        }
    }

    private static void trySend(PeerConnection connection, ProtocolMessage message) {
        try {
            connection.send(message);
        } catch (IOException ignored) {
            // Best effort: closing the connection tells the peer anyway.
        }
    }

    /** Puts the byte consumed by {@link #watch} back in front of the raw input. */
    private static final class PrefixedConnection implements PeerConnection {
        private final PeerConnection delegate;
        private final FutureTask<Integer> firstByte;
        private boolean consumed;

        private PrefixedConnection(PeerConnection delegate, FutureTask<Integer> firstByte) {
            this.delegate = delegate;
            this.firstByte = firstByte;
        }

        @Override
        public InputStream rawInput() throws IOException {
            InputStream rest = delegate.rawInput();
            return new FilterInputStream(rest) {
                @Override
                public int read() throws IOException {
                    if (consumed) {
                        return super.read();
                    }
                    consumed = true;
                    return awaitFirstByte();
                }

                @Override
                public int read(byte[] buffer, int offset, int length) throws IOException {
                    if (consumed || length == 0) {
                        return super.read(buffer, offset, length);
                    }
                    int first = read();
                    if (first < 0) {
                        return -1;
                    }
                    buffer[offset] = (byte) first;
                    return 1;
                }
            };
        }

        private int awaitFirstByte() throws IOException {
            firstByte.run(); // no-op if a worker has started it; avoids waiting on a task stuck in a full pool
            try {
                return firstByte.get();
            } catch (ExecutionException e) {
                throw new IOException(e.getCause().getMessage(), e.getCause());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while waiting for file data", e);
            }
        }

        @Override public void send(ProtocolMessage message) throws IOException { delegate.send(message); }
        @Override public ProtocolMessage receive() throws IOException, ProtocolException { return delegate.receive(); }
        @Override public OutputStream rawOutput() throws IOException { return delegate.rawOutput(); }
        @Override public String remoteDescription() { return delegate.remoteDescription(); }
        @Override public void close() { delegate.close(); }
    }

    private static final class Active {
        private final TransferSession session;
        private volatile PeerConnection connection;
        private volatile Future<?> task;
        private boolean decisionPending;
        private boolean cancelled;
        private long acceptedAtNanos;

        private Active(TransferSession session) {
            this.session = session;
        }
    }
}
