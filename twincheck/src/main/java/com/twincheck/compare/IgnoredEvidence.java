package com.twincheck.compare;

/** A real difference that was deliberately ignored, preserved for transparency. */
public record IgnoredEvidence(String rule, String path, String reason,
                              String oldValue, String newValue) {
}
