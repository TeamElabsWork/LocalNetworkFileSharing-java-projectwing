package com.fileshare.ui.fx;

import com.fileshare.contracts.model.Peer;
import com.fileshare.contracts.model.PeerStatus;
import com.fileshare.contracts.model.TransferDirection;
import com.fileshare.contracts.model.TransferSession;
import com.fileshare.contracts.model.TransferStatus;
import com.fileshare.contracts.port.TransferListener;
import com.fileshare.contracts.port.UiServices;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.scene.control.Alert;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Future;

/** Chooses a file on the JavaFX thread and starts the transfer on the shared worker runner. */
final class SendFileController {
    private final UiServices services;
    private final Runnable refresh;
    private final ReadOnlyBooleanWrapper preparing = new ReadOnlyBooleanWrapper();
    private String preparationLabel;
    private Future<?> task;
    private boolean stopped;
    private Window owner;
    private final Set<String> reportedFailures = new HashSet<>();
    private final TransferListener listener = session -> {
        if (session.direction() == TransferDirection.UPLOAD && session.status() == TransferStatus.FAILED) {
            Platform.runLater(() -> showTransferFailure(session));
        }
    };

    SendFileController(UiServices services, Runnable refresh) {
        this.services = services;
        this.refresh = refresh;
        services.transfers().addListener(listener);
    }

    ReadOnlyBooleanProperty preparingProperty() { return preparing.getReadOnlyProperty(); }
    String preparationLabel() { return preparing.get() ? preparationLabel : null; }

    void chooseAndSend(Peer peer, Window owner) {
        if (stopped || preparing.get() || peer.status() != PeerStatus.ONLINE) return;
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Send file to " + peer.deviceName());
        File file = chooser.showOpenDialog(owner);
        if (file == null) return;
        this.owner = owner;

        preparationLabel = "Preparing...   ·   " + file.getName() + "   ·   " + peer.deviceName();
        preparing.set(true);
        refresh.run();
        try {
            task = services.tasks().submit(() -> {
                try {
                    Peer current = services.peers().find(peer.peerId())
                            .orElseThrow(() -> new IOException("The selected device is no longer available."));
                    if (current.status() != PeerStatus.ONLINE) throw new IOException("The selected device is offline.");
                    TransferSession session = services.engine().send(current, file.toPath());
                    Platform.runLater(() -> {
                        finish(owner, null);
                        if (session.status() == TransferStatus.FAILED) showTransferFailure(session);
                    });
                } catch (IOException | RuntimeException failure) {
                    Platform.runLater(() -> finish(owner, failure));
                }
            });
        } catch (RuntimeException failure) {
            finish(owner, failure);
        }
    }

    private void finish(Window owner, Throwable failure) {
        if (stopped) return;
        task = null;
        preparing.set(false);
        refresh.run();
        if (failure != null) {
            String message = failure.getMessage();
            showError(owner, "The transfer could not be started", message);
        }
    }

    private void showTransferFailure(TransferSession session) {
        if (stopped || owner == null || !reportedFailures.add(session.transferId())) return;
        showError(owner, "Could not send " + session.file().fileName(), session.message().orElse(null));
    }

    private static void showError(Window owner, String heading, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        if (owner != null) alert.initOwner(owner);
        alert.setTitle("Could not send file");
        alert.setHeaderText(heading);
        alert.setContentText(message == null || message.isBlank() ? "Please check the file and device, then try again." : message);
        alert.show();
    }

    void stop() {
        stopped = true;
        services.transfers().removeListener(listener);
        if (task != null) task.cancel(true);
    }
}
