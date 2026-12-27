package com.fileshare.network;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fileshare.contracts.model.FileMetadata;
import com.fileshare.contracts.protocol.ProtocolException;
import com.fileshare.contracts.protocol.ProtocolMessage;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(10)
class TcpConnectionTest {

    private TcpConnection client;
    private TcpConnection server;
    private Socket accepted;

    @BeforeEach
    void open() throws IOException {
        InetAddress loopback = InetAddress.getLoopbackAddress();
        try (ServerSocket listener = new ServerSocket(0, 1, loopback)) {
            client = TcpConnection.connect(loopback, listener.getLocalPort(), 2000);
            accepted = listener.accept();
            server = TcpConnection.accept(accepted);
        }
    }

    @AfterEach
    void shutDown() {
        client.close();
        server.close();
    }

    @Test
    void exchangesControlMessagesBothWays() throws Exception {
        ProtocolMessage request = ProtocolMessage.request(new FileMetadata("t-1", "a.txt", 3, "a".repeat(64)));
        client.send(request);
        assertEquals(request, server.receive());

        ProtocolMessage reply = ProtocolMessage.accept("t-1");
        server.send(reply);
        assertEquals(reply, client.receive());
    }

    @Test
    void controlDecoderDoesNotConsumeSurroundingRawBytes() throws Exception {
        ProtocolMessage accept = ProtocolMessage.accept("t-1");
        byte[] data = {1, 2, 3};
        client.send(accept);
        client.rawOutput().write(data);
        client.rawOutput().flush();
        client.send(accept);

        assertEquals(accept, server.receive());
        assertArrayEquals(data, server.rawInput().readNBytes(data.length));
        assertEquals(accept, server.receive());
    }

    @Test
    void malformedFrameClosesConnection() throws IOException {
        client.rawOutput().write(new byte[] {0, 0, 0, 0});
        client.rawOutput().flush();
        assertThrows(ProtocolException.class, () -> server.receive());
        assertTrue(server.isClosed());
    }

    @Test
    void receiveFailsAfterPeerCloses() {
        client.close();
        assertThrows(EOFException.class, () -> server.receive());
        assertTrue(server.isClosed());
    }

    @Test
    void exchangesRawBytesBothWays() throws IOException {
        byte[] ping = {1, 2, 3};
        client.rawOutput().write(ping);
        client.rawOutput().flush();
        assertArrayEquals(ping, server.rawInput().readNBytes(ping.length));

        byte[] pong = {4, 5};
        server.rawOutput().write(pong);
        server.rawOutput().flush();
        assertArrayEquals(pong, client.rawInput().readNBytes(pong.length));
    }

    @Test
    void closeUnblocksPendingRead() throws Exception {
        CompletableFuture<Integer> pending = CompletableFuture.supplyAsync(() -> {
            try {
                return server.rawInput().read();
            } catch (IOException e) {
                return -1;
            }
        });
        Thread.sleep(200);
        server.close();
        assertEquals(-1, pending.get(2, TimeUnit.SECONDS));
    }

    @Test
    void readTimesOut() throws IOException {
        server.setReadTimeout(100);
        assertThrows(SocketTimeoutException.class, () -> server.rawInput().read());
    }

    @Test
    void closeIsIdempotentAndReleasesSocket() {
        server.close();
        server.close();
        assertTrue(server.isClosed());
        assertTrue(accepted.isClosed());
        assertThrows(IOException.class, () -> server.rawInput());
    }
}
