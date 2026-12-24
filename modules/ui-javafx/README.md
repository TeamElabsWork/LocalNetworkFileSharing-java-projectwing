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
