package com.fileshare.app;

import com.fileshare.contracts.config.AppConfig;
import com.fileshare.contracts.port.AppSettingsStore;
import com.fileshare.contracts.port.TaskRunner;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/** Loads and asynchronously persists per-user application settings. */
final class FileAppSettingsStore implements AppSettingsStore {

    private final Path path;
    private final TaskRunner tasks;

    FileAppSettingsStore(Path path, TaskRunner tasks) {
        this.path = path;
        this.tasks = tasks;
    }

    static Path defaultPath() {
        return Path.of(System.getProperty("user.home"), ".fileshare", "settings.properties");
    }

    AppConfig loadOrDefaults() {
        if (!Files.exists(path)) {
            return AppConfig.defaults();
        }
        try {
            return AppConfig.load(path);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not load settings from " + path, exception);
        }
    }

    @Override
    public CompletableFuture<Void> save(AppConfig config) {
        CompletableFuture<Void> result = new CompletableFuture<>();
        try {
            tasks.submit(() -> {
                try {
                    if (!Files.isWritable(config.ensureDownloadDirExists())) {
                        throw new IllegalArgumentException("Download directory must exist and be writable.");
                    }
                    config.save(path);
                    result.complete(null);
                } catch (IOException | RuntimeException exception) {
                    result.completeExceptionally(exception);
                }
            });
        } catch (RuntimeException exception) {
            result.completeExceptionally(exception);
        }
        return result;
    }
}
