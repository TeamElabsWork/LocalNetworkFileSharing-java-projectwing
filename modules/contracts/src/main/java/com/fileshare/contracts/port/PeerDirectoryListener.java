package com.fileshare.contracts.port;

/** Called on the thread that changes the directory. UI listeners must dispatch to the UI thread. */
@FunctionalInterface
public interface PeerDirectoryListener {
    void onPeerChanged(PeerDirectoryEvent event);
}
