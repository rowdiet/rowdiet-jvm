package dev.rowdiet;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;

/**
 * Analysis options. {@code failOver} is the gate threshold in avoidable bytes per row: the
 * analysis reports {@link Analysis#gateExceeded()} when any non-ignored table exceeds it (strictly
 * greater). Absent {@code failOver} means no gate. {@code assumeTypes} teaches unknown column
 * types, keyed by type name with the CLI's spec syntax as value: {@code varlena:ALIGN} or
 * {@code fixed:LEN:ALIGN} (align {@code c|s|i|d}).
 */
public final class RowdietConfig {
    private final Long failOver;
    private final Map<String, String> assumeTypes;

    private RowdietConfig(Long failOver, Map<String, String> assumeTypes) {
        this.failOver = failOver;
        this.assumeTypes = assumeTypes;
    }

    public static RowdietConfig defaults() {
        return new RowdietConfig(null, Collections.emptyMap());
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

    public RowdietConfig withFailOver(long limit) {
        return new RowdietConfig(limit, assumeTypes);
    }

    public static final class Builder {
        private Long failOver;
        private final Map<String, String> assumeTypes = new LinkedHashMap<>();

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

        public RowdietConfig build() {
            return new RowdietConfig(failOver, Collections.unmodifiableMap(new LinkedHashMap<>(assumeTypes)));
        }
    }
}
