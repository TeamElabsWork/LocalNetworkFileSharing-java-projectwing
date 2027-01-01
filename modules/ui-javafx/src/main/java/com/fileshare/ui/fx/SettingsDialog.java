package com.fileshare.ui.fx;

import com.fileshare.contracts.config.AppConfig;
import com.fileshare.contracts.port.UiServices;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.stage.DirectoryChooser;
import javafx.stage.Window;

import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

final class SettingsDialog {

    private SettingsDialog() {}

    static void show(Window owner, UiServices services, Consumer<String> statusMessage) {
        AppConfig current = services.config();
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Settings");
        dialog.setHeaderText("Change this device's sharing settings");
        dialog.getDialogPane().getStylesheets().add(
                SettingsDialog.class.getResource("main.css").toExternalForm());

        TextField name = new TextField(current.deviceName());
        TextField discoveryPort = new TextField(Integer.toString(current.discoveryPort()));
        TextField tcpPort = new TextField(Integer.toString(current.tcpPort()));
        TextField downloadDir = new TextField(current.downloadDir().toString());
        Button chooseDirectory = new Button("Browse…");

        Label nameError = errorLabel();
        Label discoveryError = errorLabel();
        Label tcpError = errorLabel();
        Label directoryError = errorLabel();

        GridPane form = new GridPane();
        form.setHgap(10);
        form.setVgap(5);
        form.setPadding(new Insets(10, 0, 0, 0));
        form.addRow(0, new Label("Device name"), name);
        form.add(nameError, 1, 1);
        form.addRow(2, new Label("Discovery port (UDP)"), discoveryPort);
        form.add(discoveryError, 1, 3);
        form.addRow(4, new Label("Transfer port (TCP)"), tcpPort);
        form.add(tcpError, 1, 5);
        form.addRow(6, new Label("Download directory"), downloadDir, chooseDirectory);
        form.add(directoryError, 1, 7, 2, 1);
        dialog.getDialogPane().setContent(form);

        ButtonType saveType = new ButtonType("Save", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);
        chooseDirectory.setOnAction(event -> {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle("Choose download directory");
            java.io.File selected = chooser.showDialog(owner);
            if (selected != null) {
                downloadDir.setText(selected.toPath().toString());
            }
        });

        Button saveButton = (Button) dialog.getDialogPane().lookupButton(saveType);
        saveButton.addEventFilter(ActionEvent.ACTION, event -> {
            clearErrors(nameError, discoveryError, tcpError, directoryError);
            SettingsValidation.Result validation = SettingsValidation.validate(current, name.getText(),
                    discoveryPort.getText(), tcpPort.getText(), downloadDir.getText());
            setError(nameError, validation.errors().get(SettingsValidation.Field.DEVICE_NAME));
            setError(discoveryError, validation.errors().get(SettingsValidation.Field.DISCOVERY_PORT));
            setError(tcpError, validation.errors().get(SettingsValidation.Field.TCP_PORT));
            setError(directoryError, validation.errors().get(SettingsValidation.Field.DOWNLOAD_DIR));
            if (!validation.isValid()) {
                event.consume();
                return;
            }

            event.consume();
            saveButton.setDisable(true);
            AppConfig updated = validation.config();
            services.settings().save(updated).whenComplete((ignored, failure) -> Platform.runLater(() -> {
                saveButton.setDisable(false);
                if (failure != null) {
                    Throwable cause = failure;
                    while ((cause instanceof CompletionException || cause instanceof ExecutionException)
                            && cause.getCause() != null) {
                        cause = cause.getCause();
                    }
                    String message = cause.getMessage();
                    setError(directoryError, message == null || message.isBlank()
                            ? "Could not save settings. Check that the download folder is available."
                            : message);
                    return;
                }
                statusMessage.accept("Settings saved. Restart the app to apply the changes.");
                dialog.setResult(saveType);
                dialog.close();
            }));
        });

        dialog.showAndWait();
    }

    private static Label errorLabel() {
        Label label = new Label();
        label.getStyleClass().add("validation-error");
        label.setWrapText(true);
        return label;
    }

    private static void clearErrors(Label... labels) {
        for (Label label : labels) {
            label.setText("");
        }
    }

    private static void setError(Label label, String message) {
        label.setText(message == null ? "" : message);
    }
}
