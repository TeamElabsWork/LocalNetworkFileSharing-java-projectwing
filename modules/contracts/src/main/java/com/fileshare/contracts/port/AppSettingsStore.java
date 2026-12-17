package com.fileshare.contracts.port;

import com.fileshare.contracts.config.AppConfig;

import java.util.concurrent.CompletableFuture;

/** Persists application settings without making the user interface perform disk I/O. */
@FunctionalInterface
public interface AppSettingsStore {

    CompletableFuture<Void> save(AppConfig config);
}
