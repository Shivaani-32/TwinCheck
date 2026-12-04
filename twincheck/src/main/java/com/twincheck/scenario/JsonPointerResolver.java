package com.twincheck.scenario;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

/** Tiny '$ .a.b[0]' resolver built on Jackson JSON Pointer. */
@Component
public final class JsonPointerResolver {

    public String resolve(JsonNode root, String expression) {
        if (root == null) {
            throw new IllegalArgumentException("Cannot capture from a non-JSON response using " + expression);
        }
        JsonNode node = root.at(toPointer(expression));
        if (node.isMissingNode() || node.isNull()) {
            throw new IllegalArgumentException("Captured path not found or null: " + expression);
        }
        return node.isValueNode() ? node.asText() : node.toString();
    }

    public String toPointer(String expression) {
        String path = expression;
        if (path.startsWith("$")) {
            path = path.substring(1);
        }
        if (path.startsWith(".")) {
            path = path.substring(1);
        }
        if (path.isEmpty()) {
            return "";
        }
        String[] parts = path.split("\\.");
        StringBuilder pointer = new StringBuilder();
        for (String part : parts) {
            pointer.append('/').append(part.replace("[", "/").replace("]", ""));
        }
        return pointer.toString();
    }
}
