package dev.rowdiet;

/** A diagnostic emitted during analysis (skipped statement, assumed type, ...). */
public final class Note {
    private final Origin origin;
    private final NoteKind kind;
    private final String detail;

    public Note(Origin origin, NoteKind kind, String detail) {
        this.origin = origin;
        this.kind = kind;
        this.detail = detail;
    }

    public Origin origin() {
        return origin;
    }

    public NoteKind kind() {
        return kind;
    }

    public String detail() {
        return detail;
    }
}
