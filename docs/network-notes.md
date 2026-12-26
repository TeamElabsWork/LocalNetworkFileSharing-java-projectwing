# UDP discovery verification

## Status

Two-laptop verification is pending. The automated tests exercise two UDP services over loopback, packet handling,
offline detection and restart locally. They cannot establish
whether broadcast traffic reaches another physical device. Record actual observations below after running the test.

## Reproduce

1. Connect two laptops to the same Wi-Fi or hotspot that permits communication between clients. Install JDK 21
   and Maven 3.9+ and build the project on both laptops with `make setup`.
2. On both laptops, change `backend.discovery=mock` to `backend.discovery=udp` in `config/pipeline.properties`.
   The committed default remains `mock` for offline use.
3. Allow inbound UDP on the discovery port (default `37020`) on the trusted local network on both laptops.
4. Run `make demo` on each laptop. On Windows without Make, run `mvn -q -pl apps/fileshare-app exec:java`.
5. Enter `peers` on each laptop. Within a few seconds, verify the other laptop's name, IP, TCP port and `ONLINE` status.
6. Enter `quit` on laptop A. On B, repeat `peers` after the peer timeout (default 8 seconds) and verify A is `OFFLINE`.
7. Restart the demo on A. On B, repeat `peers` and verify A becomes `ONLINE` again.
8. Restore the original configuration and any temporary firewall rules after testing.

## Results to record

| Device | OS | Network type | Firewall adjustments | Observed remote name, IP and port |
|---|---|---|---|---|
| A | Pending | Pending | Pending | Pending |
| B | Pending | Pending | Pending | Pending |

| Check | Result / elapsed time |
|---|---|
| A sees B online | Pending |
| B sees A online | Pending |
| B sees A offline after stopping A | Pending |
| B sees A online after restarting A | Pending |

## Limitations

Guest Wi-Fi, access-point client isolation and some hotspots block local broadcasts or client traffic.
Host firewalls may also block UDP. If discovery fails, check the network's isolation settings and the firewall
rule for the configured port. Record any network restrictions and firewall changes in the results above.

## Related issue scope

Issue #14 covers the physical CLI verification. The implementation also includes the discovery prerequisites from
#8 (interface addresses), #11 (periodic announcements), #12 (packet reception and replies), and #13 (service lifecycle
and stale-peer sweeping), because the target `main` still contains stubs for those components. Those issues are
already closed on GitHub. This PR supplies the code needed to run #14 against that baseline and does not claim to
close them again. Offline peers remain in the directory for the CLI to display. No goodbye packet is sent.
