package dev.rowdiet;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Options of an analysis. The {@link #defaults()} check every migration. */
public final class RowdietConfig {
    private final String after;
    private final Map<String, String> assumeTypes;

    private RowdietConfig(Builder builder) {
        this.after = builder.after;
        this.assumeTypes = Collections.unmodifiableMap(new LinkedHashMap<>(builder.assumeTypes));
    }

    public static RowdietConfig defaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public Optional<String> after() {
        return Optional.ofNullable(after);
    }

    public Map<String, String> assumeTypes() {
        return assumeTypes;
    }

    public static final class Builder {
        private String after;
        private final Map<String, String> assumeTypes = new LinkedHashMap<>();

        private Builder() {
        }

        /**
         * Check only the migrations after this version, for example {@code "133"}. The others have run already, so
         * their column order is settled.
         */
        public Builder after(String version) {
            this.after = Objects.requireNonNull(version, "version");
            return this;
        }

        /** Teaches an unknown type: {@code varlena:ALIGN} or {@code fixed:LEN:ALIGN}, align {@code c|s|i|d}. */
        public Builder assumeType(String typeName, String spec) {
            assumeTypes.put(Objects.requireNonNull(typeName, "typeName"), Objects.requireNonNull(spec, "spec"));
            return this;
        }

        public Builder assumeTypes(Map<String, String> specs) {
            specs.forEach(this::assumeType);
            return this;
        }

        public RowdietConfig build() {
            return new RowdietConfig(this);
        }
    }
}
