package com.fileshare.discovery;

import com.fileshare.contracts.config.AppConfig;
import com.fileshare.contracts.port.DiscoveryService;
import com.fileshare.contracts.port.PeerDirectory;
import com.fileshare.contracts.port.TaskRunner;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledFuture;

public class UdpDiscoveryService implements DiscoveryService {

    private final AppConfig config;
    private final PeerDirectory directory;
    private final TaskRunner executor;
    private DiscoveryListener listener;
    private Future<?> listenerTask;
    private ScheduledFuture<?> broadcasterTask;
    private ScheduledFuture<?> sweeperTask;
    private boolean running;

    public UdpDiscoveryService(AppConfig config, PeerDirectory directory, TaskRunner executor) {
        this.config = config;
        this.directory = directory;
        this.executor = executor;
    }

    @Override
    public synchronized void start() throws IOException {
        if (running) {
            return;
        }

        DiscoveryListener newListener = new DiscoveryListener(config, directory);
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
                    () -> directory.markStaleOffline(Duration.ofMillis(config.peerTimeoutMs()), Instant.now()),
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
