package com.twincheck.compare;

/** One observed, evidence-backed difference between the two versions. */
public record Difference(String id, String scenario, String step, String category,
                         String path, String detail, String oldValue, String newValue,
                         String severity) {
}
