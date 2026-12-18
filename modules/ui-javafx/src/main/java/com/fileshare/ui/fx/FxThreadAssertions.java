package com.fileshare.ui.fx;

import javafx.application.Platform;

/** Development-time guards for service work that must stay off the JavaFX Application Thread. */
public final class FxThreadAssertions {
    private FxThreadAssertions() {}

    public static void assertNotFxThread() {
        assert !Platform.isFxApplicationThread() : "Blocking service work must not run on the JavaFX Application Thread";
    }
}
