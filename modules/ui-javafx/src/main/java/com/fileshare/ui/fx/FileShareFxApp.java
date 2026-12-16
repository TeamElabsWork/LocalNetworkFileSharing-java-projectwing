package com.fileshare.ui.fx;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.stage.Stage;

/** JavaFX entry point. Builds the main window from the {@code UiServices} given to {@link FxLauncher}. */
public class FileShareFxApp extends Application {
    private MainController controller;

    @Override
    public void start(Stage stage) {
        Throwable startupError = FxLauncher.startupError();
        if (startupError != null) {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Startup failed");
            alert.setHeaderText("Local Network File Sharing could not start");
            alert.setContentText(startupMessage(startupError));
            alert.showAndWait();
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

    private static String startupMessage(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        return message == null || message.isBlank() ? cause.getClass().getSimpleName() : message;
    }
}
