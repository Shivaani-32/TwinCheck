package com.twincheck.scenario;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Replaces {{variable}} in paths, headers and JSON bodies using captured values. */
@Component
public final class TemplateRenderer {
    private static final Pattern VARIABLE = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_.-]+)\\s*}}");

    public String render(String template, Map<String, String> variables) {
        if (template == null) {
            return null;
        }
        Matcher matcher = VARIABLE.matcher(template);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String key = matcher.group(1);
            String value = variables.get(key);
            if (value == null) {
                throw new IllegalArgumentException("Undefined scenario variable: " + key
                        + " (available: " + variables.keySet() + ")");
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    public JsonNode render(JsonNode node, Map<String, String> variables) {
        if (node == null) {
            return null;
        }
        if (node instanceof TextNode textNode) {
            return TextNode.valueOf(render(textNode.asText(), variables));
        }
        if (node instanceof ObjectNode objectNode) {
            ObjectNode copy = objectNode.deepCopy();
            objectNode.fields().forEachRemaining(entry ->
                    copy.set(entry.getKey(), render(entry.getValue(), variables)));
            return copy;
        }
        if (node instanceof ArrayNode arrayNode) {
            ArrayNode copy = arrayNode.deepCopy();
            for (int i = 0; i < arrayNode.size(); i++) {
                copy.set(i, render(arrayNode.get(i), variables));
            }
            return copy;
        }
        return node.deepCopy();
    }
}
