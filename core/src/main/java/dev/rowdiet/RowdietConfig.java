package dev.rowdiet;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * Analysis options. {@code failOver} is the gate threshold in avoidable bytes per row: the
 * analysis reports {@link Analysis#gateExceeded()} when any non-ignored table exceeds it (strictly
 * greater). Absent {@code failOver} means no gate. {@code assumeTypes} teaches unknown column
 * types, keyed by type name with the CLI's spec syntax as value: {@code varlena:ALIGN} or
 * {@code fixed:LEN:ALIGN} (align {@code c|s|i|d}). {@code parser} selects the backend:
 * {@code sqlparser} (embedded default) or {@code pg-exact} (the real PostgreSQL grammar, shipped
 * separately as {@code dev.rowdiet:rowdiet-jvm-pgexact}).
 */
public final class RowdietConfig {
    public static final String PARSER_SQLPARSER = "sqlparser";
    public static final String PARSER_PG_EXACT = "pg-exact";

    private final Long failOver;
    private final Map<String, String> assumeTypes;
    private final String parser;
    private final Baseline baseline;
    private final boolean failOnDegraded;

    private RowdietConfig(Long failOver, Map<String, String> assumeTypes, String parser, Baseline baseline,
                          boolean failOnDegraded) {
        this.failOver = failOver;
        this.assumeTypes = assumeTypes;
        this.parser = parser;
        this.baseline = baseline;
        this.failOnDegraded = failOnDegraded;
    }

    public static RowdietConfig defaults() {
        return new RowdietConfig(null, Collections.emptyMap(), PARSER_SQLPARSER, null, false);
    }

    public static Builder builder() {
        return new Builder();
    }

    public OptionalLong failOver() {
        return failOver == null ? OptionalLong.empty() : OptionalLong.of(failOver);
    }

    public Map<String, String> assumeTypes() {
        return assumeTypes;
    }

    public String parser() {
        return parser;
    }

    /** Baseline of accepted debt, if any; gate evaluation against it happens inside the module. */
    public Optional<Baseline> baseline() {
        return Optional.ofNullable(baseline);
    }

    /** When set, skipped statements or incomplete tables fail the gate instead of only warning. */
    public boolean failOnDegraded() {
        return failOnDegraded;
    }

    public RowdietConfig withFailOver(long limit) {
        return new RowdietConfig(limit, assumeTypes, parser, baseline, failOnDegraded);
    }

    public static final class Builder {
        private Long failOver;
        private final Map<String, String> assumeTypes = new LinkedHashMap<>();
        private String parser = PARSER_SQLPARSER;
        private Baseline baseline;
        private boolean failOnDegraded;

        private Builder() {
        }

        public Builder failOver(long limit) {
            this.failOver = limit;
            return this;
        }

        public Builder assumeType(String typeName, String spec) {
            assumeTypes.put(Objects.requireNonNull(typeName, "typeName"), Objects.requireNonNull(spec, "spec"));
            return this;
        }

        public Builder assumeTypes(Map<String, String> specs) {
            specs.forEach(this::assumeType);
            return this;
        }

        public Builder parser(String parserName) {
            this.parser = Objects.requireNonNull(parserName, "parserName");
            return this;
        }

        public Builder baseline(Baseline acceptedDebt) {
            this.baseline = Objects.requireNonNull(acceptedDebt, "acceptedDebt");
            return this;
        }

        public Builder failOnDegraded(boolean strict) {
            this.failOnDegraded = strict;
            return this;
        }

        public RowdietConfig build() {
            return new RowdietConfig(
                    failOver,
                    Collections.unmodifiableMap(new LinkedHashMap<>(assumeTypes)),
                    parser,
                    baseline,
                    failOnDegraded);
        }
    }
}
