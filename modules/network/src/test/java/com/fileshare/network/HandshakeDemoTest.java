package com.fileshare.network;

import com.fileshare.contracts.model.FileMetadata;
import com.fileshare.contracts.port.PeerConnection;
import com.fileshare.contracts.protocol.MessageType;
import com.fileshare.contracts.protocol.ProtocolException;
import com.fileshare.contracts.protocol.ProtocolMessage;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HandshakeDemoTest {
    private static final FileMetadata FILE = new FileMetadata("id", "demo.txt", 0, "a".repeat(64));

    private static class Connection implements PeerConnection {
        private final ProtocolMessage incoming;
        private ProtocolMessage sent;
        Connection(ProtocolMessage incoming) { this.incoming = incoming; }
        public void send(ProtocolMessage message) { sent = message; }
        public ProtocolMessage receive() { return incoming; }
        public InputStream rawInput() { throw new UnsupportedOperationException(); }
        public OutputStream rawOutput() { throw new UnsupportedOperationException(); }
        public String remoteDescription() { return "test"; }
        public void close() {}
    }

    @Test
    void listenerAcceptsOrRejectsAndPrintsMessages() throws Exception {
        for (String answer : new String[]{"y", "n", ""}) {
            Connection connection = new Connection(ProtocolMessage.request(FILE));
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            HandshakeDemo.listen(connection, new BufferedReader(new StringReader(answer)), new PrintStream(output));
            assertEquals(answer.equals("y") ? MessageType.TRANSFER_ACCEPT : MessageType.TRANSFER_REJECT,
                    connection.sent.type());
            assertEquals("id", connection.sent.transferId());
            assertTrue(output.toString().contains("Received:"));
            assertTrue(output.toString().contains("Sent:"));
        }
    }

    @Test
    void senderChecksReplyAndPrintsMessages() throws Exception {
        for (ProtocolMessage reply : new ProtocolMessage[]{ProtocolMessage.accept("id"),
                ProtocolMessage.reject("id", "declined")}) {
            Connection connection = new Connection(reply);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            HandshakeDemo.send(connection, FILE, new PrintStream(output));
            assertEquals(ProtocolMessage.request(FILE), connection.sent);
            assertTrue(output.toString().contains("Received:"));
            assertTrue(output.toString().contains("Sent:"));
        }
        assertThrows(ProtocolException.class, () -> HandshakeDemo.send(
                new Connection(ProtocolMessage.accept("other")), FILE, System.out));
    }
}
