package com.fileshare.contracts.port;

import com.fileshare.contracts.config.AppConfig;

import java.util.concurrent.CompletableFuture;

/** Everything a user interface (CLI, JavaFX) is allowed to use. Built by the application module. */
public record UiServices(AppConfig config, PeerDirectory peers, TransferEngine engine, TransferStore transfers,
                         AppSettingsStore settings) {

    /** Compatibility constructor for interfaces that do not expose settings. */
    public UiServices(AppConfig config, PeerDirectory peers, TransferEngine engine, TransferStore transfers) {
        this(config, peers, engine, transfers,
                ignored -> CompletableFuture.failedFuture(
                        new UnsupportedOperationException("Settings persistence is unavailable")));
    }
}
