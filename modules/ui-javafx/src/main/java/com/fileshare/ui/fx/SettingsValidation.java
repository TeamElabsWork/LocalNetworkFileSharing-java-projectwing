package com.fileshare.ui.fx;

import com.fileshare.contracts.config.AppConfig;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;

final class SettingsValidation {

    private SettingsValidation() {}

    static Result validate(AppConfig current, String deviceName, String discoveryPort, String tcpPort,
                           String downloadDir) {
        Map<Field, String> errors = new EnumMap<>(Field.class);
        String name = deviceName == null ? "" : deviceName.trim();
        if (name.isEmpty()) {
            errors.put(Field.DEVICE_NAME, "Device name is required.");
        }

        Integer udp = parsePort(discoveryPort, Field.DISCOVERY_PORT, "Discovery port", errors);
        Integer tcp = parsePort(tcpPort, Field.TCP_PORT, "TCP port", errors);

        Path directory = null;
        if (downloadDir == null || downloadDir.isBlank()) {
            errors.put(Field.DOWNLOAD_DIR, "Download directory is required.");
        } else {
            try {
                directory = Path.of(downloadDir.trim()).toAbsolutePath().normalize();
            } catch (InvalidPathException exception) {
                errors.put(Field.DOWNLOAD_DIR, "Enter a valid directory path.");
            }
        }

        AppConfig updated = null;
        if (errors.isEmpty()) {
            updated = new AppConfig(current.deviceId(), name, udp, tcp,
                    current.discoveryIntervalMs(), current.peerTimeoutMs(), current.bufferSizeBytes(),
                    directory, current.maxFileSizeBytes());
        }
        return new Result(updated, Map.copyOf(errors));
    }

    private static Integer parsePort(String value, Field field, String label, Map<Field, String> errors) {
        if (value == null || value.isBlank()) {
            errors.put(field, label + " is required.");
            return null;
        }
        try {
            int port = Integer.parseInt(value.trim());
            if (port < 1 || port > 65_535) {
                errors.put(field, label + " must be between 1 and 65535.");
                return null;
            }
            return port;
        } catch (NumberFormatException exception) {
            errors.put(field, label + " must be a whole number.");
            return null;
        }
    }

    enum Field { DEVICE_NAME, DISCOVERY_PORT, TCP_PORT, DOWNLOAD_DIR }

    record Result(AppConfig config, Map<Field, String> errors) {
        boolean isValid() {
            return errors.isEmpty();
        }
    }
}
