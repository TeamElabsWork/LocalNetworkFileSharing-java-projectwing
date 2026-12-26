package com.fileshare.discovery;

import com.fileshare.contracts.config.AppConfig;
import com.fileshare.contracts.model.Peer;
import com.fileshare.contracts.model.PeerStatus;
import com.fileshare.contracts.port.PeerDirectory;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.time.Instant;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Receives UDP discovery packets, validates them, ignores our own, updates the {@link PeerDirectory} and answers
 * DISCOVER with DISCOVER_RESPONSE.
 */
public class DiscoveryListener implements Runnable {

    private static final Logger LOG = Logger.getLogger(DiscoveryListener.class.getName());

    private final AppConfig config;
    private final PeerDirectory directory;
    private final Supplier<List<InetSocketAddress>> destinations;
    private final Consumer<DiscoveryListener> onExit;
    private volatile DatagramSocket socket;
    private volatile boolean stopped;

    public DiscoveryListener(AppConfig config, PeerDirectory directory) {
        this(config, directory, () -> NetworkUtils.broadcastAddresses().stream()
                .map(address -> new InetSocketAddress(address, config.discoveryPort())).toList(), ignored -> {});
    }

    DiscoveryListener(AppConfig config, PeerDirectory directory, Supplier<List<InetSocketAddress>> destinations,
                      Consumer<DiscoveryListener> onExit) {
        this.config = config;
        this.directory = directory;
        this.destinations = destinations;
        this.onExit = onExit;
    }

    @Override
    public void run() {
        DatagramSocket listener = null;
        try {
            open();
            listener = socket;
            if (listener == null || stopped) {
                return;
            }

            byte[] buffer = new byte[DiscoveryMessage.MAX_PACKET_SIZE + 1];
            while (!stopped && !Thread.currentThread().isInterrupted()) {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                listener.receive(packet);
                try {
                    receive(packet, listener);
                } catch (IOException exception) {
                    if (!stopped) LOG.log(Level.WARNING, "Unable to reply to discovery packet", exception);
                }
            }
        } catch (SocketException exception) {
            if (!stopped) {
                LOG.log(Level.WARNING, "UDP discovery listener socket failed", exception);
            }
        } catch (IOException exception) {
            if (!stopped) {
                LOG.log(Level.WARNING, "Unable to receive UDP discovery packet", exception);
            }
        } finally {
            stop();
            onExit.accept(this);
        }
    }

    public synchronized void open() throws IOException {
        if (stopped) {
            throw new SocketException("UDP discovery listener has been stopped");
        }
        if (socket != null && !socket.isClosed()) {
            return;
        }
        DatagramSocket listener = new DatagramSocket(null);
        try {
            listener.setReuseAddress(true);
            listener.setBroadcast(true);
            listener.bind(new InetSocketAddress(config.discoveryPort()));
            socket = listener;
        } catch (IOException exception) {
            listener.close();
            throw exception;
        }
    }

    public synchronized void stop() {
        stopped = true;
        DatagramSocket current = socket;
        if (current != null) {
            current.close();
        }
        socket = null;
    }

    boolean isStopped() { return stopped; }

    void broadcast() throws IOException {
        DatagramSocket current = socket;
        if (current == null || current.isClosed()) {
            return;
        }
        byte[] data = new DiscoveryMessage(DiscoveryMessage.Type.DISCOVER, config.deviceId(),
                config.deviceName(), config.tcpPort()).encode();
        sendToAll(data, destinations.get(), current::send);
    }

    @FunctionalInterface
    interface PacketSender { void send(DatagramPacket packet) throws IOException; }

    void sendToAll(byte[] data, List<InetSocketAddress> targets, PacketSender sender) {
        for (InetSocketAddress target : targets) {
            try {
                sender.send(new DatagramPacket(data, data.length, target));
            } catch (IOException exception) {
                if (!stopped) LOG.log(Level.WARNING, "Unable to broadcast discovery to " + target, exception);
            }
        }
    }

    void receive(DatagramPacket packet, DatagramSocket listener) throws IOException {
        DiscoveryMessage message = DiscoveryMessage.decode(packet.getData(), packet.getLength()).orElse(null);
        if (message == null || config.deviceId().equals(message.deviceId())) {
            return;
        }

        directory.upsert(new Peer(message.deviceId(), message.deviceName(), packet.getAddress(), message.tcpPort(),
                Instant.now(), PeerStatus.ONLINE));

        if (message.type() == DiscoveryMessage.Type.DISCOVER) {
            byte[] response = new DiscoveryMessage(DiscoveryMessage.Type.DISCOVER_RESPONSE, config.deviceId(),
                    config.deviceName(), config.tcpPort()).encode();
            listener.send(new DatagramPacket(response, response.length, packet.getAddress(), packet.getPort()));
        }
    }
}
