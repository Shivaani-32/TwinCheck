-- Unsafe migration: contains controlled defects TwinCheck should detect.
BEGIN;

-- Adds channel (expected evolution).
ALTER TABLE payments ADD COLUMN channel VARCHAR(32);
UPDATE payments SET channel = 'legacy' WHERE channel IS NULL;
ALTER TABLE payments ALTER COLUMN channel SET DEFAULT 'legacy';
ALTER TABLE payments ALTER COLUMN channel SET NOT NULL;

-- DEFECT: drops existing null-reference payments instead of backfilling them.
DELETE FROM payments WHERE reference IS NULL;
ALTER TABLE payments ALTER COLUMN reference SET NOT NULL;

-- DEFECT: reduces monetary precision, losing scale.
ALTER TABLE accounts ALTER COLUMN balance TYPE NUMERIC(19,2);

-- Intentional rename still present.
ALTER TABLE transaction_tags RENAME COLUMN note TO annotation;

COMMIT;
