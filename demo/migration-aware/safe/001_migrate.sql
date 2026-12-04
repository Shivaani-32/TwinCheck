-- Safe migration: preserves business data while evolving schema.
BEGIN;

-- Add payments.channel and backfill existing records.
ALTER TABLE payments ADD COLUMN channel VARCHAR(32);
UPDATE payments SET channel = 'legacy' WHERE channel IS NULL;
ALTER TABLE payments ALTER COLUMN channel SET DEFAULT 'legacy';
ALTER TABLE payments ALTER COLUMN channel SET NOT NULL;

-- Handle existing null references, then tighten constraint.
UPDATE payments SET reference = 'migrated-unknown-' || id::text WHERE reference IS NULL;
ALTER TABLE payments ALTER COLUMN reference SET NOT NULL;

-- Intentional column rename (explicitly mapped in preservation contracts).
ALTER TABLE transaction_tags RENAME COLUMN note TO annotation;

COMMIT;
