package com.fileshare.ui.fx;

import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.TextArea;
import javafx.scene.layout.GridPane;
import javafx.stage.Window;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/** Presents concise, user-readable errors and keeps technical details available on demand. */
public final class ErrorFeedback {
    private ErrorFeedback() {}

    public static void show(Window owner, String title, String message, Throwable failure) {
        show(owner, title, message, failure == null ? "Please try again."
                : readableMessage(failure, "Please try again."), failure);
    }

    public static void show(Window owner, String title, String message, String detail, Throwable failure) {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> show(owner, title, message, detail, failure));
            return;
        }
        Alert alert = create(owner, title, message, failure);
        alert.setContentText(detail);
        alert.show();
    }

    /** Displays startup feedback before the application exits. Call on the JavaFX thread. */
    public static void showStartupFailure(Throwable failure) {
        Alert alert = create(null, "Startup failed", "Local Network File Sharing could not start", failure);
        alert.setContentText(readableMessage(failure, "Please check the configuration and try again."));
        alert.showAndWait();
    }

    private static Alert create(Window owner, String title, String message, Throwable failure) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        if (owner != null) alert.initOwner(owner);
        alert.setTitle(title);
        alert.setHeaderText(message);
        if (failure != null) {
            TextArea details = new TextArea(stackTrace(failure));
            details.setEditable(false);
            details.setWrapText(false);
            details.setMaxWidth(Double.MAX_VALUE);
            details.setMaxHeight(Double.MAX_VALUE);
            GridPane.setVgrow(details, javafx.scene.layout.Priority.ALWAYS);
            GridPane.setHgrow(details, javafx.scene.layout.Priority.ALWAYS);
            GridPane pane = new GridPane();
            pane.setMaxWidth(Double.MAX_VALUE);
            pane.add(details, 0, 0);
            alert.getDialogPane().setExpandableContent(pane);
        }
        return alert;
    }

    public static String readableMessage(Throwable failure, String fallback) {
        if (failure == null) return fallback;
        Throwable cause = unwrap(failure);
        String message = cause.getMessage();
        return message == null || message.isBlank() ? fallback : message;
    }

    private static Throwable unwrap(Throwable failure) {
        Throwable cause = failure;
        while ((cause instanceof CompletionException || cause instanceof ExecutionException)
                && cause.getCause() != null) cause = cause.getCause();
        return cause;
    }

    private static String stackTrace(Throwable failure) {
        StringWriter text = new StringWriter();
        failure.printStackTrace(new PrintWriter(text));
        return text.toString();
    }
}
