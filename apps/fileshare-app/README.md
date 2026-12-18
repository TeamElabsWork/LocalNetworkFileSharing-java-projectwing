# apps/fileshare-app

Wires everything together and provides the entry point (`com.fileshare.app.Main`).

- `PipelineFactory` - builds the app from `config/pipeline.properties` (backend per slot, falls back to mocks).
- `AppContext` - the wired services; `start()` / `close()`.
- `Main` - CLI demo by default, `--gui` for JavaFX.

This is the only module allowed to depend on all other modules.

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
