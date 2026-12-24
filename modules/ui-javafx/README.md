# ui-javafx (M7)

JavaFX desktop interface. Baseline: a window that shows the device name and number of discovered devices.

| Class | Status |
|---|---|
| `FxLauncher`, `FileShareFxApp`, `MainController` | working skeleton |
| `DeviceController` | Peer list, status styling and manual entry |
| `TransferController`, `TransferRow` | Transfer cards, progress and cancellation |

Rules: use only `UiServices`; never block the JavaFX thread; update the UI via `Platform.runLater`/properties.
Run it: `make gui` (or `mvn -q -pl apps/fileshare-app exec:java -Dexec.args="--gui"`).
Depends on: `contracts` + JavaFX only.

## Device list

The device list subscribes to `PeerDirectory` changes and refreshes on the JavaFX thread. Selection is retained by
peer ID when the list changes. Offline peers are shown in muted text. The manual entry dialog accepts a numeric IP
address and TCP port, with an optional display name. Manual peers remain online until removed from the directory.

The directory listener and manual peer additions supply the prerequisites described in issues #10 and #15.
The contracts changes require review by the affected module owners. Two-device verification remains a manual step.

## Sending a file

Select an online device and choose **Send file...**. The file chooser runs on the JavaFX thread, while starting the
transfer uses the shared `TaskRunner`. The Transfers panel shows preparation and registered sessions. Start errors and
failed uploads are reported in a dialog. The real network backend still depends on issue #28.

## Incoming requests

Incoming requests are shown one at a time with the sender, file name, size and destination folder. The default folder
comes from `AppConfig.downloadDir()`. Users can choose another folder, accept or reject the request. The worker waits
up to 120 seconds, including time spent in the queue. Closing the window or reaching the timeout rejects the request.
Destination validation runs on the calling worker. Real downloads and replies require the network engine from issue #28.

## Transfer view

Each transfer has a card with its direction, peer, progress, byte count, speed, ETA and status. Store events mark
the view for refresh, and the JavaFX timeline updates at most five times per second. Active cards also refresh while
stalled so the speed and ETA can become unknown. Cancel requests run on the shared worker runner. Terminal cards
remain visible while the store retains them.

## Error feedback and threading audit

`ErrorFeedback` presents startup, send and cancellation failures consistently. Errors with an exception offer
expandable technical details. Normal error dialogs are nonblocking. The startup dialog waits for dismissal before
the application exits. Incoming destination failures remain visible in the status bar.

The audit found the following boundaries in the current UI.

| Path | Thread and handling |
|---|---|
| Application start and shutdown | `Main` starts and closes `AppContext` outside the JavaFX application thread. |
| Discovery and peer updates | Directory events are coalesced by `DeviceController` and applied through `Platform.runLater`. |
| File selection and sending | The chooser runs on JavaFX. `SendFileController` submits `engine.send` to the shared worker runner and posts results to JavaFX. |
| Incoming requests | The calling worker waits for the decision and validates the destination. Dialogs and notices are posted to JavaFX. Calls from JavaFX are rejected. |
| Transfer progress and cancellation | Store events mark the view dirty. JavaFX refreshes the cards at most five times per second. Cancellation runs on a worker. |
| Address lookup | `FxLauncher` enumerates interfaces before launching JavaFX. |

`FxThreadAssertions.assertNotFxThread()` guards application lifecycle and blocking UI service calls when JVM
assertions are enabled with `-ea`. The guards do not require JavaFX dependencies in backend modules.

### Manual verification still required

With assertions enabled and the network backend available, throttle the connection and send a multi-gigabyte file.
During discovery, connection, hashing, transfer and cancellation, move and resize the window and check that controls
remain responsive. Disconnect the peer and confirm the error dialog and expandable details. Record the environment,
file size, observed responsiveness and errors in the PR. The current network engine is a stub, so real network and
large-file behavior cannot yet be verified on this branch.
