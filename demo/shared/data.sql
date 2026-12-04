-- Deterministic seed data. Both versions start from exactly these rows.
INSERT INTO accounts (id, owner, balance, created_at) VALUES
    (1, 'alice', 90.0000, TIMESTAMP '2024-01-15 09:30:00'),
    (2, 'bob',   50.0000, TIMESTAMP '2024-02-20 14:45:00');

INSERT INTO transactions (id, account_id, type, amount, balance_after, reference, created_at) VALUES
    (1, 1, 'DEPOSIT',    100.0000, 100.0000, 'seed-1', TIMESTAMP '2024-01-15 09:30:00'),
    (2, 2, 'DEPOSIT',     50.0000,  50.0000, 'seed-2', TIMESTAMP '2024-02-20 14:45:00'),
    (3, 1, 'WITHDRAWAL',  10.0000,  90.0000, 'seed-3', TIMESTAMP '2024-03-01 11:00:00');

-- In Phase 1 no payments are seeded. The unique constraint lives in schema.sql
-- so both versions start from an identical schema; later phases may change v2
-- application behaviour, never this starting state.
INSERT INTO transaction_tags (transaction_id, tag, note) VALUES
    (1, 'seed', 'initial deposit'),
    (2, 'seed', 'initial deposit');

SELECT setval(pg_get_serial_sequence('accounts', 'id'), 2, true);
SELECT setval(pg_get_serial_sequence('transactions', 'id'), 3, true);
