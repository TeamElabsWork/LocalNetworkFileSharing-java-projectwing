package com.fileshare.contracts.model;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Another device running the app. Immutable: to "update" a peer create a copy with
 * {@link #withLastSeen(Instant)} / {@link #withStatus(PeerStatus)} and store that.
 *
 * @param peerId     unique ID announced by the peer (never trust the IP alone)
 * @param deviceName human-readable name
 * @param address    IP address the peer was seen at
 * @param tcpPort    TCP port of the peer's transfer server
 * @param lastSeen   time of the last discovery packet
 * @param status     ONLINE / OFFLINE
 */
public record Peer(String peerId, String deviceName, InetAddress address, int tcpPort,
                   Instant lastSeen, PeerStatus status) {

    public Peer {
        Objects.requireNonNull(peerId, "peerId");
        Objects.requireNonNull(deviceName, "deviceName");
        Objects.requireNonNull(address, "address");
        Objects.requireNonNull(lastSeen, "lastSeen");
        Objects.requireNonNull(status, "status");
        if (tcpPort < 1 || tcpPort > 65_535) {
            throw new IllegalArgumentException("tcpPort out of range: " + tcpPort);
        }
    }

    /** Creates a manually entered peer; manual IDs are never expired by the stale sweep. */
    public static Peer manual(String host, int port, String displayName) {
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("IP address is required");
        }
        if (port < 1 || port > 65_535) {
            throw new IllegalArgumentException("tcpPort out of range: " + port);
        }
        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException("displayName is required");
        }
        String ip = host.trim();
        if (ip.contains(":") && !ip.matches("[0-9a-fA-F:.]+")) {
            throw new IllegalArgumentException("Invalid IP address: " + host);
        }
        if (!ip.contains(":")) {
            String[] parts = ip.split("\\.", -1);
            if (parts.length != 4) {
                throw new IllegalArgumentException("Invalid IP address: " + host);
            }
            for (String part : parts) {
                if (!part.matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(part) > 255) {
                    throw new IllegalArgumentException("Invalid IP address: " + host);
                }
            }
        }
        try {
            InetAddress address = InetAddress.getByName(ip);
            return new Peer("manual-" + java.util.UUID.randomUUID(), displayName,
                    address, port, Instant.now(), PeerStatus.ONLINE);
        } catch (java.net.UnknownHostException exception) {
            throw new IllegalArgumentException("Invalid IP address: " + host, exception);
        }
    }
    public Peer withLastSeen(Instant when) { return new Peer(peerId, deviceName, address, tcpPort, when, status); }

    public Peer withStatus(PeerStatus newStatus) { return new Peer(peerId, deviceName, address, tcpPort, lastSeen, newStatus); }

    /** Creates a peer from a numeric IP address. Manual peers remain online until removed. */
    public static Peer manual(String host, int port, String displayName) {
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Port must be between 1 and 65535.");
        if (host == null || host.isBlank()) throw new IllegalArgumentException("Enter an IP address.");
        String literal = host.trim();
        InetAddress address;
        try {
            if (literal.contains(":")) {
                if (!literal.matches("[0-9a-fA-F:.]+")) throw new IllegalArgumentException("Enter a valid IP address.");
                address = InetAddress.getByName(literal);
            } else {
                String[] parts = literal.split("\\.", -1);
                if (parts.length != 4) throw new IllegalArgumentException("Enter a valid IP address.");
                byte[] bytes = new byte[4];
                for (int i = 0; i < parts.length; i++) {
                    if (!parts[i].matches("[0-9]{1,3}")) throw new IllegalArgumentException("Enter a valid IP address.");
                    int value = Integer.parseInt(parts[i]);
                    if (value > 255) throw new IllegalArgumentException("Enter a valid IP address.");
                    bytes[i] = (byte) value;
                }
                address = InetAddress.getByAddress(bytes);
            }
        } catch (UnknownHostException exception) {
            throw new IllegalArgumentException("Enter a valid IP address.", exception);
        }
        String id = "manual-" + UUID.nameUUIDFromBytes((address.getHostAddress() + ":" + port).getBytes(StandardCharsets.UTF_8));
        String name = displayName == null || displayName.isBlank() ? address.getHostAddress() : displayName.trim();
        return new Peer(id, name, address, port, Instant.now(), PeerStatus.ONLINE);
    }

    /** Manual peers are identified by the ID prefix assigned by {@link #manual}. */
    public boolean isManual() { return peerId.startsWith("manual-"); }
}
