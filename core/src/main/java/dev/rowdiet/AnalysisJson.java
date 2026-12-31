package dev.rowdiet;

import dev.rowdiet.internal.Json;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Reads the module's output; throws {@link RowdietException} on {@code {"error":...}}. */
final class AnalysisJson {
    private AnalysisJson() {
    }

    static Analysis parse(String rawJson) {
        try {
            Map<?, ?> root = (Map<?, ?>) Json.parse(rawJson);
            Object error = root.get("error");
            if (error != null) {
                throw new RowdietException("rowdiet: " + error);
            }
            Map<?, ?> analysis = (Map<?, ?>) root.get("analysis");
            return new Analysis(
                    ((List<?>) analysis.get("findings")).stream()
                            .map(finding -> finding((Map<?, ?>) finding))
                            .collect(Collectors.toList()),
                    (String) analysis.get("clean_after"),
                    (String) root.get("text"),
                    (String) root.get("github"),
                    rawJson);
        } catch (Json.ParseException | ClassCastException | NullPointerException e) {
            throw new RowdietException("unexpected output of the rowdiet module: " + e.getMessage(), e);
        }
    }

    private static Finding finding(Map<?, ?> finding) {
        Map<?, ?> origin = (Map<?, ?>) finding.get("origin");
        return new Finding(
                new Origin((String) origin.get("source"), ((Long) origin.get("line")).intValue()),
                (String) finding.get("table"),
                (Boolean) finding.get("added"),
                ((Number) finding.get("bytes_per_row")).doubleValue(),
                (String) finding.get("fix"),
                ((List<?>) finding.get("order")).stream().map(String.class::cast).collect(Collectors.toList()));
    }
}
