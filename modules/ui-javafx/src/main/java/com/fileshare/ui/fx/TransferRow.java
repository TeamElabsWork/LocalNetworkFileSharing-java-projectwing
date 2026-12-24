package com.fileshare.ui.fx;

import com.fileshare.contracts.model.ProgressSnapshot;
import com.fileshare.contracts.model.TransferDirection;
import com.fileshare.contracts.model.TransferSession;
import com.fileshare.contracts.model.TransferStatus;
import com.fileshare.contracts.util.FormatUtils;
import javafx.css.PseudoClass;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;

/** A reusable card for one transfer. All methods run on the JavaFX thread. */
final class TransferRow extends VBox {
    private final Label title = new Label();
    private final Label details = new Label();
    private final Label status = new Label();
    private final ProgressBar progress = new ProgressBar();
    private final Button cancel = new Button("Cancel");
    private TransferStatus lastStatus;
    private ProgressSnapshot lastProgress;
    private String lastMessage;
    private PseudoClass statusClass;
    private boolean cancelling;

    TransferRow(String transferId, Consumer<String> onCancel) {
        super(7);
        getStyleClass().add("transfer-row");
        setPadding(new Insets(12));
        title.getStyleClass().add("transfer-title");
        title.setWrapText(true);
        title.setMinWidth(0);
        title.setMaxWidth(Double.MAX_VALUE);
        status.getStyleClass().add("transfer-status");
        status.setWrapText(true);
        details.getStyleClass().add("transfer-details");
        details.setWrapText(true);
        progress.setMaxWidth(Double.MAX_VALUE);
        cancel.setOnAction(event -> onCancel.accept(transferId));
        HBox.setHgrow(title, Priority.ALWAYS);
        HBox header = new HBox(8, title, cancel);
        getChildren().addAll(header, progress, details, status);
    }

    void update(TransferSession session) {
        ProgressSnapshot snapshot = session.progress().progressSnapshot();
        TransferStatus current = session.status();
        String message = session.message().orElse("");
        if (current == lastStatus && snapshot.equals(lastProgress) && Objects.equals(message, lastMessage)) return;
        lastStatus = current;
        lastProgress = snapshot;
        lastMessage = message;

        String peer = session.peer().map(p -> p.deviceName()).orElse("Unknown device");
        String direction = session.direction() == TransferDirection.UPLOAD ? "Sending" : "Receiving";
        title.setText(session.file().fileName() + " · " + direction + " · " + peer);
        progress.setProgress(Math.max(0, Math.min(1, snapshot.percentage() / 100.0)));
        String eta = current == TransferStatus.COMPLETED ? "0s"
                : current.isTerminal() || snapshot.etaSeconds() < 0 ? "Unknown" : FormatUtils.formatDuration(snapshot.etaSeconds());
        String speed = current.isTerminal() ? "—" : FormatUtils.formatSpeed(snapshot.bytesPerSecond());
        details.setText(String.format(Locale.ROOT, "%.0f%% · %s / %s · %s · ETA %s", snapshot.percentage(),
                FormatUtils.formatBytes(snapshot.transferredBytes()), FormatUtils.formatBytes(snapshot.totalBytes()), speed, eta));
        String label = switch (current) {
            case COMPLETED -> "Completed (verified)";
            case FAILED -> "Failed";
            case CANCELLED -> "Cancelled";
            case REJECTED -> "Rejected";
            case PENDING -> "Pending";
            case CONNECTING -> "Connecting";
            case RUNNING -> "Transferring";
            case VERIFYING -> "Verifying";
        };
        status.setText(message.isBlank() ? label : label + " · " + message);
        if (statusClass != null) status.pseudoClassStateChanged(statusClass, false);
        statusClass = PseudoClass.getPseudoClass(current.name().toLowerCase(Locale.ROOT));
        status.pseudoClassStateChanged(statusClass, true);
        updateCancel();
    }

    void setCancelling(boolean value) {
        cancelling = value;
        updateCancel();
    }

    private void updateCancel() {
        cancel.setDisable(cancelling || lastStatus == null || lastStatus.isTerminal());
        cancel.setText(cancelling ? "Cancelling..." : "Cancel");
    }
}
