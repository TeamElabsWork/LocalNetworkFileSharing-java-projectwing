package com.fileshare.contracts.model;

import java.time.Instant;
import java.util.Objects;

/** Immutable local record of a transfer that reached a terminal state. */
public record TransferHistoryEntry(String transferId, String fileName, String peerName, long sizeBytes,
                                   TransferDirection direction, TransferStatus status, Instant completedAt) {
    public TransferHistoryEntry {
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(fileName, "fileName");
        Objects.requireNonNull(peerName, "peerName");
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(completedAt, "completedAt");
        if (sizeBytes < 0 || !status.isTerminal()) {
            throw new IllegalArgumentException("History requires a nonnegative size and a terminal status");
        }
    }
}
