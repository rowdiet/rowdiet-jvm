package dev.rowdiet;

import java.util.Objects;

/** One SQL input, typically a migration file; {@code name} appears in report origins. */
public final class SqlSource {
    private final String name;
    private final String sql;

    public SqlSource(String name, String sql) {
        this.name = Objects.requireNonNull(name, "name");
        this.sql = Objects.requireNonNull(sql, "sql");
    }

    public String name() {
        return name;
    }

    public String sql() {
        return sql;
    }
}
