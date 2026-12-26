package com.fileshare.discovery;

import com.fileshare.contracts.config.AppConfig;
import com.fileshare.contracts.port.DiscoveryService;
import com.fileshare.contracts.port.PeerDirectory;
import com.fileshare.contracts.port.TaskRunner;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledFuture;
import java.util.function.Supplier;

public class UdpDiscoveryService implements DiscoveryService {

    private final AppConfig config;
    private final PeerDirectory directory;
    private final TaskRunner executor;
    private final Supplier<List<InetSocketAddress>> destinations;
    private DiscoveryListener listener;
    private Future<?> listenerTask;
    private ScheduledFuture<?> broadcasterTask;
    private ScheduledFuture<?> sweeperTask;
    private boolean running;

    public UdpDiscoveryService(AppConfig config, PeerDirectory directory, TaskRunner executor) {
        this(config, directory, executor, () -> NetworkUtils.broadcastAddresses().stream()
                .map(address -> new InetSocketAddress(address, config.discoveryPort())).toList());
    }

    UdpDiscoveryService(AppConfig config, PeerDirectory directory, TaskRunner executor,
                        Supplier<List<InetSocketAddress>> destinations) {
        this.config = config;
        this.directory = directory;
        this.executor = executor;
        this.destinations = destinations;
    }

    @Override
    public synchronized void start() throws IOException {
        if (running) {
            return;
        }

        DiscoveryListener newListener = new DiscoveryListener(config, directory, destinations, this::listenerTerminated);
        newListener.open();
        Future<?> newListenerTask;
        try {
            newListenerTask = executor.submit(newListener);
        } catch (RuntimeException exception) {
            newListener.stop();
            throw exception;
        }
        ScheduledFuture<?> newBroadcasterTask = null;
        ScheduledFuture<?> newSweeperTask = null;
        try {
            newBroadcasterTask = executor.scheduleAtFixedRate(
                    new DiscoveryBroadcaster(newListener), 0, config.discoveryIntervalMs());
            newSweeperTask = executor.scheduleAtFixedRate(
                    () -> {
                        if (!newListener.isStopped()) {
                            directory.markStaleOffline(Duration.ofMillis(config.peerTimeoutMs()), Instant.now());
                        }
                    },
                    1_000, 1_000);
            listener = newListener;
            listenerTask = newListenerTask;
            broadcasterTask = newBroadcasterTask;
            sweeperTask = newSweeperTask;
            running = true;
        } catch (RuntimeException exception) {
            newListener.stop();
            newListenerTask.cancel(true);
            if (newBroadcasterTask != null) {
                newBroadcasterTask.cancel(true);
            }
            if (newSweeperTask != null) {
                newSweeperTask.cancel(true);
            }
            throw exception;
        }
    }

    private synchronized void listenerTerminated(DiscoveryListener ended) {
        if (listener != ended) return;
        // The listener has already closed its socket. Do not interrupt its own worker.
        listenerTask = null;
        stop();
    }

    @Override
    public synchronized void stop() {
        if (listener != null) {
            listener.stop();
        }
        if (listenerTask != null) {
            listenerTask.cancel(true);
        }
        if (broadcasterTask != null) {
            broadcasterTask.cancel(true);
        }
        if (sweeperTask != null) {
            sweeperTask.cancel(true);
        }
        listener = null;
        listenerTask = null;
        broadcasterTask = null;
        sweeperTask = null;
        running = false;
    }

    @Override
    public PeerDirectory peers() {
        return directory;
    }
}
