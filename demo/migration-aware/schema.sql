-- Canonical schema for both demo application versions.
-- TwinCheck applies this file to BOTH PostgreSQL containers before app startup.
-- All tables here are business-relevant and are snapshotted by default.
CREATE TABLE accounts (
    id         BIGSERIAL PRIMARY KEY,
    owner      VARCHAR(64)  NOT NULL,
    balance    NUMERIC(19,4) NOT NULL DEFAULT 0,
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE transactions (
    id           BIGSERIAL PRIMARY KEY,
    account_id   BIGINT       NOT NULL REFERENCES accounts(id),
    type         VARCHAR(16)  NOT NULL,
    amount       NUMERIC(19,4) NOT NULL,
    balance_after NUMERIC(19,4) NOT NULL,
    reference    VARCHAR(128),
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE payments (
    id              BIGSERIAL PRIMARY KEY,
    idempotency_key VARCHAR(128) NOT NULL,
    account_id      BIGINT       NOT NULL REFERENCES accounts(id),
    amount          NUMERIC(19,4) NOT NULL,
    reference       VARCHAR(128),
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT payments_idempotency_key_uq UNIQUE (idempotency_key)
);

-- Composite primary key (transaction_id, tag) plus a foreign key to transactions.
CREATE TABLE transaction_tags (
    transaction_id BIGINT      NOT NULL REFERENCES transactions(id),
    tag            VARCHAR(32) NOT NULL,
    note           VARCHAR(128),
    PRIMARY KEY (transaction_id, tag)
);
