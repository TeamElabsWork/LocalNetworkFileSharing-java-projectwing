package com.fileshare.app;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class LauncherTest {
    @Test
    void opensTheDesktopByDefault() {
        assertArrayEquals(new String[] {"--gui"}, Launcher.applicationArguments(new String[0]));
    }

    @Test
    void forwardsConfigAndAllowsCli() {
        assertArrayEquals(new String[] {"--config", "custom"},
                Launcher.applicationArguments(new String[] {"--cli", "--config", "custom"}));
    }

    @Test
    void doesNotDuplicateGuiFlag() {
        assertArrayEquals(new String[] {"--gui"}, Launcher.applicationArguments(new String[] {"--gui"}));
    }
}
