# UDP discovery verification notes

This runbook is for issue #14. The normal `config/pipeline.properties` stays on the mock discovery backend so the
default demo continues to run without network access. To opt into UDP discovery on a test device, use the separate
`config/udp/pipeline.properties` configuration.

## Status

**Real-device verification is pending.** The UDP discovery implementation in this checkout is not yet runnable:
`UdpDiscoveryService`, `DiscoveryListener`, and `DiscoveryBroadcaster` still contain TODO stubs. Issue #14 depends on
the discovery lifecycle work in issue #13 (and the broadcaster/listener work in issues #11 and #12). Do not record
successful device discovery until those implementations are merged and tested.

## Test setup

Use two laptops connected to the same Wi-Fi network or hotspot. Both must be able to communicate with other devices
on the local network; guest Wi-Fi and some mobile hotspots enable client isolation and block this traffic.

Build/install the project on both laptops, then run this from the repository root on each one. The config path is
relative to the `apps/fileshare-app` module's working directory when Maven launches the CLI.

```powershell
mvn -B -q install -DskipTests
mvn -pl apps/fileshare-app exec:java "-Dexec.args=--config ../../config/udp"
```

At the CLI prompt, run `peers`. Once UDP discovery is implemented, each laptop should list the other laptop's device
name, IP address, and TCP port within a few seconds. To check the offline transition, stop the app on one laptop, wait
longer than `peerTimeoutMs` (8 seconds by default), and run `peers` on the other. Restart the stopped app and check
that the peer returns to `ONLINE`.

The project targets JDK 21. If Maven or the app fails to start, record the complete error and environment details
below instead of marking the discovery check successful.

## Windows firewall

Allow inbound UDP port 37020 on the **Private** profile on both laptops. In PowerShell opened as Administrator:

```powershell
New-NetFirewallRule -DisplayName "FileShare UDP discovery" -Direction Inbound -Action Allow -Protocol UDP -LocalPort 37020 -Profile Private
```

Remove the rule after testing with:

```powershell
Remove-NetFirewallRule -DisplayName "FileShare UDP discovery"
```

This verification checks discovery only. TCP port 37021 is used for file transfers and is not needed for the peer-list
check.

## Results to record

Fill in one row per test run after testing with two physical devices. Record firewall changes and whether either
network had client isolation enabled.

| Date | Laptop A OS | Laptop B OS | Network type | Firewall steps | Both peers visible within a few seconds? | Offline/online transition | Notes |
|---|---|---|---|---|---|---|---|
| Pending real-device run | — | — | — | — | Not tested | Not tested | UDP implementation is blocked on issues #11–#13. |

## Common limitations

- Guest Wi-Fi, client isolation, and some hotspots prevent devices from communicating with each other.
- Host firewalls may block UDP broadcasts or replies. Permit UDP 37020 on the active private network profile.
- VPNs and multiple active network adapters can route discovery traffic over an unexpected interface.
- Discovery working does not prove file transfers work; transfers use TCP 37021 and require their own verification.
