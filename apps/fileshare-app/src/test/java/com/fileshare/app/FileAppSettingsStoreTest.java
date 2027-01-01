package com.fileshare.app;

import com.fileshare.concurrency.TaskExecutor;
import com.fileshare.contracts.config.AppConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileAppSettingsStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void loadsSavedSettingsAndCreatesDownloadDirectoryOffTheUiPath() throws Exception {
        TaskExecutor tasks = new TaskExecutor(1, 10);
        try {
            Path settingsPath = tempDir.resolve("preferences/settings.properties");
            Path downloadPath = tempDir.resolve("received-files");
            FileAppSettingsStore store = new FileAppSettingsStore(settingsPath, tasks);
            AppConfig defaults = store.loadOrDefaults();
            AppConfig customized = new AppConfig(defaults.deviceId(), "Study laptop", 37100, 37101,
                    defaults.discoveryIntervalMs(), defaults.peerTimeoutMs(), defaults.bufferSizeBytes(),
                    downloadPath, defaults.maxFileSizeBytes());

            store.save(customized).get(5, TimeUnit.SECONDS);

            assertTrue(Files.isDirectory(downloadPath));
            assertEquals(customized, store.loadOrDefaults());
        } finally {
            tasks.shutdown();
        }
    }
}
