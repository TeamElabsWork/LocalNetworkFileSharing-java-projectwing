# apps/fileshare-app

Wires everything together and provides the entry point (`com.fileshare.app.Main`).

- `PipelineFactory` - builds the app from `config/pipeline.properties` (backend per slot, falls back to mocks).
- `AppContext` - the wired services; `start()` / `close()`.
- `Main` - CLI demo by default, `--gui` for JavaFX.

This is the only module allowed to depend on all other modules.

## Transfer history

The History tab lists terminal transfers with their time, file name, peer, size, direction, and status.
History is stored in `~/.fileshare/transfer-history.csv` by default. Set `history.enabled=false` in
`pipeline.properties` to disable recording, or set `history.path` to use another file. Disabling recording leaves any
existing file in place. Clear history from the tab to remove the saved entries while history is enabled.

The app retains up to 1,000 entries. A corrupt file is moved aside with a `.corrupt-<id>` suffix and an empty history
is used. If the file cannot be moved, writes are blocked to preserve it. Only transfer metadata is stored.

## Distribution

Build from the repository root with JDK 21 and Maven 3.9 or newer.

```bash
mvn -B package
java -jar apps/fileshare-app/target/fileshare-app-0.1.0-SNAPSHOT-all.jar
```

The `all` JAR includes the application, JavaFX classes and the native libraries selected by Maven for the build
platform. Copy it to a machine with Java 21 for a one-command launch. The plain `Launcher` entry point opens the
desktop UI. Use `--cli` for the terminal interface or `--config <directory>` to load a separate
`pipeline.properties`. If no file is present in the selected directory, the bundled configuration is used.

Build a separate JAR on each target OS and architecture. A JAR built on Linux carries Linux JavaFX natives, for
example. On Windows, `java -jar` works in PowerShell or Command Prompt and double-clicking works when Java is
associated with `.jar` files. On macOS, run the command in Terminal using a Java 21 installation for the machine's
architecture. Linux desktop environments need the system libraries required by JavaFX, including GTK. CI uploads the
Linux JAR as `fileshare-linux-jar` after the build, CLI smoke test, and JavaFX window smoke test under a virtual display.
