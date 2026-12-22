package com.fileshare.transfer;

import com.fileshare.contracts.model.FileMetadata;
import com.fileshare.contracts.model.TransferDirection;
import com.fileshare.contracts.model.TransferSession;
import com.fileshare.contracts.model.TransferStatus;
import com.fileshare.contracts.port.TaskRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledFuture;

import static org.junit.jupiter.api.Assertions.*;

class TransferHistoryServiceTest {
    @TempDir Path dir;

    private static final class ManualTasks implements TaskRunner {
        final ArrayDeque<Runnable> pending = new ArrayDeque<>();
        public Future<?> submit(Runnable task) { pending.add(task); return new CompletableFuture<>(); }
        public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, long initial, long period) {
            throw new UnsupportedOperationException();
        }
        public void shutdown() {}
        void drain() { while (!pending.isEmpty()) pending.remove().run(); }
    }

    @Test
    void recordsTerminalSessionsAndOrdersClearAfterPendingWrites() {
        var tasks = new ManualTasks();
        var store = new InMemoryTransferStore();
        var clock = Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC);
        var history = new TransferHistoryService(new FileTransferHistoryRepository(dir.resolve("history.csv")),
                store, tasks, clock);
        var session = new TransferSession(new FileMetadata("id", "file.txt", 5, "0".repeat(64)), null,
                TransferDirection.DOWNLOAD);
        store.register(session);
        assertTrue(store.transition(session, TransferStatus.FAILED));
        var beforeClear = history.entries();
        var cleared = history.clear();
        var afterClear = history.entries();
        assertFalse(beforeClear.isDone());
        tasks.drain();
        assertEquals(TransferStatus.FAILED, beforeClear.join().getFirst().status());
        assertEquals(clock.instant(), beforeClear.join().getFirst().completedAt());
        assertTrue(cleared.isDone());
        assertTrue(afterClear.join().isEmpty());
        history.close();
        assertTrue(history.entries().isCompletedExceptionally());
    }
}
