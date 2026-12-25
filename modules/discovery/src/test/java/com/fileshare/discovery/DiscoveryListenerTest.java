package com.fileshare.discovery;

import com.fileshare.contracts.config.AppConfig;
import com.fileshare.contracts.model.Peer;
import com.fileshare.contracts.model.PeerStatus;
import org.junit.jupiter.api.Test;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class DiscoveryListenerTest {

    private AppConfig createConfig(int discoveryPort) {
        return new AppConfig(
                "local-device",
                "Local Laptop",
                discoveryPort,
                37021,
                2500,
                8000,
                65536,
                Path.of("downloads"),
                0
        );
    }

    private int availableUdpPort() throws Exception {
        try (DatagramSocket socket = new DatagramSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private DiscoveryListener createListener(
            AppConfig config,
            InMemoryPeerDirectory directory,
            CountDownLatch started) {

        return new DiscoveryListener(config, directory, port -> {
            DatagramSocket socket = new DatagramSocket(null);

            try {
                socket.setReuseAddress(true);
                socket.bind(new InetSocketAddress(port));
                started.countDown();
                return socket;
            } catch (Exception exception) {
                socket.close();
                throw exception;
            }
        });
    }

    private void sendMessage(
            DatagramSocket sender,
            int port,
            DiscoveryMessage message) throws Exception {

        byte[] data = message.encode();

        sender.send(new DatagramPacket(
                data,
                data.length,
                InetAddress.getLoopbackAddress(),
                port
        ));
    }

    private void assertListenerStarted(CountDownLatch started)
            throws InterruptedException {

        assertTrue(started.await(2, TimeUnit.SECONDS),
                "Listener failed to start");
    }

    @Test
    void receivesDiscoverAndSendsResponse() throws Exception {
        int port = availableUdpPort();
        InMemoryPeerDirectory directory = new InMemoryPeerDirectory();
        CountDownLatch started = new CountDownLatch(1);

        DiscoveryListener listener = createListener(
                createConfig(port), directory, started);

        try (ExecutorService executor = Executors.newSingleThreadExecutor();
             DatagramSocket sender = new DatagramSocket()) {

            Future<?> listenerTask = executor.submit(listener);

            try {
                assertListenerStarted(started);
                sender.setSoTimeout(2000);

                sendMessage(sender, port, new DiscoveryMessage(
                        DiscoveryMessage.Type.DISCOVER,
                        "remote-device",
                        "Remote Laptop",
                        45000
                ));

                DatagramPacket response = new DatagramPacket(
                        new byte[DiscoveryMessage.MAX_PACKET_SIZE],
                        DiscoveryMessage.MAX_PACKET_SIZE
                );

                sender.receive(response);

                Optional<DiscoveryMessage> decoded =
                        DiscoveryMessage.decode(
                                response.getData(),
                                response.getLength()
                        );

                assertEquals(
                        Optional.of(new DiscoveryMessage(
                                DiscoveryMessage.Type.DISCOVER_RESPONSE,
                                "local-device",
                                "Local Laptop",
                                37021
                        )),
                        decoded
                );

                Peer peer = directory.find("remote-device").orElseThrow();

                assertEquals("Remote Laptop", peer.deviceName());
                assertEquals(InetAddress.getLoopbackAddress(), peer.address());
                assertEquals(45000, peer.tcpPort());
                assertEquals(PeerStatus.ONLINE, peer.status());

            } finally {
                listener.stop();
                listenerTask.get(2, TimeUnit.SECONDS);
            }
        }
    }

    @Test
    void receivesDiscoverResponseWithoutSendingAnotherResponse()
            throws Exception {

        int port = availableUdpPort();
        InMemoryPeerDirectory directory = new InMemoryPeerDirectory();
        CountDownLatch started = new CountDownLatch(1);

        DiscoveryListener listener = createListener(
                createConfig(port), directory, started);

        try (ExecutorService executor = Executors.newSingleThreadExecutor();
             DatagramSocket sender = new DatagramSocket()) {

            Future<?> listenerTask = executor.submit(listener);

            try {
                assertListenerStarted(started);
                sender.setSoTimeout(500);

                sendMessage(sender, port, new DiscoveryMessage(
                        DiscoveryMessage.Type.DISCOVER_RESPONSE,
                        "remote-device",
                        "Remote Laptop",
                        45000
                ));

                long deadline = System.nanoTime()
                        + TimeUnit.SECONDS.toNanos(2);

                while (directory.find("remote-device").isEmpty()
                        && System.nanoTime() < deadline) {
                    Thread.sleep(10);
                }

                assertTrue(directory.find("remote-device").isPresent());

                assertThrows(SocketTimeoutException.class, () -> {
                    DatagramPacket unexpected = new DatagramPacket(
                            new byte[DiscoveryMessage.MAX_PACKET_SIZE],
                            DiscoveryMessage.MAX_PACKET_SIZE
                    );
                    sender.receive(unexpected);
                });

            } finally {
                listener.stop();
                listenerTask.get(2, TimeUnit.SECONDS);
            }
        }
    }

    @Test
    void ignoresItsOwnDiscoveryAnnouncement() throws Exception {
        int port = availableUdpPort();
        InMemoryPeerDirectory directory = new InMemoryPeerDirectory();
        CountDownLatch started = new CountDownLatch(1);

        DiscoveryListener listener = createListener(
                createConfig(port), directory, started);

        try (ExecutorService executor = Executors.newSingleThreadExecutor();
             DatagramSocket sender = new DatagramSocket()) {

            Future<?> listenerTask = executor.submit(listener);

            try {
                assertListenerStarted(started);
                sender.setSoTimeout(2000);

                sendMessage(sender, port, new DiscoveryMessage(
                        DiscoveryMessage.Type.DISCOVER,
                        "local-device",
                        "Local Laptop",
                        37021
                ));

                sendMessage(sender, port, new DiscoveryMessage(
                        DiscoveryMessage.Type.DISCOVER,
                        "remote-device",
                        "Remote Laptop",
                        45000
                ));

                DatagramPacket response = new DatagramPacket(
                        new byte[DiscoveryMessage.MAX_PACKET_SIZE],
                        DiscoveryMessage.MAX_PACKET_SIZE
                );

                sender.receive(response);

                assertTrue(directory.find("remote-device").isPresent());
                assertTrue(directory.find("local-device").isEmpty());

            } finally {
                listener.stop();
                listenerTask.get(2, TimeUnit.SECONDS);
            }
        }
    }

    @Test
    void ignoresInvalidPacketsAndContinuesReceiving() throws Exception {
        int port = availableUdpPort();
        InMemoryPeerDirectory directory = new InMemoryPeerDirectory();
        CountDownLatch started = new CountDownLatch(1);

        DiscoveryListener listener = createListener(
                createConfig(port), directory, started);

        try (ExecutorService executor = Executors.newSingleThreadExecutor();
             DatagramSocket sender = new DatagramSocket()) {

            Future<?> listenerTask = executor.submit(listener);

            try {
                assertListenerStarted(started);
                sender.setSoTimeout(2000);

                byte[] garbage = {
                        1, 2, 3, 4, 5, 6, 7, 8
                };

                sender.send(new DatagramPacket(
                        garbage,
                        garbage.length,
                        InetAddress.getLoopbackAddress(),
                        port
                ));

                sendMessage(sender, port, new DiscoveryMessage(
                        DiscoveryMessage.Type.DISCOVER,
                        "remote-device",
                        "Remote Laptop",
                        45000
                ));

                DatagramPacket response = new DatagramPacket(
                        new byte[DiscoveryMessage.MAX_PACKET_SIZE],
                        DiscoveryMessage.MAX_PACKET_SIZE
                );

                sender.receive(response);

                Optional<DiscoveryMessage> decoded =
                        DiscoveryMessage.decode(
                                response.getData(),
                                response.getLength()
                        );

                assertTrue(decoded.isPresent());
                assertEquals(
                        DiscoveryMessage.Type.DISCOVER_RESPONSE,
                        decoded.get().type()
                );

                assertTrue(directory.find("remote-device").isPresent());

            } finally {
                listener.stop();
                listenerTask.get(2, TimeUnit.SECONDS);
            }
        }
    }

    @Test
    void stopTerminatesTheReceiveLoop() throws Exception {
        int port = availableUdpPort();
        InMemoryPeerDirectory directory = new InMemoryPeerDirectory();
        CountDownLatch started = new CountDownLatch(1);

        DiscoveryListener listener = createListener(
                createConfig(port), directory, started);

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {

            Future<?> listenerTask = executor.submit(listener);

            assertListenerStarted(started);

            listener.stop();

            assertDoesNotThrow(
                    () -> listenerTask.get(2, TimeUnit.SECONDS)
            );

            assertTrue(listenerTask.isDone());
        }
    }

    @Test
    void failsWithClearMessageWhenDiscoveryPortIsAlreadyInUse()
            throws Exception {

        int port = availableUdpPort();

        InMemoryPeerDirectory directory = new InMemoryPeerDirectory();

        try (DatagramSocket occupiedSocket = new DatagramSocket(port)) {

            DiscoveryListener listener = new DiscoveryListener(
                    createConfig(port),
                    directory
            );

            IllegalStateException exception = assertThrows(
                    IllegalStateException.class,
                    listener::run
            );

            assertTrue(
                    exception.getMessage().contains(String.valueOf(port)),
                    "Error message should contain the occupied UDP port"
            );

            assertNotNull(
                    exception.getCause(),
                    "Error should retain the original socket binding exception"
            );
        }
    }
}
