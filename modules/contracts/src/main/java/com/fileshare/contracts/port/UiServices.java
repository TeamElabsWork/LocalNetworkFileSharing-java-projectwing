package com.fileshare.contracts.port;

import com.fileshare.contracts.config.AppConfig;

import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;

/** Everything a user interface (CLI, JavaFX) is allowed to use. Built by the application module. */
public record UiServices(AppConfig config, PeerDirectory peers, TransferEngine engine, TransferStore transfers,
                         TaskRunner tasks) {
    private static final TaskRunner UNAVAILABLE_TASKS = new TaskRunner() {
        public Future<?> submit(Runnable task) { throw new RejectedExecutionException("Background tasks are unavailable"); }
        public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, long delay, long period) {
            throw new RejectedExecutionException("Background tasks are unavailable");
        }
        public void shutdown() {}
    };

    /** Compatibility constructor for interfaces that do not submit background work. */
    public UiServices(AppConfig config, PeerDirectory peers, TransferEngine engine, TransferStore transfers) {
        this(config, peers, engine, transfers, UNAVAILABLE_TASKS);
    }
}
