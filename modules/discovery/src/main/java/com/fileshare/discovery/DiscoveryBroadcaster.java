package com.fileshare.discovery;

import java.io.IOException;
import java.util.logging.Level;
import java.util.logging.Logger;

public class DiscoveryBroadcaster implements Runnable {

    private static final Logger LOG = Logger.getLogger(DiscoveryBroadcaster.class.getName());

    private final DiscoveryListener listener;

    public DiscoveryBroadcaster(DiscoveryListener listener) {
        this.listener = listener;
    }

    @Override
    public void run() {
        try {
            listener.broadcast();
        } catch (IOException exception) {
            LOG.log(Level.WARNING, "Unable to send UDP discovery announcement", exception);
        }
    }
}
