package com.example.bank;

/** JSON date pattern used by this version. Kept in one place so upgrades are visible. */
public final class DateFormats {
    // PLANTED REGRESSION #6 (Phase 1): upgraded version emits ISO-8601 style dates
    // instead of v1's "yyyy-MM-dd HH:mm:ss". Same instant, different JSON text.
    public static final String TIMESTAMP_PATTERN = "yyyy-MM-dd'T'HH:mm:ss";

    private DateFormats() {
    }
}
