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
import java.util.function.Function;
import java.util.function.Supplier;

/** Presents incoming requests one at a time. Only worker threads wait for a decision. */
final class IncomingRequestController implements IncomingRequestHandler, AutoCloseable {
    // Leave time for the network engine to send a rejection before its 55-second deadline.
    private static final long TIMEOUT_SECONDS = 50;
    private static final String CLOSED = "Application window is closed.";
    private static final String EXPIRED = "Receiver did not respond in time.";
    private static final System.Logger LOG = System.getLogger(IncomingRequestController.class.getName());

    private final UiServices services;
    private final Consumer<String> notice;
    private final Consumer<Runnable> dispatch;
    private final Function<Request, Runnable> present;
    private final long timeoutNanos;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Set<Request> pending = ConcurrentHashMap.newKeySet();

    // Only the JavaFX thread touches the queue and visible dialog.
    private final ArrayDeque<Request> queue = new ArrayDeque<>();
    private Request active;
    private Runnable dismiss;

    IncomingRequestController(UiServices services, Supplier<Window> owner, Consumer<String> notice) {
        this.services = services;
        this.notice = notice;
        dispatch = Platform::runLater;
        timeoutNanos = TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        present = request -> {
            Window window = owner.get();
            if (window == null || !window.isShowing()) {
                request.reject(CLOSED);
                return null;
            }
            Dialog<ButtonType> dialog = createDialog(request, window);
            dialog.setOnHidden(event -> request.reject("Receiver closed the request."));
            dialog.show();
            return dialog::close;
        };
    }

    IncomingRequestController(UiServices services, Consumer<Runnable> dispatch,
                              Function<Request, Runnable> present, long timeoutNanos) {
        this.services = services;
        this.dispatch = dispatch;
        this.present = present;
        this.timeoutNanos = timeoutNanos;
        this.notice = message -> {};
    }

    @Override
    public ApprovalDecision onIncomingRequest(FileMetadata file, InetAddress sender) {
        if (Platform.isFxApplicationThread()) return ApprovalDecision.reject("Request must be handled on a worker.");
        if (closed.get()) return ApprovalDecision.reject(CLOSED);
        long deadline = System.nanoTime() + timeoutNanos;
        String ip = sender == null ? "Unknown address" : sender.getHostAddress();
        String label = services.peers().snapshot().stream()
                .filter(peer -> peer.address().equals(sender))
                .map(peer -> peer.deviceName() + " (" + ip + ")").findFirst().orElse(ip);
        Request request = new Request(file, label, deadline, new CompletableFuture<>());
        pending.add(request);
        try {
            if (closed.get()) return ApprovalDecision.reject(CLOSED);
            if (!post(() -> enqueue(request))) return ApprovalDecision.reject("Application window is unavailable.");
            ApprovalDecision decision = request.answer().get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
            if (!decision.accepted()) return decision;
            if (request.expired()) return ApprovalDecision.reject(EXPIRED);
            ApprovalDecision validated = validateDestination(decision.destinationDir());
            if (closed.get()) return ApprovalDecision.reject(CLOSED);
            if (Thread.currentThread().isInterrupted()) return ApprovalDecision.reject("Request was interrupted.");
            return request.expired() ? ApprovalDecision.reject(EXPIRED) : validated;
        } catch (TimeoutException timeout) {
            return ApprovalDecision.reject(EXPIRED);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return ApprovalDecision.reject("Request was interrupted.");
        } catch (ExecutionException failure) {
            return ApprovalDecision.reject("Could not obtain the receiver's decision.");
        } finally {
            request.reject("Request is no longer pending.");
            pending.remove(request);
            post(() -> discard(request));
        }
    }

    private boolean post(Runnable action) {
        if (closed.get()) return false;
        try {
            dispatch.accept(action);
            return true;
        } catch (IllegalStateException unavailable) {
            return false;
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
        post(() -> { if (!closed.get()) notice.accept(reason); });
        return ApprovalDecision.reject(reason);
    }

    private void enqueue(Request request) {
        if (closed.get() || request.answer().isDone()) return;
        queue.add(request);
        showNext();
    }

    private void showNext() {
        while (!closed.get() && active == null && !queue.isEmpty()) {
            Request request = queue.remove();
            if (request.answer().isDone()) continue;
            if (request.expired()) {
                request.reject(EXPIRED);
                continue;
            }
            active = request;
            try {
                dismiss = present.apply(request);
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Could not display incoming request", failure);
                request.reject("Could not display the request.");
                active = null;
            }
        }
    }

    private Dialog<ButtonType> createDialog(Request request, Window window) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(window);
        dialog.setTitle("Incoming file request");
        dialog.setHeaderText("Choose whether to receive this file");
        Label error = new Label();
        error.setWrapText(true);
        TextField destination = new TextField(services.config().downloadDir().toAbsolutePath().normalize().toString());
        destination.setEditable(false);
        destination.setPrefColumnCount(32);
        Button browse = new Button("Browse...");
        browse.setOnAction(event -> {
            try {
                DirectoryChooser chooser = new DirectoryChooser();
                chooser.setTitle("Choose destination folder");
                File selected = chooser.showDialog(dialog.getDialogPane().getScene().getWindow());
                if (selected != null && !request.answer().isDone()) {
                    destination.setText(selected.toPath().toAbsolutePath().normalize().toString());
                    error.setText("");
                }
            } catch (RuntimeException failure) {
                error.setText("Could not open that folder. Choose another destination.");
            }
        });
        GridPane form = new GridPane();
        form.setHgap(10);
        form.setVgap(8);
        form.setPadding(new Insets(12, 0, 0, 0));
        form.addRow(0, new Label("Sender"), new Label(request.sender()));
        Label fileName = new Label(request.file().fileName());
        fileName.setWrapText(true);
        fileName.setMaxWidth(360);
        form.addRow(1, new Label("File"), fileName);
        form.addRow(2, new Label("Size"), new Label(FormatUtils.formatBytes(request.file().sizeBytes())));
        form.addRow(3, new Label("Destination"), destination, browse);
        form.add(error, 1, 4);
        dialog.getDialogPane().setContent(form);
        ButtonType accept = new ButtonType("Accept", ButtonBar.ButtonData.OK_DONE);
        ButtonType reject = new ButtonType("Reject", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().addAll(accept, reject);
        dialog.getDialogPane().lookupButton(accept).addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            try {
                request.accept(Path.of(destination.getText()));
            } catch (IllegalArgumentException | SecurityException invalid) {
                event.consume();
                error.setText("Choose a valid destination folder.");
            }
        });
        dialog.getDialogPane().lookupButton(reject).addEventFilter(javafx.event.ActionEvent.ACTION,
                event -> request.answer().complete(ApprovalDecision.reject("Receiver declined the request.")));
        return dialog;
    }

    private void discard(Request request) {
        queue.remove(request);
        if (active != request) return;
        active = null;
        Runnable hide = dismiss;
        dismiss = null;
        if (hide != null) hide.run();
        showNext();
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        pending.forEach(request -> request.reject(CLOSED));
        queue.clear();
        if (active != null) discard(active);
    }

    record Request(FileMetadata file, String sender, long deadline, CompletableFuture<ApprovalDecision> answer) {
        boolean expired() { return System.nanoTime() - deadline >= 0; }
        void reject(String reason) { answer.complete(ApprovalDecision.reject(reason)); }
        void accept(Path path) {
            if (expired()) reject(EXPIRED);
            else answer.complete(ApprovalDecision.accept(path));
        }
    }
}
