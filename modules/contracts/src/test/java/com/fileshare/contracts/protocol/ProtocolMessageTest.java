package com.fileshare.contracts.protocol;

import com.fileshare.contracts.model.FileMetadata;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProtocolMessageTest {
    private static final String HASH = "a".repeat(64);
    private static final FileMetadata FILE = new FileMetadata("id", "file.txt", 0, HASH);

    @Test
    void factoriesAndAccessors() throws Exception {
        assertEquals(FILE, ProtocolMessage.request(FILE).toFileMetadata());
        assertEquals("denied", ProtocolMessage.reject("id", "denied").rejectionReason());
        assertEquals("stop", ProtocolMessage.cancel("id", "stop").cancellationReason());
        assertNull(ProtocolMessage.cancel("id", null).cancellationReason());
        assertTrue(ProtocolMessage.hashResult("id", true, HASH).hashMatches());
        assertEquals(HASH, ProtocolMessage.hashResult("id", true, HASH).calculatedSha256());
        assertFalse(ProtocolMessage.hashResult("id", false, null).hashMatches());
        assertNull(ProtocolMessage.hashResult("id", false, null).calculatedSha256());
        assertEquals(HASH, ProtocolMessage.hashResult("id", false, HASH).calculatedSha256());
        assertEquals(Long.MAX_VALUE, ProtocolMessage.resumeRequest("id", Long.MAX_VALUE).resumeOffset());
        for (ProtocolMessage m : List.of(ProtocolMessage.request(FILE), ProtocolMessage.accept("id"),
                ProtocolMessage.complete("id"), ProtocolMessage.reject("id", "denied"),
                ProtocolMessage.cancel("id", null), ProtocolMessage.hashResult("id", true, HASH),
                ProtocolMessage.resumeRequest("id", 0), ProtocolMessage.of(MessageType.DISCOVER, ""),
                ProtocolMessage.of(MessageType.DISCOVER_RESPONSE, ""))) {
            assertDoesNotThrow(m::validate);
        }
        assertThrows(ProtocolException.class, () -> ProtocolMessage.accept("id").toFileMetadata());
    }

    private void invalid(MessageType type, String id, Map<String, String> fields) {
        assertThrows(ProtocolException.class, () -> new ProtocolMessage(type, id, fields).validate());
    }

    @Test
    void invalidMessages() {
        invalid(MessageType.DISCOVER, "id", Map.of());
        invalid(MessageType.DISCOVER_RESPONSE, "", Map.of("extra", "x"));
        invalid(MessageType.TRANSFER_ACCEPT, "", Map.of());
        invalid(MessageType.TRANSFER_COMPLETE, "id", Map.of("extra", "x"));
        invalid(MessageType.TRANSFER_REJECT, "id", Map.of());
        invalid(MessageType.TRANSFER_REJECT, "id", Map.of("reason", " "));
        invalid(MessageType.CANCEL, "id", Map.of("reason", ""));
        invalid(MessageType.HASH_RESULT, "id", Map.of("ok", "true"));
        invalid(MessageType.HASH_RESULT, "id", Map.of("ok", "TRUE"));
        invalid(MessageType.HASH_RESULT, "id", Map.of("ok", "false", "calculatedSha256", "bad"));
        invalid(MessageType.RESUME_REQUEST, "id", Map.of());
        invalid(MessageType.TRANSFER_REQUEST, "id", Map.of("fileName", "a"));
        invalid(MessageType.TRANSFER_REQUEST, "id", Map.of("fileName", "../a", "sizeBytes", "1", "sha256", HASH));
        invalid(MessageType.TRANSFER_REQUEST, "id", Map.of("fileName", "a", "sizeBytes", "1", "sha256", "A".repeat(64)));
        for (String n : List.of("-1", "+1", "01", " 1", "9223372036854775808", "١")) {
            invalid(MessageType.RESUME_REQUEST, "id", Map.of("offset", n));
            invalid(MessageType.TRANSFER_REQUEST, "id", Map.of("fileName", "a", "sizeBytes", n, "sha256", HASH));
        }
    }

    @Test
    void invalidFactoryArguments() {
        assertThrows(IllegalArgumentException.class, () -> ProtocolMessage.accept(" "));
        assertThrows(IllegalArgumentException.class, () -> ProtocolMessage.reject("id", ""));
        assertThrows(NullPointerException.class, () -> ProtocolMessage.hashResult("id", true, null));
        assertThrows(IllegalArgumentException.class, () -> ProtocolMessage.resumeRequest("id", -1));
    }

    @Test
    void factoriesRejectNullRequiredArguments() {
        assertEquals("metadata", assertThrows(NullPointerException.class,
                () -> ProtocolMessage.request(null)).getMessage());
        assertEquals("id", assertThrows(NullPointerException.class,
                () -> ProtocolMessage.reject(null, "denied")).getMessage());
        assertEquals("reason", assertThrows(NullPointerException.class,
                () -> ProtocolMessage.reject("id", null)).getMessage());
        assertThrows(NullPointerException.class, () -> ProtocolMessage.accept(null));
        assertThrows(NullPointerException.class, () -> ProtocolMessage.complete(null));
        assertThrows(NullPointerException.class, () -> ProtocolMessage.cancel(null, null));
        assertThrows(NullPointerException.class, () -> ProtocolMessage.hashResult(null, false, null));
        assertThrows(NullPointerException.class, () -> ProtocolMessage.resumeRequest(null, 0));
        assertDoesNotThrow(() -> ProtocolMessage.cancel("id", null).validate());
        assertDoesNotThrow(() -> ProtocolMessage.hashResult("id", false, null).validate());
    }
}
