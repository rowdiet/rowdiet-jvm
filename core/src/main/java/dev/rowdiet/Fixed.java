package dev.rowdiet;

import java.util.ArrayList;
import java.util.List;

/** The edits of {@link Rowdiet#fixSources}, and the check after them. */
public final class Fixed {
    private final String edits;
    private final List<SqlSource> changed;
    private final Analysis analysis;

    private Fixed(String edits, List<SqlSource> changed, Analysis analysis) {
        this.edits = edits;
        this.changed = changed;
        this.analysis = analysis;
    }

    /** Reads the module's output; throws {@link RowdietException} when it holds an error. */
    static Fixed of(String output) {
        Analysis analysis = Analysis.of(output);
        // The edits stand behind the four parts of an analysis. Then come the sources, each with its name and its text.
        String[] parts = output.split("\0", -1);
        List<SqlSource> changed = new ArrayList<>();
        for (int name = 5; name < parts.length; name += 2) {
            changed.add(new SqlSource(parts[name], parts[name + 1]));
        }
        return new Fixed(parts[4], List.copyOf(changed), analysis);
    }

    /** For a log: a line for each edit, and what else to look at. Empty when there are none. */
    public String edits() {
        return edits;
    }

    /** The migrations with an edit, each with its new text. */
    public List<SqlSource> changed() {
        return changed;
    }

    /** The check after the edits. It begins after {@link RowdietConfig#after}, like one without edits. */
    public Analysis analysis() {
        return analysis;
    }
}
