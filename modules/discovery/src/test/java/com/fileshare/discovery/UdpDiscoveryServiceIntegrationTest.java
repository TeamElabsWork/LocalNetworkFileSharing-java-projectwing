package com.fileshare.discovery;

import com.fileshare.contracts.config.AppConfig;
import com.fileshare.contracts.model.PeerStatus;
import com.fileshare.contracts.port.TaskRunner;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

class UdpDiscoveryServiceIntegrationTest {
    private final InetAddress loopback = InetAddress.getLoopbackAddress();

    private AppConfig config(String id, int udpPort, int tcpPort) {
        return new AppConfig(id, "Laptop " + id, udpPort, tcpPort, 50, 250, 65536, Path.of("downloads"), 0);
    }

    @Test
    void twoServicesDiscoverExpireAndRecover() throws Exception {
        int[] ports = availablePorts();
        var aPeers = new InMemoryPeerDirectory();
        var bPeers = new InMemoryPeerDirectory();
        try (var runner = new TestRunner()) {
            var a = new UdpDiscoveryService(config("a", ports[0], 31001), aPeers, runner,
                    () -> List.of(new InetSocketAddress(loopback, ports[1])));
            var b = new UdpDiscoveryService(config("b", ports[1], 31002), bPeers, runner,
                    () -> List.of(new InetSocketAddress(loopback, ports[0])));
            try {
                a.start();
                b.start();
                await(() -> online(aPeers, "b") && online(bPeers, "a"));
                assertEquals(31002, aPeers.find("b").orElseThrow().tcpPort());
                assertEquals(loopback, bPeers.find("a").orElseThrow().address());
                assertTrue(aPeers.find("a").isEmpty());
                assertTrue(bPeers.find("b").isEmpty());
                a.stop();
                await(() -> bPeers.find("a").map(p -> p.status() == PeerStatus.OFFLINE).orElse(false));
                a.start();
                await(() -> online(bPeers, "a") && online(aPeers, "b"));
            } finally {
                a.stop();
                b.stop();
            }
        }
    }

    @Test
    void malformedAndSelfPacketsDoNotStopListener() throws Exception {
        int port = availablePorts()[0];
        var peers = new InMemoryPeerDirectory();
        try (var runner = new TestRunner(); var sender = new DatagramSocket(0, loopback)) {
            var service = new UdpDiscoveryService(config("a", port, 31001), peers, runner, List::of);
            try {
                service.start();
                send(sender, port, new byte[] {1, 2, 3});
                send(sender, port, new DiscoveryMessage(DiscoveryMessage.Type.DISCOVER, "a", "Self", 31001).encode());
                send(sender, port, new DiscoveryMessage(DiscoveryMessage.Type.DISCOVER_RESPONSE, "b", "Other", 31002).encode());
                await(() -> online(peers, "b"));
                assertEquals(1, peers.snapshot().size());
                assertTrue(peers.find("a").isEmpty());
            } finally {
                service.stop();
            }
        }
    }

    @Test
    void repeatedAndConcurrentLifecycleReleasesSocket() throws Exception {
        int port = availablePorts()[0];
        try (var runner = new TestRunner()) {
            var service = new UdpDiscoveryService(config("a", port, 31001), new InMemoryPeerDirectory(), runner, List::of);
            try {
                for (int i = 0; i < 50; i++) {
                    service.start();
                    service.start();
                    service.stop();
                    service.stop();
                }
                List<Future<?>> tasks = new ArrayList<>();
                for (int i = 0; i < 20; i++) {
                    tasks.add(runner.submit(() -> {
                        try { service.start(); } catch (IOException failure) { throw new RuntimeException(failure); }
                    }));
                    tasks.add(runner.submit(service::stop));
                }
                for (Future<?> task : tasks) task.get(5, TimeUnit.SECONDS);
            } finally {
                service.stop();
            }
            try (var rebound = new DatagramSocket(port)) {
                assertEquals(port, rebound.getLocalPort());
            }
        }
    }

    @Test
    void broadcastAttemptsRemainingTargetsAfterFailure() {
        var listener = new DiscoveryListener(config("a", 31001, 31002), new InMemoryPeerDirectory());
        var targets = List.of(new InetSocketAddress(loopback, 31001), new InetSocketAddress(loopback, 31002));
        List<Integer> attempted = new ArrayList<>();
        listener.sendToAll(new byte[] {1}, targets, packet -> {
            attempted.add(packet.getPort());
            if (packet.getPort() == 31001) throw new IOException("simulated interface failure");
        });
        assertEquals(List.of(31001, 31002), attempted);
    }

    @Test
    void failedStartupClosesSocketAndCancelsScheduledWork() throws Exception {
        int port = availablePorts()[0];
        try (var runner = new TestRunner()) {
            TaskRunner rejecting = new TaskRunner() {
                private int schedules;
                @Override public Future<?> submit(Runnable task) { return runner.submit(task); }
                @Override public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, long initial, long period) {
                    if (++schedules == 2) throw new RejectedExecutionException("simulated shutdown");
                    return runner.scheduleAtFixedRate(task, initial, period);
                }
                @Override public void shutdown() { runner.shutdown(); }
            };
            var service = new UdpDiscoveryService(config("a", port, 31001), new InMemoryPeerDirectory(), rejecting, List::of);
            assertThrows(RejectedExecutionException.class, service::start);
            try (var rebound = new DatagramSocket(port)) {
                assertEquals(port, rebound.getLocalPort());
            }
            assertTrue(runner.pool.getQueue().isEmpty());
            try {
                service.start();
            } finally {
                service.stop();
            }
        }
    }

    private static boolean online(InMemoryPeerDirectory peers, String id) {
        return peers.find(id).map(p -> p.status() == PeerStatus.ONLINE).orElse(false);
    }

    private void send(DatagramSocket sender, int port, byte[] bytes) throws IOException {
        sender.send(new DatagramPacket(bytes, bytes.length, loopback, port));
    }

    private int[] availablePorts() throws IOException {
        try (var a = new DatagramSocket(0, loopback); var b = new DatagramSocket(0, loopback)) {
            return new int[] {a.getLocalPort(), b.getLocalPort()};
        }
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(6).toNanos();
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(20);
        assertTrue(condition.getAsBoolean(), "Timed out waiting for discovery state");
    }

    /** Test implementation of the application's task runner. */
    private static final class TestRunner implements TaskRunner, AutoCloseable {
        private final ScheduledThreadPoolExecutor pool = new ScheduledThreadPoolExecutor(8);
        TestRunner() { pool.setRemoveOnCancelPolicy(true); }
        @Override public Future<?> submit(Runnable task) { return pool.submit(task); }
        @Override public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, long initial, long period) {
            return pool.scheduleAtFixedRate(task, initial, period, TimeUnit.MILLISECONDS);
        }
        @Override public void shutdown() { pool.shutdownNow(); }
        @Override public void close() { shutdown(); }
    }
}
