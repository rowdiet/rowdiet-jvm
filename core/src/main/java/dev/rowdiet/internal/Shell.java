package dev.rowdiet.internal;

import java.io.File;
import java.nio.file.Path;

/** The place where the user types, for the commands that a report names. */
public final class Shell {
    private Shell() {
    }

    /** The folder in which the user has started the build. */
    public static Path folder() {
        return Path.of(System.getProperty("user.dir"));
    }

    /** An option with the way to a folder, such as {@code "-f app "}. Empty when the user is there already. */
    public static String option(String name, Path folder) {
        Path way = folder.startsWith(folder()) ? folder().relativize(folder) : folder;
        String typed = way.toString().replace(File.separatorChar, '/');
        return typed.isEmpty() ? "" : name + " " + typed + " ";
    }
}
