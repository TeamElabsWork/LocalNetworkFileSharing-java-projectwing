
package com.fileshare.discovery;

import com.fileshare.contracts.config.AppConfig;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

public class DiscoveryBroadcaster implements Runnable {

    private static final Logger LOGGER =
            Logger.getLogger(DiscoveryBroadcaster.class.getName());

    private final AppConfig config;

    public DiscoveryBroadcaster(AppConfig config) {
        this.config = config;
    }

    @Override
    public void run() {
        DiscoveryMessage message = new DiscoveryMessage(
                DiscoveryMessage.Type.DISCOVER,
                config.deviceId(),
                config.deviceName(),
                config.tcpPort()
        );

        byte[] data = message.encode();

        List<InetAddress> broadcastAddresses =
                NetworkUtils.broadcastAddresses();

        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);

            for (InetAddress address : broadcastAddresses) {
                try {
                    DatagramPacket packet = new DatagramPacket(
                            data,
                            data.length,
                            address,
                            config.discoveryPort()
                    );

                    socket.send(packet);

                } catch (IOException exception) {
                    LOGGER.log(
                            Level.WARNING,
                            "Failed to send discovery announcement to " + address,
                            exception
                    );
                }
            }

        } catch (IOException exception) {
            LOGGER.log(
                    Level.WARNING,
                    "Unable to create or use UDP broadcast socket",
                    exception
            );
        }
    }
}
