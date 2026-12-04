package com.example.bank;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Shared money rules. Phase 1: identical in both versions. */
public final class Money {
    public static final int SCALE = 4;

    private Money() {
    }

    public static BigDecimal normalize(BigDecimal value) {
        return value.setScale(SCALE, RoundingMode.HALF_UP);
    }

    // PLANTED REGRESSION #2 (Phase 2): persisted money is rounded to scale 2 with
    // HALF_EVEN, while API responses keep the correct scale-4 value from normalize().
    // The HTTP response therefore looks correct while the database row is wrong.
    public static BigDecimal persist(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_EVEN);
    }

    public static void requirePositive(BigDecimal value) {
        if (value == null || value.signum() <= 0) {
            throw new ApiException(400, "INVALID_AMOUNT", "Amount must be positive");
        }
    }
}
