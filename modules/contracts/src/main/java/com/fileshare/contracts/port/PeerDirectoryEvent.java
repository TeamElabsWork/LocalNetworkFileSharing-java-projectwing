package com.fileshare.contracts.port;

import com.fileshare.contracts.model.Peer;

/** A change to a peer in the directory. */
public record PeerDirectoryEvent(Type type, Peer peer) {
    public enum Type { PEER_ADDED, PEER_UPDATED, PEER_OFFLINE, PEER_REMOVED }
}
