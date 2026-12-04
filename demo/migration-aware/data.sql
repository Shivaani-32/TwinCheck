-- Deterministic old-version data for migration-aware verification.
-- Includes existing accounts, payments and transactions.
INSERT INTO accounts (id, owner, balance, created_at) VALUES
    (1, 'alice', 90.0000, TIMESTAMP '2024-01-15 09:30:00'),
    (2, 'bob',   50.0000, TIMESTAMP '2024-02-20 14:45:00');

INSERT INTO transactions (id, account_id, type, amount, balance_after, reference, created_at) VALUES
    (1, 1, 'DEPOSIT',    100.0000, 100.0000, 'seed-1', TIMESTAMP '2024-01-15 09:30:00'),
    (2, 2, 'DEPOSIT',     50.0000,  50.0000, 'seed-2', TIMESTAMP '2024-02-20 14:45:00'),
    (3, 1, 'WITHDRAWAL',  10.0000,  90.0000, 'seed-3', TIMESTAMP '2024-03-01 11:00:00');

-- Existing payments: one has a null reference (must be handled by migration).
INSERT INTO payments (id, idempotency_key, account_id, amount, reference, created_at) VALUES
    (1, 'seed-pay-1', 1, 5.0000, 'rent', TIMESTAMP '2024-03-05 10:00:00'),
    (2, 'seed-pay-2', 2, 2.5000, NULL,   TIMESTAMP '2024-03-06 11:00:00');

INSERT INTO transaction_tags (transaction_id, tag, note) VALUES
    (1, 'seed', 'initial deposit'),
    (2, 'seed', 'initial deposit');

SELECT setval(pg_get_serial_sequence('accounts', 'id'), 2, true);
SELECT setval(pg_get_serial_sequence('transactions', 'id'), 3, true);
SELECT setval(pg_get_serial_sequence('payments', 'id'), 2, true);
