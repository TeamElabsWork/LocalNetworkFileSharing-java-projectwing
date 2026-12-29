package com.fileshare.network;

import com.fileshare.contracts.protocol.MessageType;
import com.fileshare.contracts.protocol.ProtocolException;
import com.fileshare.contracts.protocol.ProtocolMessage;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.util.Map;
import java.util.TreeMap;

/**
 * Encodes and decodes TCP control messages using the length-prefixed wire
 * format
 * in docs/protocol.md. This class operates only on streams; it owns no sockets.
 */
public final class ProtocolCodec {
    private ProtocolCodec() {
    }

    /** Maximum number of bytes after the four-byte length prefix. */
    public static final int MAX_FRAME_BYTES = 64 * 1024;

    private static final int MIN_FRAME_BYTES = 1;
    private static final int MAX_FIELD_COUNT = 0xFFFF;

    /**
     * Writes one complete TCP control frame and flushes the destination stream.
     * The frame is encoded and validated before anything is written to {@code out}.
     */
    public static void write(DataOutputStream out, ProtocolMessage message) throws IOException, ProtocolException {
        if (out == null)
            throw new NullPointerException("out");
        if (message == null)
            throw new NullPointerException("message");

        message.validate();
        int wireId = wireId(message.type());

        ByteArrayOutputStream frameBuffer = new ByteArrayOutputStream();
        try (DataOutputStream frame = new DataOutputStream(frameBuffer)) {
            frame.writeByte(wireId);
            frame.writeUTF(message.transferId());

            Map<String, String> sortedFields = new TreeMap<>(message.fields());
            if (sortedFields.size() > MAX_FIELD_COUNT) {
                throw new ProtocolException("Too many protocol fields");
            }
            frame.writeShort(sortedFields.size());
            for (Map.Entry<String, String> entry : sortedFields.entrySet()) {
                frame.writeUTF(entry.getKey());
                frame.writeUTF(entry.getValue());
            }
            frame.flush();
        }

        byte[] frameBytes = frameBuffer.toByteArray();
        if (frameBytes.length < MIN_FRAME_BYTES || frameBytes.length > MAX_FRAME_BYTES) {
            throw new ProtocolException("Frame length out of range: " + frameBytes.length);
        }

        out.writeInt(frameBytes.length);
        out.write(frameBytes);
        out.flush();
    }

    /**
     * Reads exactly one TCP control frame. Invalid frames produce
     * {@link ProtocolException}; an incomplete stream produces
     * {@link EOFException}.
     */
    public static ProtocolMessage read(DataInputStream in) throws IOException, ProtocolException {
        if (in == null)
            throw new NullPointerException("in");

        // Read and validate the peer-controlled size before allocating the frame
        // buffer.
        int frameLength = in.readInt();
        if (frameLength < MIN_FRAME_BYTES || frameLength > MAX_FRAME_BYTES) {
            throw new ProtocolException("Frame length out of range: " + frameLength);
        }

        byte[] frameBytes = new byte[frameLength];

        try {
            in.readFully(frameBytes);
        } catch (EOFException exception) {
            throw new ProtocolException("Truncated TCP frame body", exception);
        }

        try (DataInputStream frame = new DataInputStream(new ByteArrayInputStream(frameBytes))) {
            MessageType type = messageType(frame.readUnsignedByte());
            String transferId = frame.readUTF();
            int fieldCount = frame.readUnsignedShort();

            // The frame-size limit is the primary bound; this check also documents
            // and enforces the unsigned-short field-count contract before map growth.
            if (fieldCount > MAX_FIELD_COUNT) {
                throw new ProtocolException("Field count out of range: " + fieldCount);
            }

            Map<String, String> fields = new TreeMap<>();
            for (int i = 0; i < fieldCount; i++) {
                String key = frame.readUTF();
                String value = frame.readUTF();
                if (fields.putIfAbsent(key, value) != null) {
                    throw new ProtocolException("Duplicate field key: " + key);
                }
            }

            if (frame.available() != 0) {
                throw new ProtocolException("Unexpected trailing bytes in frame");
            }

            ProtocolMessage message = new ProtocolMessage(type, transferId, fields);
            message.validate();
            return message;
        } catch (EOFException exception) {
            throw new ProtocolException("Truncated or malformed frame payload", exception);
        } catch (IOException exception) {
            // Includes malformed modified-UTF data (UTFDataFormatException).
            throw new ProtocolException("Malformed frame payload", exception);
        }
    }

    private static int wireId(MessageType type) throws ProtocolException {
        return switch (type) {
            case TRANSFER_REQUEST -> 2;
            case TRANSFER_ACCEPT -> 3;
            case TRANSFER_REJECT -> 4;
            case TRANSFER_COMPLETE -> 5;
            case HASH_RESULT -> 6;
            case CANCEL -> 7;
            case RESUME_REQUEST -> 8;
            case DISCOVER, DISCOVER_RESPONSE ->
                throw new ProtocolException("Discovery messages use the separate UDP packet format");
        };
    }

    private static MessageType messageType(int wireId) throws ProtocolException {
        return switch (wireId) {
            case 2 -> MessageType.TRANSFER_REQUEST;
            case 3 -> MessageType.TRANSFER_ACCEPT;
            case 4 -> MessageType.TRANSFER_REJECT;
            case 5 -> MessageType.TRANSFER_COMPLETE;
            case 6 -> MessageType.HASH_RESULT;
            case 7 -> MessageType.CANCEL;
            case 8 -> MessageType.RESUME_REQUEST;
            default -> throw new ProtocolException("Unknown TCP message type: " + wireId);
        };
    }
}
