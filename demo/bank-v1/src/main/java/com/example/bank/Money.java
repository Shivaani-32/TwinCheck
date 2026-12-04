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

    public static void requirePositive(BigDecimal value) {
        if (value == null || value.signum() <= 0) {
            throw new ApiException(400, "INVALID_AMOUNT", "Amount must be positive");
        }
    }
}
