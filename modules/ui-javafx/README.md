# ui-javafx (M7)

JavaFX desktop interface. Baseline: a window that shows the device name and number of discovered devices.

| Class | Status |
|---|---|
| `FxLauncher`, `FileShareFxApp`, `MainController` | working skeleton |
| `DeviceController`, `TransferController` | STUBS - see the UI issues |

Rules: use only `UiServices`; never block the JavaFX thread; update the UI via `Platform.runLater`/properties.
Run it: `make gui` (or `mvn -q -pl apps/fileshare-app exec:java -Dexec.args="--gui"`).
Depends on: `contracts` + JavaFX only.

## Issue #44 threading and error audit

- Settings persistence runs through `TaskRunner`; completion handling returns to JavaFX with `Platform.runLater`.
- The app builds configuration and starts discovery/transfer services before entering `Application.launch`, so startup
  network work does not run on the JavaFX Application Thread. Shutdown also occurs after the window loop returns.
- Dashboard refresh reads peer and transfer snapshots on the JavaFX thread once per second. Current implementations
  (`InMemoryPeerDirectory` and `InMemoryTransferStore`) are in-memory snapshots with no network or disk access. If a
  future backend makes these calls blocking, move snapshot collection to a worker and publish immutable results via
  `Platform.runLater` or observable properties before switching that backend into the GUI.
- Network-interface enumeration for the local address runs before `Application.launch` as part of `FxLauncher.launch`.
- There is no hashing or transfer work in the current JavaFX controllers; send and incoming-request flows remain
  outside this skeleton and must submit service work asynchronously when implemented.
- Settings save and startup failures use `ErrorFeedback`: short user-readable text with the exception details
  available in an expandable section. Worker callbacks marshal UI changes through `Platform.runLater`.
- `FxThreadAssertions.assertNotFxThread()` is an assertion-enabled guard for settings persistence work. Assertions are
  disabled by default in normal JVM runs; the async `TaskRunner` boundary is the primary protection.

No throttled-network or large-file UI exercise was run in this workspace; those scenarios require a real transfer flow
and are still a manual verification item once issues #40-#42 are integrated.
