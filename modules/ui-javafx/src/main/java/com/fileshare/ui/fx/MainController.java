package com.fileshare.ui.fx;

import com.fileshare.contracts.port.UiServices;
import com.fileshare.contracts.model.Peer;
import com.fileshare.contracts.model.TransferSession;
import com.fileshare.contracts.port.TransferListener;
import javafx.application.Platform;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.List;

/**
 * Coordinates the main dashboard.
 * RULES: no network or disk work on the JavaFX thread; update the UI from workers only through Platform.runLater or
 * JavaFX properties; use ONLY the {@link UiServices} (never another module's classes).
 */
public class MainController {

    private final UiServices services;
    private final ObservableList<String> peers = FXCollections.observableArrayList();
    private final ObservableList<String> transfers = FXCollections.observableArrayList();
    private final Label status = new Label();
    private Timeline refreshTimeline;
    private boolean refreshFailureShowing;
    private TransferHistoryController historyController;
    private final TransferListener historyListener = session -> {
        if (session.status().isTerminal()) {
            Platform.runLater(() -> {
                if (historyController != null) historyController.refreshIfVisible();
            });
        }
    };

    public MainController(UiServices services) {
        this.services = services;
    }

    public Parent createView() {
        BorderPane dashboard = new BorderPane();
        dashboard.getStyleClass().add("dashboard");
        dashboard.setPadding(new Insets(20));
        dashboard.setTop(createHeader());
        dashboard.setCenter(createTabs());
        dashboard.setBottom(createStatusBar());

        refresh();
        refreshTimeline = new Timeline(new KeyFrame(Duration.seconds(1), event -> refresh()));
        refreshTimeline.setCycleCount(Animation.INDEFINITE);
        refreshTimeline.play();
        return dashboard;
    }

    public void stop() {
        services.transfers().removeListener(historyListener);
        if (historyController != null) historyController.stop();
        if (refreshTimeline != null) {
            refreshTimeline.stop();
        }
    }

    private TabPane createTabs() {
        Tab dashboard = new Tab("Dashboard", createContent());
        dashboard.setClosable(false);
        historyController = new TransferHistoryController(services.history());
        Tab history = historyController.createTab();
        services.transfers().addListener(historyListener);
        return new TabPane(dashboard, history);
    }

    private Parent createHeader() {
        Label title = new Label("Local Network File Sharing");
        title.getStyleClass().add("app-title");

        Label device = new Label(services.config().deviceName());
        device.getStyleClass().add("device-name");
        Label address = new Label("IP  " + FxLauncher.localIpAddress());
        Label ports = new Label("UDP  " + services.config().discoveryPort()
                + "     TCP  " + services.config().tcpPort());
        address.getStyleClass().add("device-detail");
        ports.getStyleClass().add("device-detail");

        VBox details = new VBox(4, device, address, ports);
        details.getStyleClass().add("device-details");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox header = new HBox(20, title, spacer, details);
        header.getStyleClass().add("dashboard-header");
        BorderPane.setMargin(header, new Insets(0, 0, 18, 0));
        return header;
    }

    private Parent createContent() {
        ListView<String> peerList = new ListView<>(peers);
        peerList.setPlaceholder(new Label("No devices discovered yet"));
        ListView<String> transferList = new ListView<>(transfers);
        transferList.setPlaceholder(new Label("No active transfers"));

        VBox peerPanel = createPanel("Devices", peerList);
        VBox transferPanel = createPanel("Active transfers", transferList);
        SplitPane content = new SplitPane(peerPanel, transferPanel);
        content.setOrientation(Orientation.HORIZONTAL);
        content.setDividerPositions(0.48);
        content.getStyleClass().add("dashboard-content");
        BorderPane.setMargin(content, new Insets(0, 0, 16, 0));
        return content;
    }

    private VBox createPanel(String title, ListView<String> list) {
        Label heading = new Label(title);
        heading.getStyleClass().add("section-title");
        list.getStyleClass().add("dashboard-list");
        VBox panel = new VBox(10, heading, list);
        panel.getStyleClass().add("dashboard-panel");
        VBox.setVgrow(list, Priority.ALWAYS);
        return panel;
    }

    private HBox createStatusBar() {
        status.getStyleClass().add("status-text");
        HBox bar = new HBox(status);
        bar.getStyleClass().add("status-bar");
        return bar;
    }

    private void refresh() {
        try {
            refreshFromSnapshot();
            refreshFailureShowing = false;
        } catch (RuntimeException failure) {
            if (!refreshFailureShowing) {
                refreshFailureShowing = true;
                ErrorFeedback.show(status.getScene() == null ? null : status.getScene().getWindow(),
                        "Dashboard refresh failed", "The device and transfer lists could not be refreshed.", failure);
            }
        }
    }

    private void refreshFromSnapshot() {
        List<Peer> currentPeers = services.peers().snapshot();
        peers.setAll(currentPeers.stream()
                .map(peer -> peer.deviceName() + "   " + peer.address().getHostAddress()
                        + ":" + peer.tcpPort() + "   " + peer.status())
                .toList());

        List<TransferSession> currentTransfers = services.transfers().active();
        transfers.setAll(currentTransfers.stream().map(MainController::transferSummary).toList());
        status.setText(currentPeers.size() + " devices   ·   " + currentTransfers.size() + " active transfers");
    }

    private static String transferSummary(TransferSession transfer) {
        double percentage = transfer.progress().progressSnapshot().percentage();
        String peerName = transfer.peer().map(Peer::deviceName).orElse("Unknown device");
        return String.format("%s   ·   %s   ·   %s   ·   %.0f%%",
                transfer.file().fileName(), peerName, transfer.status(), percentage);
    }
}
