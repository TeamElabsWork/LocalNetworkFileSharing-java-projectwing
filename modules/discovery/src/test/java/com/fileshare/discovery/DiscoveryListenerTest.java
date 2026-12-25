package com.fileshare.discovery;

import com.fileshare.contracts.config.AppConfig;
import com.fileshare.contracts.model.Peer;
import com.fileshare.contracts.model.PeerStatus;
import org.junit.jupiter.api.Test;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class DiscoveryListenerTest {
    private final AppConfig config = new AppConfig("local", "Local laptop", 37020, 37021,
            2500, 8000, 65536, Path.of("downloads"), 0);
    private final InMemoryPeerDirectory peers = new InMemoryPeerDirectory();
    private final DiscoveryListener listener = new DiscoveryListener(config, peers);

    @Test
    void discoverUpdatesPeerAndRepliesToSender() throws Exception {
        InetAddress loopback = InetAddress.getLoopbackAddress();
        try (DatagramSocket sender = new DatagramSocket(0, loopback);
             DatagramSocket receiver = new DatagramSocket(0, loopback)) {
            sender.setSoTimeout(1000);
            byte[] data = new DiscoveryMessage(DiscoveryMessage.Type.DISCOVER, "remote", "Remote laptop", 12345).encode();
            listener.receive(new DatagramPacket(data, data.length, loopback, sender.getLocalPort()), receiver);
            Peer peer = peers.find("remote").orElseThrow();
            assertEquals("Remote laptop", peer.deviceName());
            assertEquals(loopback, peer.address());
            assertEquals(12345, peer.tcpPort());
            assertEquals(PeerStatus.ONLINE, peer.status());

            DatagramPacket reply = new DatagramPacket(new byte[DiscoveryMessage.MAX_PACKET_SIZE], DiscoveryMessage.MAX_PACKET_SIZE);
            sender.receive(reply);
            DiscoveryMessage message = DiscoveryMessage.decode(reply.getData(), reply.getLength()).orElseThrow();
            assertEquals(DiscoveryMessage.Type.DISCOVER_RESPONSE, message.type());
            assertEquals("local", message.deviceId());
            assertEquals(config.tcpPort(), message.tcpPort());
        }
    }

    @Test
    void ignoresSelfAndMalformedPackets() throws Exception {
        try (DatagramSocket socket = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            byte[] self = new DiscoveryMessage(DiscoveryMessage.Type.DISCOVER, "local", "Local laptop", 37021).encode();
            listener.receive(new DatagramPacket(self, self.length, InetAddress.getLoopbackAddress(), socket.getLocalPort()), socket);
            byte[] garbage = {1, 2, 3};
            listener.receive(new DatagramPacket(garbage, garbage.length, InetAddress.getLoopbackAddress(), socket.getLocalPort()), socket);
            assertTrue(peers.snapshot().isEmpty());
        }
    }
}
