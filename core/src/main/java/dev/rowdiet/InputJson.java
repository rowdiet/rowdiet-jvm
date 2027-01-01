package dev.rowdiet;

import java.util.List;
import java.util.stream.Collectors;

/** Builds the module's input. What is null counts as not set. */
final class InputJson {
    private InputJson() {
    }

    static String build(List<SqlSource> sources, RowdietConfig config, String fixAfter) {
        String files = sources.stream()
                .map(source -> "{\"name\":" + quote(source.name()) + ",\"sql\":" + quote(source.sql()) + "}")
                .collect(Collectors.joining(","));
        String types = config.assumeTypes.entrySet().stream()
                .map(type -> quote(type.getKey() + "=" + type.getValue()))
                .collect(Collectors.joining(","));
        return "{\"sources\":[" + files + "],\"assume\":[" + types + "]"
                + ",\"after\":" + quote(config.after)
                + ",\"after_setting\":" + quote(config.afterSetting)
                + ",\"fix_command\":" + quote(config.fixCommand)
                + ",\"fix_after\":" + quote(fixAfter) + "}";
    }

    private static String quote(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder quoted = new StringBuilder(value.length() + 2).append('"');
        value.chars().forEach(c -> {
            if (c < ' ' || c == '"' || c == '\\') {
                quoted.append("\\u00").append(Character.forDigit(c >> 4, 16)).append(Character.forDigit(c & 15, 16));
            } else {
                quoted.append((char) c);
            }
        });
        return quoted.append('"').toString();
    }
}
