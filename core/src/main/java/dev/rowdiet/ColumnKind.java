package dev.rowdiet;

/** Storage shape of a column: fixed-width, or varlena (variable-length, 1-byte short header possible). */
public abstract class ColumnKind {
    private ColumnKind() {
    }

    public abstract Align align();

    public static final class Fixed extends ColumnKind {
        private final long len;
        private final Align align;

        public Fixed(long len, Align align) {
            this.len = len;
            this.align = align;
        }

        public long len() {
            return len;
        }

        @Override
        public Align align() {
            return align;
        }
    }

    public static final class Varlena extends ColumnKind {
        private final Align align;
        private final boolean provenShort;

        public Varlena(Align align, boolean provenShort) {
            this.align = align;
            this.provenShort = provenShort;
        }

        @Override
        public Align align() {
            return align;
        }

        public boolean provenShort() {
            return provenShort;
        }
    }
}
