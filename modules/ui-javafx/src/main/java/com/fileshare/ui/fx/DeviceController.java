package com.fileshare.ui.fx;

import com.fileshare.contracts.model.Peer;
import com.fileshare.contracts.model.PeerStatus;
import com.fileshare.contracts.port.PeerDirectory;
import com.fileshare.contracts.port.PeerDirectoryListener;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.value.ObservableBooleanValue;
import javafx.css.PseudoClass;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Displays directory changes on the JavaFX thread and keeps selection by peer ID. */
final class DeviceController {
    private static final PseudoClass OFFLINE = PseudoClass.getPseudoClass("offline");
    private final PeerDirectory directory;
    private final int defaultPort;
    private final Consumer<Peer> send;
    private final ObservableBooleanValue preparing;
    private final ListView<Peer> list = new ListView<>();
    private final AtomicBoolean refreshQueued = new AtomicBoolean();
    private final PeerDirectoryListener listener = event -> queueRefresh();
    private volatile boolean stopped;

    DeviceController(PeerDirectory directory, int defaultPort, Consumer<Peer> send, ObservableBooleanValue preparing) {
        this.directory = Objects.requireNonNull(directory);
        this.defaultPort = defaultPort;
        this.send = Objects.requireNonNull(send);
        this.preparing = Objects.requireNonNull(preparing);
    }

    VBox createView() {
        list.getStyleClass().addAll("dashboard-list", "peer-list");
        list.setPlaceholder(new Label("No devices discovered yet"));
        list.setCellFactory(view -> new ListCell<>() {
            @Override protected void updateItem(Peer peer, boolean empty) {
                super.updateItem(peer, empty);
                boolean present = !empty && peer != null;
                pseudoClassStateChanged(OFFLINE, present && peer.status() == PeerStatus.OFFLINE);
                setText(present ? peer.deviceName() + "   ·   " + peer.address().getHostAddress()
                        + "   ·   Port " + peer.tcpPort() + "   ·   " + peer.status() : null);
            }
        });
        Button add = new Button("Add peer manually");
        add.setOnAction(event -> showManualDialog(add));
        Button sendButton = new Button("Send file...");
        sendButton.disableProperty().bind(Bindings.createBooleanBinding(() -> {
            Peer selected = list.getSelectionModel().getSelectedItem();
            return preparing.get() || selected == null || selected.status() != PeerStatus.ONLINE;
        }, list.getSelectionModel().selectedItemProperty(), preparing));
        sendButton.setOnAction(event -> {
            Peer selected = list.getSelectionModel().getSelectedItem();
            if (selected != null && selected.status() == PeerStatus.ONLINE) send.accept(selected);
        });
        VBox content = new VBox(10, list, sendButton, add);
        VBox.setVgrow(list, Priority.ALWAYS);
        directory.addListener(listener);
        queueRefresh();
        return content;
    }

    private void queueRefresh() {
        if (stopped || !refreshQueued.compareAndSet(false, true)) return;
        Platform.runLater(() -> {
            refreshQueued.set(false);
            if (stopped) return;
            Peer selected = list.getSelectionModel().getSelectedItem();
            List<Peer> current = directory.snapshot();
            // Last-seen refreshes do not change what the list displays.
            if (sameDisplay(list.getItems(), current)) return;
            list.getItems().setAll(current);
            if (selected != null) {
                current.stream().filter(peer -> peer.peerId().equals(selected.peerId())).findFirst()
                        .ifPresentOrElse(peer -> list.getSelectionModel().select(peer),
                                () -> list.getSelectionModel().clearSelection());
            }
        });
    }

    private static boolean sameDisplay(List<Peer> left, List<Peer> right) {
        if (left.size() != right.size()) return false;
        for (int i = 0; i < left.size(); i++) {
            Peer a = left.get(i), b = right.get(i);
            if (!a.withLastSeen(b.lastSeen()).equals(b)) return false;
        }
        return true;
    }

    private void showManualDialog(Button owner) {
        Dialog<Peer> dialog = new Dialog<>();
        dialog.initOwner(owner.getScene().getWindow());
        dialog.setTitle("Add peer manually");
        dialog.setHeaderText("Enter the device IP address and TCP port");
        TextField address = new TextField();
        address.setPromptText("192.168.1.20");
        TextField port = new TextField(Integer.toString(defaultPort));
        TextField name = new TextField();
        name.setPromptText("Optional");
        Label error = new Label();
        error.setWrapText(true);
        error.getStyleClass().add("peer-error");
        GridPane form = new GridPane();
        form.setHgap(10);
        form.setVgap(8);
        form.setPadding(new Insets(12, 0, 0, 0));
        form.addRow(0, new Label("IP address"), address);
        form.addRow(1, new Label("TCP port"), port);
        form.addRow(2, new Label("Device name"), name);
        form.add(error, 1, 3);
        dialog.getDialogPane().setContent(form);
        ButtonType addType = new ButtonType("Add", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(addType, ButtonType.CANCEL);
        AtomicReference<Peer> result = new AtomicReference<>();
        dialog.getDialogPane().lookupButton(addType).addEventFilter(ActionEvent.ACTION, event -> {
            try {
                int number;
                try { number = Integer.parseInt(port.getText().trim()); }
                catch (NumberFormatException invalid) { throw new IllegalArgumentException("Enter a valid TCP port."); }
                Peer peer = Peer.manual(address.getText(), number, name.getText());
                boolean exists = directory.snapshot().stream().anyMatch(existing ->
                        existing.address().equals(peer.address()) && existing.tcpPort() == peer.tcpPort());
                if (exists) throw new IllegalArgumentException("This address and port are already in the list.");
                result.set(peer);
            } catch (IllegalArgumentException invalid) {
                error.setText(invalid.getMessage());
                event.consume();
            }
        });
        dialog.setResultConverter(button -> button == addType ? result.get() : null);
        dialog.showAndWait().ifPresent(directory::upsert);
    }

    void stop() {
        stopped = true;
        directory.removeListener(listener);
    }

    int count() { return list.getItems().size(); }
}
