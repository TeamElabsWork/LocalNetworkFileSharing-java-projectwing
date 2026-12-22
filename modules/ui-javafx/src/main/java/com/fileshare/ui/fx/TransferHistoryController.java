package com.fileshare.ui.fx;

import com.fileshare.contracts.model.TransferHistoryEntry;
import com.fileshare.contracts.port.TransferHistory;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Tab;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;

/** Displays local terminal transfers without performing file I/O on the JavaFX thread. */
final class TransferHistoryController {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
            .withZone(ZoneId.systemDefault());
    private final TransferHistory history;
    private final ListView<TransferHistoryEntry> list = new ListView<>();
    private final Label status = new Label();
    private final Button clear = new Button("Clear history");
    private Tab tab;
    private long request;
    private boolean stopped;

    TransferHistoryController(TransferHistory history) {
        this.history = history;
    }

    Tab createTab() {
        list.setPlaceholder(new Label("No transfer history"));
        list.setCellFactory(view -> new ListCell<>() {
            @Override protected void updateItem(TransferHistoryEntry entry, boolean empty) {
                super.updateItem(entry, empty);
                setText(empty || entry == null ? null : TIME.format(entry.completedAt()) + "   ·   "
                        + entry.fileName() + "   ·   " + entry.peerName() + "   ·   " + entry.sizeBytes()
                        + " bytes   ·   " + entry.direction() + "   ·   " + entry.status());
            }
        });
        clear.setOnAction(event -> clearHistory());
        clear.setDisable(!history.enabled());
        if (!history.enabled()) status.setText("Transfer history is disabled.");
        VBox content = new VBox(10, new HBox(10, clear, status), list);
        content.setPadding(new Insets(12));
        VBox.setVgrow(list, Priority.ALWAYS);
        tab = new Tab("History", content);
        tab.setClosable(false);
        tab.selectedProperty().addListener((observable, oldValue, selected) -> {
            if (selected) refreshIfVisible();
        });
        return tab;
    }

    void refreshIfVisible() {
        if (stopped || !history.enabled() || tab == null || !tab.isSelected()) return;
        long current = ++request;
        history.entries().whenComplete((entries, failure) -> Platform.runLater(() -> {
            if (stopped || current != request) return;
            if (failure != null) {
                status.setText("Could not load transfer history.");
            } else {
                list.getItems().setAll(entries);
                status.setText(entries.size() + " recorded transfers");
            }
        }));
    }

    private void clearHistory() {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, "Clear all local transfer history?", ButtonType.OK, ButtonType.CANCEL);
        if (clear.getScene() != null) confirm.initOwner(clear.getScene().getWindow());
        if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        ++request;
        clear.setDisable(true);
        history.clear().whenComplete((ignored, failure) -> Platform.runLater(() -> {
            if (stopped) return;
            clear.setDisable(false);
            if (failure != null) {
                ErrorFeedback.show(clear.getScene() == null ? null : clear.getScene().getWindow(),
                        "Could not clear history", "Local transfer history could not be cleared.", failure);
            }
            refreshIfVisible();
        }));
    }

    void stop() { stopped = true; request++; }
}
