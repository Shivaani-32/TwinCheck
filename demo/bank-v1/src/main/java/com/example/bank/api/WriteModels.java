package com.example.bank.api;

import java.math.BigDecimal;

/** Write responses deliberately omit DB-generated timestamps: they are not deterministic. */
public final class WriteModels {
    private WriteModels() {
    }

    public record CreateAccountRequest(String owner, BigDecimal initialBalance) {
    }

    public record AmountRequest(BigDecimal amount, String reference) {
    }

    public record TransferRequest(long fromAccountId, long toAccountId, BigDecimal amount, String reference) {
    }

    public record PaymentRequest(long accountId, BigDecimal amount, String reference) {
    }

    public record AccountCreated(long id, String owner, BigDecimal balance) {
    }

    public record TransactionResult(long id, long accountId, String type,
                                    BigDecimal amount, BigDecimal balanceAfter) {
    }

    public record TransferResult(long fromTransactionId, long toTransactionId,
                                 BigDecimal fromBalance, BigDecimal toBalance) {
    }

    public record PaymentResult(long id, long accountId, BigDecimal amount, boolean duplicate) {
    }

    public record ApiError(String code, String message) {
    }
}
