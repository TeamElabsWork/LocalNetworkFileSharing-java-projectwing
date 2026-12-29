
# UDP Discovery Verification — Issue #14

## Test Environment

- Test date: 29 December 2026
- Operating system: Windows
- Test setup: Two independent CLI instances on one physical laptop
- Discovery backend: UDP
- UDP discovery port: 37020
- Advertised TCP port: 37021
- Discovery interval: 2500 ms
- Peer timeout: 8000 ms

## Reproduction Steps

1. Set `backend.discovery=udp` in `config/pipeline.properties`.
2. Build the project:

   `mvn -B -q install -DskipTests`

3. Open two independent terminals from the repository root.
4. Start the application in both terminals:

   `mvn -q -pl apps/fileshare-app exec:java`

5. Enter `peers` in both terminals.
6. Verify that both instances discover each other.
7. Stop one instance using `quit`.
8. Wait for the peer timeout and verify OFFLINE status.
9. Restart the stopped instance and verify rediscovery.
10. Restore `backend.discovery=mock` after testing.

## Manual Verification Results

| Test | Result |
|---|---|
| Instance A discovers instance B | PASS |
| Instance B discovers instance A | PASS |
| Peer name, IP address and port displayed | PASS |
| ONLINE status displayed | PASS |
| OFFLINE detection after shutdown | PASS |
| Rediscovery after restart | PASS |

## Automated Verification

Command:

`mvn -B -pl modules/discovery -am clean test`

Results:

- Contracts: 58 tests passed.
- Discovery: 264 tests passed.
- Total: 322 tests passed.
- Failures: 0.
- Errors: 0.
- Skipped: 0.
- Build: SUCCESS.

The updated integration tests cover:

- Mutual UDP discovery, expiration and rediscovery.
- Peer metadata and self-discovery filtering.
- Recovery after malformed packets.
- Concurrent service lifecycle and socket release.
- Cleanup and recovery after partial startup failure.

## Physical LAN Verification

Status: Pending.

The manual verification was performed using two independent
CLI instances on a single physical laptop.

This confirms local UDP communication and peer lifecycle
behavior but does not replace testing between two physical
devices on the same network.

For physical LAN testing:

1. Connect both devices to the same trusted network.
2. Enable the UDP discovery backend on both devices.
3. Allow inbound UDP traffic on port 37020 if required.
4. Repeat the manual verification steps.
5. Record the operating systems, network type, firewall
   configuration and observed results.

Potential network limitations include Wi-Fi client isolation,
firewall restrictions, VPN interference and virtual adapters.

## Default Configuration

The repository must retain `backend.discovery=mock`
as its default configuration.
