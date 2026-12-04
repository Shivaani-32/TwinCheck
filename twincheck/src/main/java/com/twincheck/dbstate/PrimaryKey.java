package com.twincheck.dbstate;

import java.util.ArrayList;
import java.util.List;

/** Escape-safe serialization for single and composite primary keys. */
public final class PrimaryKey {
    private PrimaryKey() {
    }

    public static String of(List<String> components) {
        StringBuilder key = new StringBuilder();
        for (String component : components) {
            if (key.length() > 0) {
                key.append('|');
            }
            key.append(component == null ? "<null>" : component.replace("\\", "\\\\").replace("|", "\\|"));
        }
        return key.toString();
    }

    public static List<String> split(String key) {
        List<String> components = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean escaped = false;
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (escaped) {
                current.append(c);
                escaped = false;
            } else if (c == '\\') {
                escaped = true;
            } else if (c == '|') {
                components.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        if (escaped) {
            current.append('\\');
        }
        components.add(current.toString());
        return components;
    }
}
