package dev.rowdiet.internal;

import dev.rowdiet.RowdietException;
import dev.rowdiet.spi.RowdietBackend;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

/**
 * Backend discovery. Loads from this class's own classloader (not the thread context one) so
 * lookup works inside Gradle's isolated plugin classloaders.
 */
public final class Backends {
    private Backends() {
    }

    public static RowdietBackend resolve(String parserName) {
        List<String> available = new ArrayList<>();
        for (RowdietBackend backend : ServiceLoader.load(RowdietBackend.class, Backends.class.getClassLoader())) {
            if (backend.parserName().equals(parserName)) {
                return backend;
            }
            available.add(backend.parserName());
        }
        throw new RowdietException("no '" + parserName + "' backend on the classpath (available: " + available
                + "); pg-exact ships separately as dev.rowdiet:rowdiet-jvm-pgexact");
    }
}
