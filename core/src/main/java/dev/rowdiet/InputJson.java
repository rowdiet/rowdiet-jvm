package dev.rowdiet;

import java.util.List;
import java.util.stream.Collectors;

/** Builds the module's input: {@code {"sources":[...],"assume":[...],"after":"133","after_setting":"--after {}"}}. */
final class InputJson {
    private InputJson() {
    }

    static String build(List<SqlSource> sources, RowdietConfig config, String afterSetting) {
        String files = sources.stream()
                .map(source -> "{\"name\":" + quote(source.name()) + ",\"sql\":" + quote(source.sql()) + "}")
                .collect(Collectors.joining(","));
        String types = config.assumeTypes.entrySet().stream()
                .map(type -> quote(type.getKey() + "=" + type.getValue()))
                .collect(Collectors.joining(","));
        String after = config.after == null ? "null" : quote(config.after);
        return "{\"sources\":[" + files + "],\"assume\":[" + types + "],\"after\":" + after
                + ",\"after_setting\":" + quote(afterSetting) + "}";
    }

    private static String quote(String value) {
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
