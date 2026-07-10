package dev.rowdiet;

/** Where a statement came from: source name (as passed in) and 1-based line. */
public final class Origin {
    private final String source;
    private final int line;

    public Origin(String source, int line) {
        this.source = source;
        this.line = line;
    }

    public String source() {
        return source;
    }

    public int line() {
        return line;
    }

    @Override
    public String toString() {
        return source + ":" + line;
    }
}
