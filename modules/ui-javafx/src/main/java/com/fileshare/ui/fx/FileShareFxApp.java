package com.fileshare.ui.fx;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;

/** JavaFX entry point. Builds the main window from the {@code UiServices} given to {@link FxLauncher}. */
public class FileShareFxApp extends Application {
    private MainController controller;

    @Override
    public void start(Stage stage) {
        Throwable startupError = FxLauncher.startupError();
        if (startupError != null) {
            ErrorFeedback.show(null, "Startup failed", "Local Network File Sharing could not start: "
                    + ErrorFeedback.readableMessage(startupError, "Please check the application configuration."),
                    startupError);
            Platform.exit();
            return;
        }

        controller = new MainController(FxLauncher.services());
        stage.setTitle("Local Network File Sharing");
        stage.setMinWidth(720);
        stage.setMinHeight(480);
        Scene scene = new Scene(controller.createView(), 900, 600);
        scene.getStylesheets().add(FileShareFxApp.class.getResource("main.css").toExternalForm());
        stage.setScene(scene);
        stage.show();
    }

    @Override
    public void stop() {
        if (controller != null) {
            controller.stop();
        }
    }
}
