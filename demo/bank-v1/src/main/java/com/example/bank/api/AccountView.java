package com.example.bank.api;

import com.example.bank.DateFormats;
import com.fasterxml.jackson.annotation.JsonFormat;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Read model for GET /accounts/{id}. */
public final class AccountView {
    private final long id;
    private final String owner;
    private final BigDecimal balance;
    private final LocalDateTime createdAt;

    public AccountView(long id, String owner, BigDecimal balance, LocalDateTime createdAt) {
        this.id = id;
        this.owner = owner;
        this.balance = balance;
        this.createdAt = createdAt;
    }

    public long getId() {
        return id;
    }

    public String getOwner() {
        return owner;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = DateFormats.TIMESTAMP_PATTERN)
    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
