package dev.rowdiet.internal;

import dev.rowdiet.RowdietConfig;
import dev.rowdiet.SqlSource;
import java.util.List;
import java.util.Map;

/** Builds the module's input JSON: {@code {"sources":[...],"assume":[...],"fail_over":N}}. */
public final class InputJson {
    private InputJson() {
    }

    public static String build(List<SqlSource> sources, RowdietConfig config) {
        StringBuilder sb = new StringBuilder(256);
        sb.append("{\"sources\":[");
        for (int i = 0; i < sources.size(); i++) {
            SqlSource source = sources.get(i);
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"name\":");
            appendString(sb, source.name());
            sb.append(",\"sql\":");
            appendString(sb, source.sql());
            sb.append('}');
        }
        sb.append(']');
        if (!config.assumeTypes().isEmpty()) {
            sb.append(",\"assume\":[");
            boolean first = true;
            for (Map.Entry<String, String> assume : config.assumeTypes().entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                appendString(sb, assume.getKey() + "=" + assume.getValue());
            }
            sb.append(']');
        }
        config.failOver().ifPresent(limit -> sb.append(",\"fail_over\":").append(limit));
        if (config.failOnDegraded()) {
            sb.append(",\"fail_on_degraded\":true");
        }
        config.baseline().ifPresent(baseline -> {
            sb.append(",\"baseline\":");
            baseline.appendCompactTo(sb);
        });
        sb.append('}');
        return sb.toString();
    }

    public static void appendString(StringBuilder sb, String value) {
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
    }
}
