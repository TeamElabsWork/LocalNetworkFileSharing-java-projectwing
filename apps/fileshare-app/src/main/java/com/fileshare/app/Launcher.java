package com.fileshare.app;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Classpath entry point for the runnable JAR. Launches the desktop UI by default. */
public final class Launcher {
    private Launcher() {}

    public static void main(String[] args) throws Exception {
        Main.main(applicationArguments(args));
    }

    static String[] applicationArguments(String[] args) {
        List<String> forwarded = new ArrayList<>(Arrays.asList(args));
        boolean cli = forwarded.remove("--cli");
        if (!cli && !forwarded.contains("--gui")) {
            forwarded.add("--gui");
        }
        return forwarded.toArray(String[]::new);
    }
}
