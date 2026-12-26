package com.fileshare.network;

import com.fileshare.contracts.model.FileMetadata;
import com.fileshare.contracts.protocol.MessageType;
import com.fileshare.contracts.protocol.ProtocolException;
import com.fileshare.contracts.protocol.ProtocolMessage;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ProtocolCodecTest {
    private static final String HASH = "a".repeat(64);

    private static final List<ProtocolMessage> MESSAGES = List.of(
            ProtocolMessage.request(new FileMetadata("transfer-1", "file.txt", 123, HASH)),
            ProtocolMessage.accept("transfer-1"),
            ProtocolMessage.reject("transfer-1", "not now"),
            ProtocolMessage.complete("transfer-1"),
            ProtocolMessage.hashResult("transfer-1", true, HASH),
            ProtocolMessage.cancel("transfer-1", "cancelled"),
            ProtocolMessage.resumeRequest("transfer-1", 42)
    );

    private byte[] encode(ProtocolMessage message) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ProtocolCodec.write(new DataOutputStream(bytes), message);
        return bytes.toByteArray();
    }

    private ProtocolMessage decode(byte[] bytes) throws IOException, ProtocolException {
        return ProtocolCodec.read(new DataInputStream(new ByteArrayInputStream(bytes)));
    }

    @Test
    void everyTcpMessageTypeRoundTrips() throws Exception {
        for (ProtocolMessage message : MESSAGES) {
            assertEquals(message, decode(encode(message)), message.type().name());
        }
    }


@Test
void fieldsAreEncodedInAscendingKeyOrder() throws Exception {
    ProtocolMessage message = new ProtocolMessage(
            MessageType.TRANSFER_REQUEST,
            "id",
            Map.of(
                    "sha256", HASH,
                    "sizeBytes", "123",
                    "fileName", "file.txt"
            )
    );

    byte[] bytes = encode(message);
    ProtocolMessage decoded = decode(bytes);

    assertEquals(message, decoded);

    try (DataInputStream in = new DataInputStream(
            new ByteArrayInputStream(bytes))) {

        int length = in.readInt();
        byte[] frame = in.readNBytes(length);

        try (DataInputStream payload = new DataInputStream(
                new ByteArrayInputStream(frame))) {

            payload.readUnsignedByte();
            payload.readUTF();

            assertEquals(3, payload.readUnsignedShort());

            assertEquals("fileName", payload.readUTF());
            payload.readUTF();

            assertEquals("sha256", payload.readUTF());
            payload.readUTF();

            assertEquals("sizeBytes", payload.readUTF());
            payload.readUTF();
        }
    }
}


    @Test
    void writeFlushesOutput() throws Exception {
        class FlushAwareStream extends ByteArrayOutputStream {
            boolean flushed;
            @Override public void flush() throws IOException { flushed = true; }
        }
        FlushAwareStream bytes = new FlushAwareStream();
        ProtocolCodec.write(new DataOutputStream(bytes), ProtocolMessage.accept("id"));
        assertTrue(bytes.flushed);
    }

    @Test
    void truncatedLengthPrefixRemainsEofException() {
        assertThrows(EOFException.class, () -> decode(new byte[]{0, 0, 0}));
    }

    @Test
    void truncatedFramePayloadIsEofException() throws Exception {
        byte[] valid = encode(ProtocolMessage.accept("id"));
        byte[] truncated = new byte[valid.length - 1];
        System.arraycopy(valid, 0, truncated, 0, truncated.length);
        assertThrows(EOFException.class, () -> decode(truncated));
    }

    @Test
    void rejectsOversizedAndNegativeLengthsBeforeReadingPayload() {
        assertBadLength(ProtocolCodec.MAX_FRAME_BYTES + 1);
        assertBadLength(-1);
        assertBadLength(0);
    }

    private void assertBadLength(int length) {
        byte[] prefix = new byte[4];
        prefix[0] = (byte) (length >>> 24);
        prefix[1] = (byte) (length >>> 16);
        prefix[2] = (byte) (length >>> 8);
        prefix[3] = (byte) length;
        assertThrows(ProtocolException.class, () -> decode(prefix));
    }

    @Test
    void rejectsUnknownMessageType() {
        byte[] frame = {0, 0, 0, 3, 99, 0, 0};
        assertThrows(ProtocolException.class, () -> decode(frame));
    }

    @Test
    void rejectsOneMegabyteGarbageWithoutLargeAllocation() {
        byte[] garbage = new byte[1024 * 1024];
        garbage[0] = 0x7f;
        garbage[1] = (byte) 0xff;
        garbage[2] = (byte) 0xff;
        garbage[3] = (byte) 0xff;
        assertThrows(ProtocolException.class, () -> decode(garbage));
    }

    @Test
    void rejectsDuplicateKeys() throws Exception {
        ByteArrayOutputStream frameBytes = new ByteArrayOutputStream();
        try (DataOutputStream frame = new DataOutputStream(frameBytes)) {
            frame.writeByte(7); // CANCEL
            frame.writeUTF("id");
            frame.writeShort(2);
            frame.writeUTF("reason");
            frame.writeUTF("one");
            frame.writeUTF("reason");
            frame.writeUTF("two");
        }
        assertThrows(ProtocolException.class, () -> decode(withLength(frameBytes.toByteArray())));
    }

    @Test
    void rejectsTrailingBytes() throws Exception {
        byte[] frame = {3, 0, 2, 'i', 'd', 0, 0, 42};
        assertThrows(ProtocolException.class, () -> decode(withLength(frame)));
    }

    @Test
    void rejectsDiscoveryMessagesOnTcp() {
        ProtocolMessage discovery = ProtocolMessage.of(MessageType.DISCOVER, "");
        assertThrows(ProtocolException.class, () -> ProtocolCodec.write(new DataOutputStream(new ByteArrayOutputStream()), discovery));
    }

    @Test
    void rejectsFramesContainingSemanticallyInvalidMessages() throws Exception {
        ByteArrayOutputStream frameBytes = new ByteArrayOutputStream();
        try (DataOutputStream frame = new DataOutputStream(frameBytes)) {
            frame.writeByte(3); // TRANSFER_ACCEPT
            frame.writeUTF(""); // transferId must not be blank
            frame.writeShort(0);
        }
        assertThrows(ProtocolException.class, () -> decode(withLength(frameBytes.toByteArray())));
    }

    private byte[] withLength(byte[] frame) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeInt(frame.length);
            out.write(frame);
        }
        return bytes.toByteArray();
    }
}
