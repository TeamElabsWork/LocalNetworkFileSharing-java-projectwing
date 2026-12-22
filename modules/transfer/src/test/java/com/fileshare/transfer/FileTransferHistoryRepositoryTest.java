package com.fileshare.transfer;

import com.fileshare.contracts.model.TransferDirection;
import com.fileshare.contracts.model.TransferHistoryEntry;
import com.fileshare.contracts.model.TransferStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class FileTransferHistoryRepositoryTest {
    @TempDir Path dir;

    private static TransferHistoryEntry entry(String id) {
        return new TransferHistoryEntry(id, "report, \"final\"\n.txt", "Laptop B", 42,
                TransferDirection.UPLOAD, TransferStatus.COMPLETED, Instant.parse("2026-01-02T03:04:05Z"));
    }

    @Test
    void survivesRestartAndClear() throws Exception {
        Path file = dir.resolve("history.csv");
        var first = new FileTransferHistoryRepository(file);
        first.record(entry("one"));
        first.record(entry("one"));
        first.record(entry("two"));
        var restarted = new FileTransferHistoryRepository(file);
        assertEquals(java.util.List.of(entry("two"), entry("one")), restarted.list());
        restarted.clear();
        assertTrue(new FileTransferHistoryRepository(file).list().isEmpty());
    }

    @Test
    void preservesCorruptFileAndStartsWithEmptyHistory() throws Exception {
        Path file = dir.resolve("history.csv");
        Files.writeString(file, "broken history");
        var repository = new FileTransferHistoryRepository(file);
        assertTrue(repository.list().isEmpty());
        try (var files = Files.list(dir)) {
            assertTrue(files.anyMatch(path -> path.getFileName().toString().startsWith("history.csv.corrupt-")));
        }
        repository.record(entry("new"));
        assertEquals(java.util.List.of(entry("new")), new FileTransferHistoryRepository(file).list());
    }
}
