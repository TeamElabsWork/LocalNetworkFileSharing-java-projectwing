package com.fileshare.discovery;

import com.fileshare.contracts.model.Peer;
import com.fileshare.contracts.model.PeerStatus;
import com.fileshare.contracts.port.PeerDirectory;
import com.fileshare.contracts.port.PeerDirectoryEvent;
import com.fileshare.contracts.port.PeerDirectoryListener;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;

public class InMemoryPeerDirectory implements PeerDirectory {

    private static final Logger LOGGER =
            Logger.getLogger(InMemoryPeerDirectory.class.getName());

    private final Map<String, Peer> peers = new HashMap<>();

    private final Object lock = new Object();

    private final List<PeerDirectoryListener> listeners =
            new CopyOnWriteArrayList<>();

    @Override
    public void addListener(PeerDirectoryListener listener) {
        listeners.add(Objects.requireNonNull(listener));
    }

    @Override
    public void removeListener(PeerDirectoryListener listener) {
        listeners.remove(Objects.requireNonNull(listener));
    }

    @Override
    public void upsert(Peer peer) {
        Objects.requireNonNull(peer);

        PeerDirectoryEvent event = null;

        synchronized (lock) {
            Peer previous = peers.get(peer.peerId());

            if (previous == null) {
                peers.put(peer.peerId(), peer);

                event = new PeerDirectoryEvent(
                        PeerDirectoryEvent.Type.PEER_ADDED, peer);

            } else {
                peers.put(peer.peerId(), peer);

                if (!sameDetails(previous, peer)) {
                    event = new PeerDirectoryEvent(
                            PeerDirectoryEvent.Type.PEER_UPDATED, peer);
                }
            }
        }

        if (event != null) {
            notifyListeners(event);
        }
    }

    private boolean sameDetails(Peer first, Peer second) {
        return first.deviceName().equals(second.deviceName())
                && first.address().equals(second.address())
                && first.tcpPort() == second.tcpPort()
                && first.status() == second.status();
    }

    @Override
    public Optional<Peer> find(String peerId) {
        synchronized (lock) {
            return Optional.ofNullable(peers.get(peerId));
        }
    }

    @Override
    public void remove(String peerId) {
        Peer removed;

        synchronized (lock) {
            removed = peers.remove(peerId);
        }

        if (removed != null) {
            notifyListeners(new PeerDirectoryEvent(
                    PeerDirectoryEvent.Type.PEER_REMOVED, removed));
        }
    }

    @Override
    public List<Peer> snapshot() {
        synchronized (lock) {
            return peers.values()
                    .stream()
                    .sorted(Comparator.comparing(Peer::deviceName))
                    .toList();
        }
    }

    @Override
    public int markStaleOffline(Duration timeout, Instant now) {
        Objects.requireNonNull(timeout);
        Objects.requireNonNull(now);

        List<PeerDirectoryEvent> events = new ArrayList<>();

        synchronized (lock) {
            for (Map.Entry<String, Peer> entry : peers.entrySet()) {
                Peer peer = entry.getValue();

                boolean stale = peer.lastSeen()
                        .plus(timeout)
                        .isBefore(now);

                if (stale && peer.status() == PeerStatus.ONLINE) {
                    Peer offlinePeer = peer.withStatus(PeerStatus.OFFLINE);

                    entry.setValue(offlinePeer);

                    events.add(new PeerDirectoryEvent(
                            PeerDirectoryEvent.Type.PEER_OFFLINE,
                            offlinePeer));
                }
            }
        }

        for (PeerDirectoryEvent event : events) {
            notifyListeners(event);
        }

        return events.size();
    }

    private void notifyListeners(PeerDirectoryEvent event) {
        for (PeerDirectoryListener listener : listeners) {
            try {
                listener.onPeerDirectoryChanged(event);
            } catch (RuntimeException exception) {
                LOGGER.log(
                        Level.WARNING,
                        "Peer directory listener failed",
                        exception);
            }
        }
    }
}
