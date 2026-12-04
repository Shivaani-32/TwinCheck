package com.twincheck.compare;

import com.fasterxml.jackson.databind.JsonNode;
import com.twincheck.scenario.JsonPointerResolver;
import com.twincheck.scenario.RecordedExchange;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Pure HTTP response comparison. No normalization happens unless explicitly configured. */
@Component
public final class ResponseComparator {
    private static final Pattern DATE_TEXT = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}([ T]|$)");

    private final JsonPointerResolver pointer;

    public ResponseComparator(JsonPointerResolver pointer) {
        this.pointer = pointer;
    }

    public Comparison compare(String scenario, RecordedExchange oldExchange,
                              RecordedExchange newExchange, NormalizationRules rules) {
        String step = oldExchange.stepName();
        List<Difference> differences = new ArrayList<>();
        List<IgnoredEvidence> ignored = new ArrayList<>();

        if (oldExchange.status() != newExchange.status()) {
            add(differences, scenario, step, "STATUS", "$.status",
                    "HTTP status differs", String.valueOf(oldExchange.status()),
                    String.valueOf(newExchange.status()));
        }
        compareHeaders(scenario, step, oldExchange, newExchange, rules, differences);

        JsonNode oldJson = oldExchange.responseJson();
        JsonNode newJson = newExchange.responseJson();
        if (oldJson == null || newJson == null) {
            if (!Objects.equals(oldExchange.responseBody(), newExchange.responseBody())) {
                add(differences, scenario, step, "BODY_TEXT", "$", "Response bodies differ",
                        oldExchange.responseBody(), newExchange.responseBody());
            }
        } else {
            recordIgnoredDifferences(oldJson, newJson, rules, ignored);
            compareNodes(oldJson, newJson, "$", scenario, step, rules, differences);
        }
        return new Comparison(List.copyOf(differences), List.copyOf(ignored));
    }

    private void compareHeaders(String scenario, String step, RecordedExchange oldExchange,
                                RecordedExchange newExchange, NormalizationRules rules,
                                List<Difference> differences) {
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        names.addAll(oldExchange.responseHeaders().keySet());
        names.addAll(newExchange.responseHeaders().keySet());
        for (String name : names) {
            if (rules.ignoresHeader(name)) {
                continue;
            }
            boolean oldHas = oldExchange.responseHeaders().containsKey(name);
            boolean newHas = newExchange.responseHeaders().containsKey(name);
            String oldValue = join(oldExchange.responseHeaders().get(name));
            String newValue = join(newExchange.responseHeaders().get(name));
            if (!oldHas || !newHas) {
                add(differences, scenario, step, "HEADER_MISSING", "headers." + name,
                        "Header present in only one version", oldValue, newValue);
            } else if (!Objects.equals(oldValue, newValue)) {
                add(differences, scenario, step, "HEADER_VALUE", "headers." + name,
                        "Header value differs", oldValue, newValue);
            }
        }
    }

    private void recordIgnoredDifferences(JsonNode oldJson, JsonNode newJson, NormalizationRules rules,
                                          List<IgnoredEvidence> ignored) {
        for (String rule : rules.getIgnoredJsonPaths()) {
            JsonNode oldValue = oldJson.at(pointer.toPointer(rule));
            JsonNode newValue = newJson.at(pointer.toPointer(rule));
            if (!oldValue.equals(newValue)) {
                ignored.add(new IgnoredEvidence(rule, rule, "Explicitly configured ignore rule",
                        text(oldValue), text(newValue)));
            }
        }
    }

    private void compareNodes(JsonNode oldNode, JsonNode newNode, String path, String scenario,
                              String step, NormalizationRules rules, List<Difference> differences) {
        if (rules.matchingPathRule(path) != null) {
            return;
        }
        String oldKind = kind(oldNode);
        String newKind = kind(newNode);
        if (!oldKind.equals(newKind)) {
            add(differences, scenario, step, "JSON_TYPE", path,
                    "JSON types differ (" + oldKind + " vs " + newKind + ")", text(oldNode), text(newNode));
            return;
        }
        switch (oldKind) {
            case "object" -> {
                Set<String> keys = new TreeSet<>();
                Iterator<String> oldFields = oldNode.fieldNames();
                oldFields.forEachRemaining(keys::add);
                Iterator<String> newFields = newNode.fieldNames();
                newFields.forEachRemaining(keys::add);
                for (String key : keys) {
                    String childPath = path + "." + key;
                    if (!oldNode.has(key) || !newNode.has(key)) {
                        add(differences, scenario, step, "JSON_MISSING_FIELD", childPath,
                                "Field present in only one version", text(oldNode.get(key)), text(newNode.get(key)));
                    } else {
                        compareNodes(oldNode.get(key), newNode.get(key), childPath, scenario, step, rules, differences);
                    }
                }
            }
            case "array" -> {
                if (oldNode.size() != newNode.size()) {
                    add(differences, scenario, step, "JSON_ARRAY_LENGTH", path,
                            "Array length differs", String.valueOf(oldNode.size()), String.valueOf(newNode.size()));
                }
                for (int i = 0; i < Math.min(oldNode.size(), newNode.size()); i++) {
                    compareNodes(oldNode.get(i), newNode.get(i), path + "[" + i + "]", scenario, step, rules, differences);
                }
            }
            case "number" -> {
                BigDecimal left = oldNode.decimalValue();
                BigDecimal right = newNode.decimalValue();
                if (left.compareTo(right) != 0) {
                    add(differences, scenario, step, "JSON_VALUE", path,
                            "Numeric value differs", text(oldNode), text(newNode));
                } else if (left.scale() != right.scale()) {
                    add(differences, scenario, step, "JSON_SCALE", path,
                            "Numeric scale differs (" + left.scale() + " vs " + right.scale() + ")",
                            text(oldNode), text(newNode));
                }
            }
            case "string" -> {
                if (Objects.equals(oldNode.asText(), newNode.asText())) {
                    return;
                }
                String category = DATE_TEXT.matcher(oldNode.asText()).find()
                        || DATE_TEXT.matcher(newNode.asText()).find()
                        ? "DATE_SERIALIZATION" : "JSON_VALUE";
                add(differences, scenario, step, category, path,
                        category.equals("DATE_SERIALIZATION") ? "Date text/format differs" : "String value differs",
                        text(oldNode), text(newNode));
            }
            case "boolean", "null" -> {
                if (!Objects.equals(text(oldNode), text(newNode))) {
                    add(differences, scenario, step, "JSON_VALUE", path,
                            "Value differs", text(oldNode), text(newNode));
                }
            }
            default -> {
                if (!Objects.equals(text(oldNode), text(newNode))) {
                    add(differences, scenario, step, "JSON_VALUE", path,
                            "Value differs", text(oldNode), text(newNode));
                }
            }
        }
    }

    private void add(List<Difference> differences, String scenario, String step, String category,
                     String path, String detail, String oldValue, String newValue) {
        String id = scenario + "/" + step + "/" + category + path.replace('[', '_').replace(']', '_');
        differences.add(new Difference(id, scenario, step, category, path, detail,
                oldValue, newValue, "MAJOR"));
    }

    private String kind(JsonNode node) {
        if (node == null || node.isNull()) {
            return "null";
        }
        if (node.isObject()) {
            return "object";
        }
        if (node.isArray()) {
            return "array";
        }
        if (node.isNumber()) {
            return "number";
        }
        if (node.isBoolean()) {
            return "boolean";
        }
        return "string";
    }

    private String text(JsonNode node) {
        return node == null ? "<absent>" : (node.isValueNode() ? node.asText() : node.toString());
    }

    private String join(List<String> values) {
        return values == null || values.isEmpty() ? null : String.join(", ", values);
    }

    public record Comparison(List<Difference> differences, List<IgnoredEvidence> ignored) {
    }
}
