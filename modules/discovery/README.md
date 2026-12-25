# discovery (M2)

Finds other devices on the network and keeps the `PeerDirectory` up to date.

| Class | Status |
|---|---|
| `InMemoryPeerDirectory` | working baseline (listeners = issue) |
| `MockDiscoveryService` | working - default backend `mock`, publishes 3 fake peers |
| `UdpDiscoveryService` | UDP listener, periodic broadcasts and stale-peer sweeping |
| `DiscoveryBroadcaster`, `DiscoveryListener`, `NetworkUtils` | UDP announcements, packet handling and interface discovery |
| `DiscoveryRegistry` | working - `mock`, `default`, `udp` |

Switch backend: `backend.discovery=udp` in `config/pipeline.properties`.
See [two-device verification](../../docs/network-notes.md) for the CLI procedure and pending physical results.
Depends on: `contracts` only. Protocol: `docs/protocol.md` section 2.
