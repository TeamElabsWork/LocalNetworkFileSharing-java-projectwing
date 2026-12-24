package com.fileshare.ui.fx;

import com.fileshare.contracts.port.UiServices;
import com.fileshare.contracts.model.Peer;
import com.fileshare.contracts.model.TransferSession;
import com.fileshare.contracts.port.ApprovalDecision;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.Parent;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.List;
import java.util.ArrayList;

/**
 * Coordinates the main dashboard.
 * RULES: no network or disk work on the JavaFX thread; update the UI from workers only through Platform.runLater or
 * JavaFX properties; use ONLY the {@link UiServices} (never another module's classes).
 */
public class MainController {

    private final UiServices services;
    private final ObservableList<String> transfers = FXCollections.observableArrayList();
    private final Label status = new Label();
    private Timeline refreshTimeline;
    private DeviceController deviceController;
    private final SendFileController sendController;
    private final IncomingRequestController incomingController;
    private String incomingNotice;
    private PauseTransition noticeTimer;

    public MainController(UiServices services) {
        this.services = services;
        this.sendController = new SendFileController(services, this::refresh);
        this.incomingController = new IncomingRequestController(services,
                () -> status.getScene() == null ? null : status.getScene().getWindow(), this::showIncomingNotice);
        services.engine().setIncomingRequestHandler(incomingController);
    }

    public Parent createView() {
        BorderPane dashboard = new BorderPane();
        dashboard.getStyleClass().add("dashboard");
        dashboard.setPadding(new Insets(20));
        dashboard.setTop(createHeader());
        dashboard.setCenter(createContent());
        dashboard.setBottom(createStatusBar());

        refresh();
        refreshTimeline = new Timeline(new KeyFrame(Duration.seconds(1), event -> refresh()));
        refreshTimeline.setCycleCount(Animation.INDEFINITE);
        refreshTimeline.play();
        return dashboard;
    }

    public void stop() {
        incomingController.close();
        if (noticeTimer != null) noticeTimer.stop();
        services.engine().setIncomingRequestHandler((file, sender) ->
                ApprovalDecision.reject("Application window is closed."));
        sendController.stop();
        if (deviceController != null) deviceController.stop();
        if (refreshTimeline != null) {
            refreshTimeline.stop();
        }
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
        deviceController = new DeviceController(services.peers(), services.config().tcpPort(),
                peer -> sendController.chooseAndSend(peer, status.getScene().getWindow()), sendController.preparingProperty());
        ListView<String> transferList = new ListView<>(transfers);
        transferList.setPlaceholder(new Label("No transfers yet"));
        transferList.getStyleClass().add("dashboard-list");

        VBox peerPanel = createPanel("Devices", deviceController.createView());
        VBox transferPanel = createPanel("Transfers", transferList);
        SplitPane content = new SplitPane(peerPanel, transferPanel);
        content.setOrientation(Orientation.HORIZONTAL);
        content.setDividerPositions(0.48);
        content.getStyleClass().add("dashboard-content");
        BorderPane.setMargin(content, new Insets(0, 0, 16, 0));
        return content;
    }

    private VBox createPanel(String title, Node content) {
        Label heading = new Label(title);
        heading.getStyleClass().add("section-title");
        VBox panel = new VBox(10, heading, content);
        panel.getStyleClass().add("dashboard-panel");
        VBox.setVgrow(content, Priority.ALWAYS);
        return panel;
    }

    private HBox createStatusBar() {
        status.getStyleClass().add("status-text");
        HBox bar = new HBox(status);
        bar.getStyleClass().add("status-bar");
        return bar;
    }

    private void refresh() {
        List<TransferSession> currentTransfers = services.transfers().all();
        List<String> rows = new ArrayList<>();
        String preparation = sendController.preparationLabel();
        if (preparation != null) rows.add(preparation);
        currentTransfers.stream().map(MainController::transferSummary).forEach(rows::add);
        transfers.setAll(rows);
        long active = currentTransfers.stream().filter(session -> !session.status().isTerminal()).count();
        status.setText(incomingNotice != null ? incomingNotice
                : deviceController.count() + " devices   ·   " + active + " active transfers");
    }

    private void showIncomingNotice(String message) {
        incomingNotice = message;
        if (noticeTimer != null) noticeTimer.stop();
        noticeTimer = new PauseTransition(Duration.seconds(8));
        noticeTimer.setOnFinished(event -> { incomingNotice = null; refresh(); });
        noticeTimer.play();
        refresh();
    }

    private static String transferSummary(TransferSession transfer) {
        double percentage = transfer.progress().progressSnapshot().percentage();
        String peerName = transfer.peer().map(Peer::deviceName).orElse("Unknown device");
        return String.format("%s   ·   %s   ·   %s   ·   %.0f%%",
                transfer.file().fileName(), peerName, transfer.status(), percentage);
    }
}
