package com.fileshare.contracts;

import com.fileshare.contracts.config.AppConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppConfigTest {
    @TempDir
    Path tempDir;

    @Test
    void rejectsInvalidPortsAndSizes() {
        AppConfig defaults = AppConfig.defaults();
        assertThrows(IllegalArgumentException.class, () -> config(defaults, 0, defaults.tcpPort(), 1,
                defaults.discoveryIntervalMs(), defaults.peerTimeoutMs()));
        assertThrows(IllegalArgumentException.class, () -> config(defaults, defaults.discoveryPort(), 65_536, 1,
                defaults.discoveryIntervalMs(), defaults.peerTimeoutMs()));
        assertThrows(IllegalArgumentException.class, () -> config(defaults, defaults.discoveryPort(), defaults.tcpPort(), 0,
                defaults.discoveryIntervalMs(), defaults.peerTimeoutMs()));
    }

    @Test
    void rejectsInvalidTimeouts() {
        AppConfig defaults = AppConfig.defaults();
        assertThrows(IllegalArgumentException.class, () -> config(defaults, defaults.discoveryPort(), defaults.tcpPort(),
                defaults.bufferSizeBytes(), 0, defaults.peerTimeoutMs()));
        assertThrows(IllegalArgumentException.class, () -> config(defaults, defaults.discoveryPort(), defaults.tcpPort(),
                defaults.bufferSizeBytes(), defaults.discoveryIntervalMs(), 0));
        assertThrows(IllegalArgumentException.class, () -> config(defaults, defaults.discoveryPort(), defaults.tcpPort(),
                defaults.bufferSizeBytes(), defaults.peerTimeoutMs(), defaults.peerTimeoutMs()));
    }

    @Test
    void defaultsAndLoadDoNotCreateDownloadDirectory() throws IOException {
        Path downloadDir = tempDir.resolve("not-created");
        AppConfig defaults = AppConfig.defaults();
        AppConfig config = new AppConfig(defaults.deviceId(), defaults.deviceName(), defaults.discoveryPort(),
                defaults.tcpPort(), defaults.discoveryIntervalMs(), defaults.peerTimeoutMs(), defaults.bufferSizeBytes(),
                downloadDir, defaults.maxFileSizeBytes());
        Path file = tempDir.resolve("partial.properties");
        Files.writeString(file, "deviceName=test-device\n");

        AppConfig loaded = AppConfig.load(file);

        assertEquals("test-device", loaded.deviceName());
        assertEquals(AppConfig.DEFAULT_DISCOVERY_PORT, loaded.discoveryPort());
        assertFalse(Files.exists(downloadDir));
        assertFalse(Files.exists(loaded.downloadDir()));
        assertEquals(downloadDir, config.ensureDownloadDirExists());
        assertTrue(Files.isDirectory(downloadDir));
    }

    @Test
    void savesAndLoadsAllSettings() throws IOException {
        AppConfig config = new AppConfig("device-123", "test-device", 12345, 23456, 1_000, 5_000,
                32_768, tempDir.resolve("received"), 10_000_000);
        Path file = tempDir.resolve("nested").resolve("settings.properties");

        config.save(file);

        assertEquals(config, AppConfig.load(file));
        assertTrue(Files.exists(file));
    }

    @Test
    void rejectsMalformedPropertiesWithTheSettingName() throws IOException {
        Path file = tempDir.resolve("invalid.properties");
        Files.writeString(file, "tcpPort=not-a-port\n");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> AppConfig.load(file));
        assertTrue(error.getMessage().contains("tcpPort"));
    }

    private static AppConfig config(AppConfig base, int discoveryPort, int tcpPort, int bufferSize,
                                    long discoveryInterval, long peerTimeout) {
        return new AppConfig(base.deviceId(), base.deviceName(), discoveryPort, tcpPort, discoveryInterval,
                peerTimeout, bufferSize, base.downloadDir(), base.maxFileSizeBytes());
    }
}
