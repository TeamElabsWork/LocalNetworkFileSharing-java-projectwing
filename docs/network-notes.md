# UDP discovery between two devices

## Verification status

The two-device check has not been run. The UDP discovery path is implemented in the discovery module, but this report does not claim a successful real-device result. Run the steps below on two laptops and replace each pending result with the observed result.

Do not treat the steps below as test results. Record the actual operating systems, network, firewall changes, and observations after the test is run.

## Reproduction

1. Prepare two laptops with the project and connect both to the same Wi-Fi or hotspot. They must be on a network that allows devices to communicate with one another.
2. On both laptops, set `backend.discovery=udp` in `config/pipeline.properties`. Keep the committed default at `mock` so the normal demo remains usable without a network.
3. Allow UDP traffic on the configured discovery port through each laptop's firewall. The default discovery port is `37020`.
4. From the project root on each laptop, run `make demo`.
5. In each CLI, run `peers`. Within a few seconds, each laptop should list the other device's name, IP address, TCP port, and `ONLINE` status.
6. Quit the CLI on one laptop. On the other, run `peers` until the stopped device is shown as `OFFLINE`.
7. Start the CLI again on the stopped laptop. On the other device, run `peers` until it is shown as `ONLINE` again.

## Results to record

| Device | Operating system | Network type | Firewall changes |
|---|---|---|---|
| Laptop A | Pending test | Pending test | Pending test |
| Laptop B | Pending test | Pending test | Pending test |

| Observation | Result |
|---|---|
| A lists B with name, IP, port, and `ONLINE` within a few seconds | Pending test |
| B lists A with name, IP, port, and `ONLINE` within a few seconds | Pending test |
| B shows A as `OFFLINE` after A is stopped | Pending test |
| B shows A as `ONLINE` after A is restarted | Pending test |

## Known network limitations

- Wi-Fi client isolation, access-point isolation, or guest-network isolation can prevent devices on the same Wi-Fi name from exchanging discovery packets.
- A host firewall that blocks UDP on the discovery port can prevent discovery. Allow UDP on the configured discovery port on both devices.
- Some hotspot or router configurations restrict broadcast traffic. If the firewall allows UDP but the devices remain undiscovered, test on a network that permits local-device broadcasts and record the network-specific limitation here.
