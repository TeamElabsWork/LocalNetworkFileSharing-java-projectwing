package com.fileshare.contracts.protocol;

import com.fileshare.contracts.model.FileMetadata;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** A control message with immutable wire fields. Validate untrusted messages before use. */
public record ProtocolMessage(MessageType type, String transferId, Map<String, String> fields) {
    public ProtocolMessage {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(transferId, "transferId");
        fields = Map.copyOf(fields == null ? Map.of() : fields);
    }

    public static ProtocolMessage of(MessageType type, String transferId) {
        return new ProtocolMessage(type, transferId, Map.of());
    }

    public static ProtocolMessage request(FileMetadata metadata) {
        Objects.requireNonNull(metadata, "metadata");
        return checked(new ProtocolMessage(MessageType.TRANSFER_REQUEST, metadata.transferId(),
                Map.of("fileName", metadata.fileName(), "sizeBytes", Long.toString(metadata.sizeBytes()),
                        "sha256", metadata.sha256())));
    }

    public static ProtocolMessage accept(String id) {
        Objects.requireNonNull(id, "id");
        return checked(of(MessageType.TRANSFER_ACCEPT, id));
    }

    public static ProtocolMessage reject(String id, String reason) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(reason, "reason");
        return checked(new ProtocolMessage(MessageType.TRANSFER_REJECT, id, Map.of("reason", reason)));
    }

    public static ProtocolMessage complete(String id) {
        Objects.requireNonNull(id, "id");
        return checked(of(MessageType.TRANSFER_COMPLETE, id));
    }

    public static ProtocolMessage hashResult(String id, boolean ok, String calculatedSha256) {
        Objects.requireNonNull(id, "id");
        if (ok) Objects.requireNonNull(calculatedSha256, "calculatedSha256");
        Map<String, String> fields = calculatedSha256 == null
                ? Map.of("ok", Boolean.toString(ok))
                : Map.of("ok", Boolean.toString(ok), "calculatedSha256", calculatedSha256);
        return checked(new ProtocolMessage(MessageType.HASH_RESULT, id, fields));
    }

    public static ProtocolMessage cancel(String id, String reason) {
        Objects.requireNonNull(id, "id");
        return checked(new ProtocolMessage(MessageType.CANCEL, id,
                reason == null ? Map.of() : Map.of("reason", reason)));
    }

    public static ProtocolMessage resumeRequest(String id, long offset) {
        Objects.requireNonNull(id, "id");
        return checked(new ProtocolMessage(MessageType.RESUME_REQUEST, id,
                Map.of("offset", Long.toString(offset))));
    }

    private static ProtocolMessage checked(ProtocolMessage message) {
        try {
            message.validate();
            return message;
        } catch (ProtocolException exception) {
            throw new IllegalArgumentException(exception.getMessage(), exception);
        }
    }

    /** Check the envelope and the exact fields permitted for this message type. */
    public void validate() throws ProtocolException {
        if (type == MessageType.DISCOVER || type == MessageType.DISCOVER_RESPONSE) {
            if (!transferId.isEmpty() || !fields.isEmpty()) {
                throw new ProtocolException("Discovery uses a separate UDP packet format");
            }
            return;
        }
        if (transferId.isBlank()) throw new ProtocolException("Missing transferId");
        Set<String> allowed = switch (type) {
            case TRANSFER_REQUEST -> Set.of("fileName", "sizeBytes", "sha256");
            case TRANSFER_REJECT, CANCEL -> Set.of("reason");
            case HASH_RESULT -> Set.of("ok", "calculatedSha256");
            case RESUME_REQUEST -> Set.of("offset");
            default -> Set.of();
        };
        if (!allowed.containsAll(fields.keySet())) throw new ProtocolException("Unexpected fields for " + type);
        switch (type) {
            case TRANSFER_REQUEST -> {
                String name = required("fileName");
                if (name.equals(".") || name.equals("..") || name.indexOf('/') >= 0
                        || name.indexOf('\\') >= 0 || name.indexOf('\0') >= 0) {
                    throw new ProtocolException("fileName must be a plain file name");
                }
                number("sizeBytes");
                hash("sha256");
            }
            case TRANSFER_REJECT -> required("reason");
            case CANCEL -> {
                if (fields.containsKey("reason")) required("reason");
            }
            case HASH_RESULT -> {
                String ok = required("ok");
                if (!ok.equals("true") && !ok.equals("false")) throw new ProtocolException("Invalid ok");
                if (ok.equals("true") || fields.containsKey("calculatedSha256")) hash("calculatedSha256");
            }
            case RESUME_REQUEST -> number("offset");
            default -> { }
        }
    }

    private String required(String key) throws ProtocolException {
        String value = fields.get(key);
        if (value == null || value.isBlank()) throw new ProtocolException("Missing or blank " + key);
        return value;
    }

    private long number(String key) throws ProtocolException {
        String value = required(key);
        if (!value.matches("0|[1-9][0-9]*")) throw new ProtocolException("Invalid " + key);
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException exception) {
            throw new ProtocolException("Out of range " + key, exception);
        }
    }

    private String hash(String key) throws ProtocolException {
        String value = required(key);
        if (!value.matches("[0-9a-f]{64}")) throw new ProtocolException("Invalid " + key);
        return value;
    }

    private void requireType(MessageType expected) throws ProtocolException {
        if (type != expected) throw new ProtocolException("Expected " + expected + ", got " + type);
        validate();
    }

    public FileMetadata toFileMetadata() throws ProtocolException {
        requireType(MessageType.TRANSFER_REQUEST);
        return new FileMetadata(transferId, fields.get("fileName"), number("sizeBytes"), fields.get("sha256"));
    }

    public String rejectionReason() throws ProtocolException {
        requireType(MessageType.TRANSFER_REJECT);
        return fields.get("reason");
    }

    /** Returns null when no cancellation reason was supplied. */
    public String cancellationReason() throws ProtocolException {
        requireType(MessageType.CANCEL);
        return fields.get("reason");
    }

    public boolean hashMatches() throws ProtocolException {
        requireType(MessageType.HASH_RESULT);
        return Boolean.parseBoolean(fields.get("ok"));
    }

    /** Returns null when the digest was unavailable. */
    public String calculatedSha256() throws ProtocolException {
        requireType(MessageType.HASH_RESULT);
        return fields.get("calculatedSha256");
    }

    public long resumeOffset() throws ProtocolException {
        requireType(MessageType.RESUME_REQUEST);
        return number("offset");
    }
}
