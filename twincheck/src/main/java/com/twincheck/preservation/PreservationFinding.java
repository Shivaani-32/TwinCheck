package com.twincheck.preservation;

public record PreservationFinding(String contractTable, String primaryKey, String field,
                                  String category, String classification, String detail,
                                  String expectedValue, String observedValue) {
}
