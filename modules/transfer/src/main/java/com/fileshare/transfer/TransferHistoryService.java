package com.fileshare.transfer;

import com.fileshare.contracts.model.TransferHistoryEntry;
import com.fileshare.contracts.model.TransferSession;
import com.fileshare.contracts.port.TaskRunner;
import com.fileshare.contracts.port.TransferHistory;
import com.fileshare.contracts.port.TransferHistoryRepository;
import com.fileshare.contracts.port.TransferListener;
import com.fileshare.contracts.port.TransferStore;

import java.io.IOException;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/** Serializes history I/O on the shared worker pool and records each terminal session once. */
public final class TransferHistoryService implements TransferHistory {
    private static final System.Logger LOG = System.getLogger(TransferHistoryService.class.getName());
    private final TransferHistoryRepository repository;
    private final TransferStore transfers;
    private final TaskRunner tasks;
    private final Clock clock;
    private final TransferListener listener = this::onTransferChanged;
    private final ArrayDeque<Job<?>> queue = new ArrayDeque<>();
    private final LinkedHashSet<String> observed = new LinkedHashSet<>();
    private boolean draining;
    private boolean closed;

    public TransferHistoryService(TransferHistoryRepository repository, TransferStore transfers, TaskRunner tasks) {
        this(repository, transfers, tasks, Clock.systemUTC());
    }

    TransferHistoryService(TransferHistoryRepository repository, TransferStore transfers, TaskRunner tasks, Clock clock) {
        this.repository = Objects.requireNonNull(repository);
        this.transfers = Objects.requireNonNull(transfers);
        this.tasks = Objects.requireNonNull(tasks);
        this.clock = Objects.requireNonNull(clock);
        transfers.addListener(listener);
    }

    @Override public boolean enabled() { return true; }

    @Override
    public CompletableFuture<List<TransferHistoryEntry>> entries() {
        return submit(repository::list);
    }

    @Override
    public CompletableFuture<Void> clear() {
        return submit(() -> { repository.clear(); return null; });
    }

    private void onTransferChanged(TransferSession session) {
        if (!session.status().isTerminal()) return;
        synchronized (this) {
            if (closed || !observed.add(session.transferId())) return;
            if (observed.size() > 4096) observed.remove(observed.iterator().next());
            TransferHistoryEntry entry = new TransferHistoryEntry(session.transferId(), session.file().fileName(),
                    session.peer().map(peer -> peer.deviceName()).orElse("Unknown device"), session.file().sizeBytes(),
                    session.direction(), session.status(), clock.instant());
            submit(() -> { repository.record(entry); return null; }).exceptionally(failure -> {
                LOG.log(System.Logger.Level.WARNING, "Could not save transfer history", failure);
                return null;
            });
        }
    }

    private synchronized <T> CompletableFuture<T> submit(Work<T> work) {
        if (closed) return CompletableFuture.failedFuture(new IllegalStateException("History is closed"));
        Job<T> job = new Job<>(work, new CompletableFuture<>());
        queue.add(job);
        if (!draining) {
            draining = true;
            try {
                tasks.submit(this::drain);
            } catch (RuntimeException failure) {
                draining = false;
                while (!queue.isEmpty()) queue.remove().result().completeExceptionally(failure);
            }
        }
        return job.result();
    }

    private void drain() {
        while (true) {
            Job<?> job;
            synchronized (this) {
                job = queue.poll();
                if (job == null) { draining = false; return; }
            }
            job.run();
        }
    }

    @Override
    public void close() {
        synchronized (this) { closed = true; }
        transfers.removeListener(listener);
        // The shared executor drains already submitted work during application shutdown.
    }

    @FunctionalInterface
    private interface Work<T> { T run() throws IOException; }

    private record Job<T>(Work<T> work, CompletableFuture<T> result) {
        void run() {
            try { result.complete(work.run()); }
            catch (IOException | RuntimeException failure) { result.completeExceptionally(failure); }
        }
    }
}
