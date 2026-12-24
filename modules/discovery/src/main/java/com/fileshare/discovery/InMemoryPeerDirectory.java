package com.fileshare.discovery;

import com.fileshare.contracts.model.Peer;
import com.fileshare.contracts.model.PeerStatus;
import com.fileshare.contracts.port.PeerDirectory;
import com.fileshare.contracts.port.PeerDirectoryEvent;
import com.fileshare.contracts.port.PeerDirectoryListener;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static com.fileshare.contracts.port.PeerDirectoryEvent.Type.*;

/**
 * Thread-safe in-memory {@link PeerDirectory}, keyed by peerId. Manual peers do not expire.
 */
public class InMemoryPeerDirectory implements PeerDirectory {

    private final ConcurrentMap<String, Peer> peers = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<PeerDirectoryListener> listeners = new CopyOnWriteArrayList<>();
    private static final System.Logger LOG = System.getLogger(InMemoryPeerDirectory.class.getName());

    @Override
    public void upsert(Peer peer) {
        Objects.requireNonNull(peer, "peer");
        PeerDirectoryEvent event = null;
        synchronized (peers) {
            Peer previous = peers.put(peer.peerId(), peer);
            if (previous == null) event = new PeerDirectoryEvent(PEER_ADDED, peer);
            else if (!previous.withLastSeen(peer.lastSeen()).equals(peer)) {
                event = new PeerDirectoryEvent(previous.status() != PeerStatus.OFFLINE && peer.status() == PeerStatus.OFFLINE
                        ? PEER_OFFLINE : PEER_UPDATED, peer);
            }
        }
        if (event != null) notifyListeners(event);
    }

    @Override
    public Optional<Peer> find(String peerId) {
        return Optional.ofNullable(peers.get(peerId));
    }

    @Override
    public void remove(String peerId) {
        Peer removed;
        synchronized (peers) { removed = peers.remove(peerId); }
        if (removed != null) notifyListeners(new PeerDirectoryEvent(PEER_REMOVED, removed));
    }

    @Override
    public List<Peer> snapshot() {
        synchronized (peers) {
            return peers.values().stream().sorted(java.util.Comparator.comparing(Peer::deviceName)
                    .thenComparing(Peer::peerId)).toList();
        }
    }

    @Override
    public int markStaleOffline(Duration timeout, Instant now) {
        Objects.requireNonNull(timeout, "timeout");
        Objects.requireNonNull(now, "now");
        if (timeout.isNegative()) throw new IllegalArgumentException("timeout must not be negative");
        List<PeerDirectoryEvent> events = new ArrayList<>();
        synchronized (peers) {
            for (Peer p : peers.values()) {
                if (!p.isManual() && p.status() == PeerStatus.ONLINE && p.lastSeen().plus(timeout).isBefore(now)) {
                    Peer offline = p.withStatus(PeerStatus.OFFLINE);
                    peers.put(p.peerId(), offline);
                    events.add(new PeerDirectoryEvent(PEER_OFFLINE, offline));
                }
            }
        }
        events.forEach(this::notifyListeners);
        return events.size();
    }

    @Override public void addListener(PeerDirectoryListener listener) { listeners.addIfAbsent(Objects.requireNonNull(listener)); }
    @Override public void removeListener(PeerDirectoryListener listener) { listeners.remove(listener); }

    private void notifyListeners(PeerDirectoryEvent event) {
        for (PeerDirectoryListener listener : listeners) {
            try { listener.onPeerChanged(event); }
            catch (RuntimeException failure) { LOG.log(System.Logger.Level.WARNING, "Peer listener failed", failure); }
        }
    }
}
