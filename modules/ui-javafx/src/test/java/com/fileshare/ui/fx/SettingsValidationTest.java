package com.fileshare.ui.fx;

import com.fileshare.contracts.config.AppConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsValidationTest {

    @TempDir
    Path tempDir;

    @Test
    void acceptsValidValuesAndPreservesUneditedSettings() {
        AppConfig current = AppConfig.defaults();
        Path downloadDir = tempDir.resolve("downloads");

        SettingsValidation.Result result = SettingsValidation.validate(current, "  My laptop  ", "37030", "37031",
                downloadDir.toString());

        assertTrue(result.isValid());
        assertEquals("My laptop", result.config().deviceName());
        assertEquals(37030, result.config().discoveryPort());
        assertEquals(37031, result.config().tcpPort());
        assertEquals(downloadDir.toAbsolutePath(), result.config().downloadDir());
        assertEquals(current.deviceId(), result.config().deviceId());
        assertEquals(current.peerTimeoutMs(), result.config().peerTimeoutMs());
    }

    @Test
    void reportsBlankNameAndPortsOutsideTheAllowedRangeInline() {
        SettingsValidation.Result result = SettingsValidation.validate(
                AppConfig.defaults(), "  ", "0", "65536", tempDir.toString());

        assertFalse(result.isValid());
        assertTrue(result.errors().containsKey(SettingsValidation.Field.DEVICE_NAME));
        assertTrue(result.errors().containsKey(SettingsValidation.Field.DISCOVERY_PORT));
        assertTrue(result.errors().containsKey(SettingsValidation.Field.TCP_PORT));
        assertNull(result.config());
    }

    @Test
    void rejectsNonNumericPortsAndMissingDownloadDirectory() {
        SettingsValidation.Result result = SettingsValidation.validate(
                AppConfig.defaults(), "Laptop", "udp", "", " ");

        assertFalse(result.isValid());
        assertTrue(result.errors().containsKey(SettingsValidation.Field.DISCOVERY_PORT));
        assertTrue(result.errors().containsKey(SettingsValidation.Field.TCP_PORT));
        assertTrue(result.errors().containsKey(SettingsValidation.Field.DOWNLOAD_DIR));
    }
}
