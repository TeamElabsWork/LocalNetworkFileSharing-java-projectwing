package com.fileshare.ui.fx;

import com.fileshare.contracts.config.AppConfig;
import com.fileshare.contracts.model.FileMetadata;
import com.fileshare.contracts.port.ApprovalDecision;
import com.fileshare.contracts.port.PeerDirectory;
import com.fileshare.contracts.port.UiServices;
import com.fileshare.ui.fx.IncomingRequestController.Request;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class IncomingRequestControllerTest {
    @TempDir Path folder;
    private final BlockingQueue<Runnable> events = new LinkedBlockingQueue<>();
    private final PeerDirectory peers = (PeerDirectory) Proxy.newProxyInstance(
            PeerDirectory.class.getClassLoader(), new Class<?>[]{PeerDirectory.class},
            (proxy, method, args) -> {
                if (method.getName().equals("snapshot")) return List.of();
                throw new AssertionError(method);
            });
    private final UiServices services = new UiServices(AppConfig.defaults(), peers, null, null);
    private Request visible;
    private final IncomingRequestController controller = new IncomingRequestController(
            services, events::add, request -> {
                assertNull(visible, "dialogs must never overlap");
                visible = request;
                return () -> visible = null;
            }, TimeUnit.SECONDS.toNanos(10));

    private FileMetadata file(String id) {
        return new FileMetadata(id, id + ".txt", 1024, "0".repeat(64));
    }

    private CompletableFuture<ApprovalDecision> submit(String id) {
        return CompletableFuture.supplyAsync(() ->
                controller.onIncomingRequest(file(id), InetAddress.getLoopbackAddress()));
    }

    private void nextEvent() throws InterruptedException {
        Runnable event = events.poll(3, TimeUnit.SECONDS);
        assertNotNull(event);
        event.run();
    }

    @AfterEach void stop() { controller.close(); }

    @Test void serializesAcceptAndReject() throws Exception {
        var first = submit("first");
        nextEvent();
        var second = submit("second");
        nextEvent();
        assertEquals("first", visible.file().transferId());
        assertFalse(second.isDone());
        visible.accept(folder);
        assertEquals(ApprovalDecision.accept(folder), first.get(3, TimeUnit.SECONDS));
        nextEvent();
        assertEquals("second", visible.file().transferId());
        visible.reject("Declined");
        assertEquals(ApprovalDecision.reject("Declined"), second.get(3, TimeUnit.SECONDS));
        nextEvent();
        assertNull(visible);
    }

    @Test void shutdownRejectsVisibleQueuedAndSubsequentRequests() throws Exception {
        var first = submit("a");
        nextEvent();
        var second = submit("b");
        nextEvent();
        controller.close();
        assertNull(visible);
        for (var result : List.of(first, second, submit("c"))) {
            var decision = result.get(3, TimeUnit.SECONDS);
            assertFalse(decision.accepted());
            assertTrue(decision.reason().contains("closed"));
        }
    }

    @Test void expiresEvenIfFxNeverRunsAndCleanupIsUnavailable() {
        try (var timed = new IncomingRequestController(services, action -> {
            if (!events.offer(action) || events.size() > 1) throw new IllegalStateException("Toolkit stopped");
        }, request -> fail("Expired prompt must not appear"), TimeUnit.MILLISECONDS.toNanos(20))) {
            var decision = timed.onIncomingRequest(file("timeout"), null);
            assertFalse(decision.accepted());
            assertTrue(decision.reason().contains("time"));
            events.remove().run();
        }
    }

    @Test void lateClickCannotAcceptAnExpiredRequest() {
        var request = new Request(file("late"), "peer", System.nanoTime() - 1, new CompletableFuture<>());
        request.accept(folder);
        assertFalse(request.answer().join().accepted());
    }

    @Test void rejectsFileAsDestination() throws Exception {
        var result = submit("invalid");
        nextEvent();
        visible.accept(Files.createFile(folder.resolve("regular-file")));
        var decision = result.get(3, TimeUnit.SECONDS);
        assertFalse(decision.accepted());
        assertTrue(decision.reason().contains("folder"));
    }
}
