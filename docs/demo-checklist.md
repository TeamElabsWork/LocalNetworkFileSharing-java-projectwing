# Demo checklist

Fill in / refine in the "Demo checklist" issue. Rehearse twice before the expo.
## 1. Pre-Demo Preparation

- [ ] Ensure Java 21 is installed.
- [ ] Ensure the application builds successfully.
- [ ] Run make check.
- [ ] Prepare two laptops.
- [ ] Connect both devices to the same Wi-Fi.
- [ ] Check firewall permissions.
- [ ] Start the application on both devices.
- [ ] Verify device discovery.

## 2. Demo Files

- [ ] Prepare a small text file.
- [ ] Prepare a PDF document.
- [ ] Prepare an image.
- [ ] Prepare a large test file.
- [ ] Verify file integrity using SHA-256.

## Before the demo
- [ ] Two devices on the same hotspot/Wi-Fi (client isolation OFF)
- [ ] App built from `main`: `mvn clean verify` passes
- [ ] Firewall allows UDP 37020 and TCP 37021 on the demo network
- [ ] A large demo file (e.g. 500 MB video) on Device A, a small file as a backup
- [ ] Download folders are empty / known

## Steps
1. [ ] Start the app on both devices - each appears in the other's peer list within a few seconds
2. [ ] Select a large file on A, choose B, click Send
3. [ ] B receives the request dialog and accepts
4. [ ] Show progress bar, speed, ETA
5. [ ] Start a second transfer to show concurrency
6. [ ] Show SHA-256 verification success
7. [ ] Cancel a transfer mid-way: both sides show CANCELLED, no `.part` file left
8. [ ] (Stretch) interrupt and resume a transfer


## 3. Live Demonstration

- [ ] Launch the application.
- [ ] Discover the receiving device.
- [ ] Select the receiving device.
- [ ] Select a file.
- [ ] Send the transfer request.
- [ ] Accept the request on the receiver.
- [ ] Monitor transfer progress.
- [ ] Verify the received file.
- [ ] Demonstrate error handling.

## 4. Backup Plan

- [ ] Keep CLI mode ready.
- [ ] Prepare manual peer connection.
- [ ] Keep screenshots of the application.
- [ ] Keep sample files available locally.

## 5. Post-Demo Verification

- [ ] Confirm received files.
- [ ] Check file integrity.
- [ ] Record any errors.
- [ ] Document performance observations.

## Fallbacks
- Discovery blocked -> use "Add peer manually" with the IP address
- UI problem -> run the CLI (`make demo`) which has the same send/receive flow
