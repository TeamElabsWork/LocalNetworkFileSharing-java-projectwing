package com.fileshare.ui.fx;

import com.fileshare.contracts.model.FileMetadata;
import com.fileshare.contracts.port.ApprovalDecision;
import com.fileshare.contracts.port.IncomingRequestHandler;
import com.fileshare.contracts.port.UiServices;
import com.fileshare.contracts.util.FormatUtils;
import javafx.application.Platform;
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

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Presents incoming requests one at a time. Only worker threads wait for a decision. */
final class IncomingRequestController implements IncomingRequestHandler, AutoCloseable {
    private static final long TIMEOUT_SECONDS = 120;
    private static final System.Logger LOG = System.getLogger(IncomingRequestController.class.getName());

    private final UiServices services;
    private final Supplier<Window> owner;
    private final Consumer<String> notice;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Set<Request> pending = ConcurrentHashMap.newKeySet();

    // Accessed only on the JavaFX thread.
    private final ArrayDeque<Request> queue = new ArrayDeque<>();
    private Request active;
    private Dialog<ButtonType> activeDialog;

    IncomingRequestController(UiServices services, Supplier<Window> owner, Consumer<String> notice) {
        this.services = services;
        this.owner = owner;
        this.notice = notice;
    }

    @Override
    public ApprovalDecision onIncomingRequest(FileMetadata file, InetAddress sender) {
        if (Platform.isFxApplicationThread()) return ApprovalDecision.reject("Request must be handled on a worker.");
        FxThreadAssertions.assertNotFxThread();
        if (closed.get()) return ApprovalDecision.reject("Application window is closed.");
        Request request = new Request(file, sender, new CompletableFuture<>());
        pending.add(request);
        try {
            if (closed.get()) return ApprovalDecision.reject("Application window is closed.");
            try {
                Platform.runLater(() -> enqueue(request));
            } catch (IllegalStateException unavailable) {
                return ApprovalDecision.reject("Application window is unavailable.");
            }
            ApprovalDecision decision;
            try {
                decision = request.answer().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (TimeoutException timeout) {
                request.answer().complete(ApprovalDecision.reject("Receiver did not respond in time."));
                Platform.runLater(() -> discard(request));
                decision = request.answer().getNow(ApprovalDecision.reject("Request timed out."));
            } catch (InterruptedException interrupted) {
                request.answer().complete(ApprovalDecision.reject("Request was interrupted."));
                Platform.runLater(() -> discard(request));
                Thread.currentThread().interrupt();
                return ApprovalDecision.reject("Request was interrupted.");
            } catch (ExecutionException failure) {
                return ApprovalDecision.reject("Could not obtain the receiver's decision.");
            }
            return decision.accepted() ? validateDestination(decision.destinationDir()) : decision;
        } finally {
            pending.remove(request);
        }
    }

    private ApprovalDecision validateDestination(Path destination) {
        if (closed.get()) return ApprovalDecision.reject("Application window is closed.");
        try {
            // Create the configured default folder on the worker when it does not exist yet.
            if (destination.equals(services.config().downloadDir().toAbsolutePath().normalize())) {
                Files.createDirectories(destination);
            }
            if (!Files.isDirectory(destination) || !Files.isWritable(destination)) {
                return destinationFailure("The destination folder is unavailable or not writable.");
            }
            if (closed.get()) return ApprovalDecision.reject("Application window is closed.");
            return ApprovalDecision.accept(destination);
        } catch (IOException | RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Could not prepare the destination folder", failure);
            return destinationFailure("The destination folder could not be prepared.");
        }
    }

    private ApprovalDecision destinationFailure(String reason) {
        Platform.runLater(() -> { if (!closed.get()) notice.accept(reason); });
        return ApprovalDecision.reject(reason);
    }

    private void enqueue(Request request) {
        if (closed.get() || request.answer().isDone()) {
            request.answer().complete(ApprovalDecision.reject("Application window is closed."));
            return;
        }
        queue.add(request);
        showNext();
    }

    private void showNext() {
        if (active != null) return;
        while (!queue.isEmpty()) {
            Request request = queue.remove();
            if (request.answer().isDone()) continue;
            Window window = owner.get();
            if (closed.get() || window == null || !window.isShowing()) {
                request.answer().complete(ApprovalDecision.reject("Application window is closed."));
                continue;
            }
            active = request;
            try {
                activeDialog = createDialog(request, window);
                activeDialog.setOnHidden(event -> {
                    request.answer().complete(ApprovalDecision.reject("Receiver closed the request."));
                    active = null;
                    activeDialog = null;
                    Platform.runLater(this::showNext);
                });
                activeDialog.show();
                return;
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Could not display incoming request", failure);
                request.answer().complete(ApprovalDecision.reject("Could not display the request."));
                active = null;
                activeDialog = null;
            }
        }
    }

    private Dialog<ButtonType> createDialog(Request request, Window window) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(window);
        dialog.setTitle("Incoming file request");
        dialog.setHeaderText("Choose whether to receive this file");
        String ip = request.sender() == null ? "Unknown address" : request.sender().getHostAddress();
        String sender = services.peers().snapshot().stream()
                .filter(peer -> peer.address().equals(request.sender()))
                .map(peer -> peer.deviceName() + " (" + ip + ")").findFirst().orElse(ip);

        TextField destination = new TextField(services.config().downloadDir().toAbsolutePath().normalize().toString());
        destination.setEditable(false);
        destination.setPrefColumnCount(32);
        Button browse = new Button("Browse...");
        browse.setOnAction(event -> {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle("Choose destination folder");
            File selected = chooser.showDialog(dialog.getDialogPane().getScene().getWindow());
            if (selected != null && !request.answer().isDone()) {
                destination.setText(selected.toPath().toAbsolutePath().normalize().toString());
            }
        });
        GridPane form = new GridPane();
        form.setHgap(10);
        form.setVgap(8);
        form.setPadding(new Insets(12, 0, 0, 0));
        form.addRow(0, new Label("Sender"), new Label(sender));
        Label fileName = new Label(request.file().fileName());
        fileName.setWrapText(true);
        fileName.setMaxWidth(360);
        form.addRow(1, new Label("File"), fileName);
        form.addRow(2, new Label("Size"), new Label(FormatUtils.formatBytes(request.file().sizeBytes())));
        form.addRow(3, new Label("Destination"), destination, browse);
        dialog.getDialogPane().setContent(form);
        ButtonType accept = new ButtonType("Accept", ButtonBar.ButtonData.OK_DONE);
        ButtonType reject = new ButtonType("Reject", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().addAll(accept, reject);
        dialog.getDialogPane().lookupButton(accept).addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            Path path = Path.of(destination.getText());
            request.answer().complete(ApprovalDecision.accept(path));
        });
        dialog.getDialogPane().lookupButton(reject).addEventFilter(javafx.event.ActionEvent.ACTION,
                event -> request.answer().complete(ApprovalDecision.reject("Receiver declined the request.")));
        return dialog;
    }

    private void discard(Request request) {
        queue.remove(request);
        if (active == request && activeDialog != null) activeDialog.close();
    }

    /** Called on the JavaFX thread when the main window closes. */
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        pending.forEach(request -> request.answer().complete(ApprovalDecision.reject("Application window is closed.")));
        queue.clear();
        if (activeDialog != null) activeDialog.close();
    }

    private record Request(FileMetadata file, InetAddress sender, CompletableFuture<ApprovalDecision> answer) {}
}
