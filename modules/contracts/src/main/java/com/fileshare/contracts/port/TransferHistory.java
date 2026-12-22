package com.fileshare.contracts.port;

import com.fileshare.contracts.model.TransferHistoryEntry;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Asynchronous history operations available to user interfaces. */
public interface TransferHistory extends AutoCloseable {
    boolean enabled();
    CompletableFuture<List<TransferHistoryEntry>> entries();
    CompletableFuture<Void> clear();
    @Override void close();

    static TransferHistory disabled() {
        return new TransferHistory() {
            public boolean enabled() { return false; }
            public CompletableFuture<List<TransferHistoryEntry>> entries() {
                return CompletableFuture.completedFuture(List.of());
            }
            public CompletableFuture<Void> clear() { return CompletableFuture.completedFuture(null); }
            public void close() {}
        };
    }
}
