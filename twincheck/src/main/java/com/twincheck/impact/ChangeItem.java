package com.twincheck.impact;

import java.util.Objects;

/** A single detected change between old and new versions. */
public record ChangeItem(String id, String kind, String changeType, String path,
                         String detail, String oldValue, String newValue) {
    public ChangeItem {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(changeType, "changeType");
        Objects.requireNonNull(path, "path");
    }
}
