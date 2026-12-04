# Phase 2 — database end-state differential engine

**Scope:** snapshot and compare actual persisted rows after each scenario. HTTP comparison from
Phase 1 stays active. Phase 2 plants regressions #2 (precision) and #4 (partial transfer) in
`bank-v2`, as instructed.

## What was built

- `DatabaseSnapshotter`: reads every configured table from each isolated PostgreSQL container,
  capturing JDBC type names, nullability and exact decimal text (scale preserved), keyed by primary key.
- `DbComparator`: matches rows by primary key, reports `ROW_INSERTED`, `ROW_DELETED`, `COLUMN_MISSING`,
  `COLUMN_TYPE`, `NULLABILITY`, `DB_NUMERIC_VALUE`, `DB_NUMERIC_SCALE` and `DB_VALUE`, each with the
  exact table, primary key, column and both raw values.
- `DatabaseRules`: explicit, report-visible normalization — timestamp columns and strategy
  (`IGNORE`, `TRUNCATE_TO_SECONDS`, `NONE`), ignored columns, and generated-ID mappings in
  `old=new` or `table.column:old=new` form. Mappings are applied **before row matching**, so a
  purely generated-ID difference is not reported; the ignored difference is preserved as evidence.
- Snapshot/compare runs after every scenario (before the next reset), and both full snapshots are
  included in the JSON/HTML report.
- Report gains a database normalization section, database findings table, preserved ignored-difference
  table and per-scenario OLD/NEW row snapshots; console output separates HTTP and DB counts.

## Tests (actual output)

```
[INFO] Running com.twincheck.Phase1EndToEndTest                Tests run: 1, Failures: 0, Errors: 0
[INFO] Running com.twincheck.Phase2EndToEndTest                Tests run: 1, Failures: 0, Errors: 0
[INFO] Running com.twincheck.dbstate.DbComparatorTest          Tests run: 6, Failures: 0, Errors: 0
[INFO] Running com.twincheck.dbstate.DatabaseSnapshotterIntegrationTest
                                                               Tests run: 1, Failures: 0, Errors: 0
[INFO] Running com.twincheck.compare.ResponseComparatorTest    Tests run: 10, Failures: 0, Errors: 0
[INFO] Running com.twincheck.db.PostgresFixtureIntegrationTest Tests run: 2, Failures: 0, Errors: 0
[INFO] Running com.twincheck.scenario.ScenarioLoaderTest       Tests run: 3, Failures: 0, Errors: 0
[INFO] Running com.twincheck.config.ConfigLoaderTest           Tests run: 2, Failures: 0, Errors: 0
[INFO] Running com.twincheck.scenario.TemplateRendererTest     Tests run: 4, Failures: 0, Errors: 0
[INFO] Running com.twincheck.report.EvidenceReporterTest       Tests run: 1, Failures: 0, Errors: 0
[INFO] Running com.twincheck.RedactorTest                      Tests run: 3, Failures: 0, Errors: 0
[INFO] Results:
[INFO] Tests run: 34, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

Unit tests cover row matching, inserts/deletes, numeric value/scale, nullability, column types,
timestamp normalization evidence and ID-mapping suppression. Integration tests snapshot a real
PostgreSQL container. The Phase 2 E2E test launches both apps and asserts the exact differing records.

## CLI evidence (actual output)

```
TwinCheck run: run-20261203-214556-675d20
Scenarios: 4, steps: 13
Differences: 10 (HTTP: 5, database: 5)
  [HTTP DATE_SERIALIZATION] ... createdAt old=2024-01-15 09:30:00 new=2024-01-15T09:30:00
  [DB DB_NUMERIC_VALUE] phase2-partial-transfer/accounts/1/balance
      old=90.0000  new=85.0000
  [DB ROW_INSERTED] phase2-partial-transfer/transactions/4
      new={type=TRANSFER_OUT, amount=5.0000, balance_after=85.0000, ...}
  [DB DB_NUMERIC_VALUE] phase2-precision/accounts/3/balance
      old=11.0100  new=11.0000
  [DB DB_NUMERIC_VALUE] phase2-precision/transactions/4/amount
      old=1.0050   new=1.0000
Report: reports/run-20261203-214556-675d20/report.html
Evidence: reports/run-20261203-214556-675d20/report.json
```

From `report.json`: `phase1-baseline` → **0 database differences** (7 timestamp differences preserved
as `IgnoredEvidence`); `phase1-date-regression` → 0 DB differences; `phase2-partial-transfer` → 2;
`phase2-precision` → 3 (plus 2 ignored timestamp differences). All active rules appear verbatim in
the report, including `Timestamp strategy: IGNORE (values differ but are not reported; evidence preserved)`.

## Acceptance criteria

- Monetary precision detected with exact records: **yes** — accounts/3/balance and transactions/4/amount.
- Partial transfer detected with exact records: **yes** — accounts/1/balance and inserted transactions row 4.
- No differences caused solely by configured generated-ID mappings: **yes** — unit test asserts
  suppression plus preserved evidence.
- Equivalent initial data: **yes** — one canonical SQL pair, reset before every scenario.

## Notes / honest limitations

- Snapshot scope defaults to `snapshot-all-tables: true`, which discovers all tables in the PostgreSQL
  `public` schema and unions them with `snapshot-tables`. Tables outside `public` still require
  explicit configuration.
- Timestamp `IGNORE` is deliberately coarse; `TRUNCATE_TO_SECONDS` is available but still not robust
  across slow starts. Phase 5 will refine classification.
- Both full snapshots are embedded in reports, which is verbose for large datasets.
- No SQL execution evidence or independent invariants yet (Phase 4).
