package com.fileshare.ui.fx;

import com.fileshare.contracts.model.TransferSession;
import com.fileshare.contracts.port.TransferListener;
import com.fileshare.contracts.port.UiServices;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** Renders transfer cards at most five times per second, regardless of event frequency. */
public final class TransferController {
    private final UiServices services;
    private final AtomicBoolean dirty = new AtomicBoolean(true);
    private final TransferListener listener = session -> dirty.set(true);
    private final Map<String, TransferRow> cards = new HashMap<>();
    private final Set<String> cancelling = new HashSet<>();
    private final VBox rows = new VBox(8);
    private final Label preparation = new Label();
    private final Label empty = new Label("No transfers yet");
    private List<String> displayed = List.of();
    private Timeline timeline;
    private boolean hasActive;
    private boolean stopped;

    public TransferController(UiServices services) {
        this.services = services;
    }

    public VBox createView() {
        rows.setPadding(new Insets(2, 4, 2, 2));
        ScrollPane scroll = new ScrollPane(rows);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("transfer-scroll");
        empty.getStyleClass().add("device-detail");
        empty.setMouseTransparent(true);
        StackPane body = new StackPane(scroll, empty);
        preparation.getStyleClass().add("transfer-preparation");
        preparation.setVisible(false);
        preparation.setManaged(false);
        VBox view = new VBox(8, preparation, body);
        VBox.setVgrow(body, Priority.ALWAYS);

        services.transfers().addListener(listener);
        refresh();
        timeline = new Timeline(new KeyFrame(Duration.millis(200), event -> {
            if (dirty.getAndSet(false) || hasActive) refresh();
        }));
        timeline.setCycleCount(Animation.INDEFINITE);
        timeline.play();
        return view;
    }

    void setPreparation(String text) {
        preparation.setText(text == null ? "" : text);
        preparation.setVisible(text != null);
        preparation.setManaged(text != null);
    }

    private void refresh() {
        if (stopped) return;
        List<TransferSession> sessions = services.transfers().all();
        List<String> order = new ArrayList<>();
        List<TransferRow> visible = new ArrayList<>();
        hasActive = false;
        // Newest transfers appear first while existing cards retain their controls.
        for (int i = sessions.size() - 1; i >= 0; i--) {
            TransferSession session = sessions.get(i).snapshot();
            String id = session.transferId();
            TransferRow row = cards.computeIfAbsent(id, key -> new TransferRow(key, this::cancel));
            row.update(session);
            row.setCancelling(cancelling.contains(id));
            order.add(id);
            visible.add(row);
            hasActive |= !session.status().isTerminal();
        }
        if (!displayed.equals(order)) {
            cards.keySet().retainAll(new HashSet<>(order));
            rows.getChildren().setAll(visible);
            displayed = List.copyOf(order);
        }
        empty.setVisible(order.isEmpty());
    }

    private void cancel(String id) {
        if (stopped || !cancelling.add(id)) return;
        TransferRow row = cards.get(id);
        if (row != null) row.setCancelling(true);
        try {
            services.tasks().submit(() -> {
                try {
                    services.engine().cancel(id);
                    Platform.runLater(() -> finishCancel(id, null));
                } catch (RuntimeException failure) {
                    Platform.runLater(() -> finishCancel(id, failure));
                }
            });
        } catch (RuntimeException failure) {
            finishCancel(id, failure);
        }
    }

    private void finishCancel(String id, Throwable failure) {
        cancelling.remove(id);
        if (stopped) return;
        refresh();
        if (failure != null) {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            if (rows.getScene() != null) alert.initOwner(rows.getScene().getWindow());
            alert.setTitle("Could not cancel transfer");
            alert.setHeaderText("The cancellation could not be requested");
            String message = failure.getMessage();
            alert.setContentText(message == null || message.isBlank() ? "Please try again." : message);
            alert.show();
        }
    }

    public void stop() {
        stopped = true;
        if (timeline != null) timeline.stop();
        services.transfers().removeListener(listener);
    }
}
