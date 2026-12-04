package com.example.bank.api;

import com.example.bank.DateFormats;
import com.fasterxml.jackson.annotation.JsonFormat;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Read model for GET /accounts/{id}/transactions (contains persisted timestamps). */
public final class TransactionView {
    private final long id;
    private final long accountId;
    private final String type;
    private final BigDecimal amount;
    private final BigDecimal balanceAfter;
    private final String reference;
    private final LocalDateTime createdAt;

    public TransactionView(long id, long accountId, String type, BigDecimal amount,
                           BigDecimal balanceAfter, String reference, LocalDateTime createdAt) {
        this.id = id;
        this.accountId = accountId;
        this.type = type;
        this.amount = amount;
        this.balanceAfter = balanceAfter;
        this.reference = reference;
        this.createdAt = createdAt;
    }

    public long getId() {
        return id;
    }

    public long getAccountId() {
        return accountId;
    }

    public String getType() {
        return type;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getBalanceAfter() {
        return balanceAfter;
    }

    public String getReference() {
        return reference;
    }

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = DateFormats.TIMESTAMP_PATTERN)
    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
