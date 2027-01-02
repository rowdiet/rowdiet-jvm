package dev.rowdiet;

import java.util.LinkedHashMap;
import java.util.Map;

/** Options of a check, such as {@code RowdietConfig.defaults().after("133")}. */
public final class RowdietConfig {
    final String after;
    final Map<String, String> assumeTypes;
    final String afterSetting;
    final String fixCommand;

    private RowdietConfig(String after, Map<String, String> assumeTypes, String afterSetting, String fixCommand) {
        this.after = after;
        this.assumeTypes = assumeTypes;
        this.afterSetting = afterSetting;
        this.fixCommand = fixCommand;
    }

    /** Checks every migration. */
    public static RowdietConfig defaults() {
        return new RowdietConfig(null, Map.of(), "RowdietConfig.defaults().after(\"{}\")", null);
    }

    /**
     * Checks only the migrations after this version, for example {@code "133"}. The others have run already, so
     * their column order is settled. Null checks all of them.
     */
    public RowdietConfig after(String version) {
        return new RowdietConfig(version, assumeTypes, afterSetting, fixCommand);
    }

    /**
     * Describes types that rowdiet does not know, by their names: {@code varlena:ALIGN} or {@code fixed:LEN:ALIGN},
     * align {@code c|s|i|d}.
     */
    public RowdietConfig assumeTypes(Map<String, String> specs) {
        return new RowdietConfig(after, new LinkedHashMap<>(specs), afterSetting, fixCommand);
    }

    /**
     * For a build plugin: how its users write {@link #after} and what they type to run {@link Rowdiet#fixSources}. The
     * report shows both, with the version in the place of {@code {}}.
     */
    public RowdietConfig shownAs(String afterSetting, String fixCommand) {
        return new RowdietConfig(after, assumeTypes, afterSetting, fixCommand);
    }
}
