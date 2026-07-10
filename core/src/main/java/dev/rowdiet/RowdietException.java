package dev.rowdiet;

/** Failure outside the analysis itself: unreadable input, a module trap, or malformed module output. */
public final class RowdietException extends RuntimeException {
    public RowdietException(String message) {
        super(message);
    }

    public RowdietException(String message, Throwable cause) {
        super(message, cause);
    }
}
