# Phase 4 — Migration-Aware Stateful Upgrade Verification

## Scope

Phase 4 adds migration-aware, stateful upgrade verification. TwinCheck initializes the old-version DB, restores that populated baseline into an isolated upgrade DB, executes the configured migration path, compares schema evolution and preservation contracts, starts the new app against the migrated DB, executes equivalent scenarios, and reports HTTP/DB/invariant evidence.

## Key components

- `RunService` migration-aware orchestration (`runMigrationAware`) with no silent fallback on migration failure.
- `SqlMigrationExecutor` — ordered SQL script/directory execution, deterministic ordering, per-script timing/result, migration history table in target DB, refusal to execute against protected old reference DB.
- `SchemaInspector` / `SchemaComparator` — PostgreSQL public-schema metadata inspection and classification (POTENTIALLY_DESTRUCTIVE, COMPATIBILITY_IMPACTING, INFORMATIONAL, INCONCLUSIVE).
- `PreservationEvaluator` — configurable preservation contracts with PK-based row matching, missing row/value/null/lossy-conversion detection, column mappings, exclusions, relationship checks.
- `InvariantEvaluator` — SQL-backed invariants evaluated independently on old and new DBs, classified as EQUIVALENT_BEHAVIOUR, BEHAVIOURAL_DIFFERENCE, INVARIANT_VIOLATION, or INCONCLUSIVE.
- `SqlEvidenceCollector` — passive Postgres-side evidence (pg_stat_statements/pg_stat_database when available), with explicit limitations.
- Report/CLI/config extended with migration execution, schema evolution, preservation, invariants, SQL evidence, and final assessment.

## Demo

- Migration-aware baseline: `demo/migration-aware/schema.sql`, `demo/migration-aware/data.sql`
- Safe migration: `demo/migration-aware/safe/001_migrate.sql`
- Unsafe migration: `demo/migration-aware/unsafe/001_migrate.sql`
- Configs: `examples/migration-aware/safe.yaml`, `examples/migration-aware/unsafe.yaml`
- Invariants: `examples/migration-aware/invariants.yaml`

## Validation (actual)

### Full test suite

Command:

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home mvn -B -pl twincheck -am test
```

Result:

```text
Tests run: 49, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

### Safe migration CLI demo

Command:

```bash
java -jar twincheck/target/twincheck.jar run \
  --old demo/bank-v1 --new demo/bank-v2 \
  --scenarios examples/scenarios/phase1-baseline.yaml \
  --config examples/migration-aware/safe.yaml \
  --skip-build \
  --old-java "$PWD/.tools/jdk-17.0.21.1+2/Contents/Home/bin/java" \
  --new-java /Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home/bin/java
```

Observed output:

```text
TwinCheck run: run-20261203-232953-96b240
Scenarios: 1, steps: 8
Differences: 0 (HTTP: 0, database: 0)
  No differences: versions behaved identically for these scenarios.
Report: /Users/shivaani/TwinCheck/reports/run-20261203-232953-96b240/report.html
Evidence: /Users/shivaani/TwinCheck/reports/run-20261203-232953-96b240/report.json
```

Report assessment: `migration=PASS schema=WARN data=PASS behaviour=PASS correctness=PASS`.

### Unsafe migration CLI demo

Command:

```bash
java -jar twincheck/target/twincheck.jar run \
  --old demo/bank-v1 --new demo/bank-v2 \
  --scenarios examples/scenarios/phase1-baseline.yaml \
  --config examples/migration-aware/unsafe.yaml \
  --skip-build \
  --old-java "$PWD/.tools/jdk-17.0.21.1+2/Contents/Home/bin/java" \
  --new-java /Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home/bin/java
```

Observed output:

```text
TwinCheck run: run-20261203-233013-51504a
Scenarios: 1, steps: 8
Differences: 1 (HTTP: 0, database: 1)
  [DB ROW_DELETED] phase1-baseline/payments/2/-/ROW_DELETED — Row present only in old version
      old={account_id=2, id=2, amount=2.5000, reference=<null>, created_at=2024-03-06T11:00, idempotency_key=seed-pay-2, }
      new=<absent>
Report: /Users/shivaani/TwinCheck/reports/run-20261203-233013-51504a/report.html
Evidence: /Users/shivaani/TwinCheck/reports/run-20261203-233013-51504a/report.json
```

Report assessment: `migration=PASS schema=FAIL data=FAIL behaviour=FAIL correctness=PASS`. Preservation findings included missing payment record (id=2) and lossy account balance precision conversion (90.0000->90.00, 50.0000->50.00).

## Honest limitations

- Built-in migration execution is SQL-script/directory based; Flyway/Liquibase/Atlas adapters are extension points, not bundled.
- Schema comparison is PostgreSQL public-schema metadata; it does not fully model views/functions/triggers/RLS/custom types.
- Preservation covers configured contracts only; unconfigured data is not asserted.
- SQL evidence is passive/best-effort Postgres-side evidence; statement ordering and per-statement commit/rollback attribution may be unavailable.
- Invariant and concurrency results are finite-run evidence, not proof of absence of defects.
- Runtime DB comparison in migration-aware mode filters expected schema-shape evolution diffs; reports should be reviewed as evidence.
