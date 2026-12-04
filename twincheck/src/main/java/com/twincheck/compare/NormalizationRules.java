package com.twincheck.compare;

import java.util.ArrayList;
import java.util.List;

/** Every active normalization rule, recorded verbatim in the report. */
public final class NormalizationRules {
    private final List<String> ignoredHeaders;
    private final List<String> ignoredJsonPaths;
    private final List<String> idMappings;

    public NormalizationRules(List<String> ignoredHeaders, List<String> ignoredJsonPaths,
                              List<String> idMappings) {
        this.ignoredHeaders = List.copyOf(ignoredHeaders);
        this.ignoredJsonPaths = List.copyOf(ignoredJsonPaths);
        this.idMappings = List.copyOf(idMappings);
    }

    public List<String> getIgnoredHeaders() {
        return ignoredHeaders;
    }

    public List<String> getIgnoredJsonPaths() {
        return ignoredJsonPaths;
    }

    public List<String> getIdMappings() {
        return idMappings;
    }

    public boolean ignoresHeader(String name) {
        return ignoredHeaders.stream().anyMatch(rule -> rule.equalsIgnoreCase(name));
    }

    public String matchingPathRule(String path) {
        for (String rule : ignoredJsonPaths) {
            String normalized = rule.replace("$", "");
            if (path.equals(normalized) || path.equals("$" + normalized)
                    || path.startsWith(normalized + ".") || path.startsWith(normalized + "[")) {
                return rule;
            }
        }
        return null;
    }

    public List<String> describe() {
        List<String> description = new ArrayList<>();
        description.add("Ignored HTTP headers: " + ignoredHeaders);
        description.add("Ignored JSON paths: " + ignoredJsonPaths);
        description.add("Generated-ID mappings: " + (idMappings.isEmpty() ? "none" : idMappings));
        description.add("Date normalization: NONE (date text is compared literally)");
        description.add("Numeric comparison: value and decimal scale are both compared");
        return description;
    }
}
