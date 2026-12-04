# Phase 1 — implementation notes and results

**Scope:** runner + HTTP differential testing. No database comparison yet.

## What was built

- Two runnable demo apps with equivalent endpoints and a deterministic shared seed.
- Only planted regression #6 (JSON date format) is active in v2, per the phase-by-phase instruction.
- CLI `twincheck run` with version-specific Java paths, independent Maven builds, free ports,
  health readiness, separate redacted logs, bounded timeouts and safe shutdown.
- Two isolated Testcontainers with identical initialization and a reset before each scenario.
- YAML scenarios with ordered steps, `{{variable}}` capture/reuse, JSON-pointer captures,
  status/header/JSON-tree comparison and evidence reports (JSON + minimal HTML).

## Tests (actual output, 2026-12-03)

```
[INFO] Running com.twincheck.Phase1EndToEndTest
[INFO] Tests run: 1, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 7.881 s
[INFO] Running com.twincheck.config.ConfigLoaderTest
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0
[INFO] Running com.twincheck.scenario.TemplateRendererTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0
[INFO] Running com.twincheck.scenario.ScenarioLoaderTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0
[INFO] Running com.twincheck.compare.ResponseComparatorTest
[INFO] Tests run: 10, Failures: 0, Errors: 0, Skipped: 0
[INFO] Running com.twincheck.db.PostgresFixtureIntegrationTest
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0
[INFO] Running com.twincheck.report.EvidenceReporterTest
[INFO] Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
[INFO] Running com.twincheck.RedactorTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0
[INFO] Results:
[INFO] Tests run: 26, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

Unit tests cover comparison (status, missing fields, null/type changes, dates, numeric scale,
headers, ignored-path evidence), YAML loading, template rendering and JSON-pointer capture,
config loading, redaction and report rendering. Integration tests use real PostgreSQL
Testcontainers (two containers, snapshot equivalence and reset). The E2E test launches both real
apps and asserts both the planted regression and a zero-difference baseline.

## CLI evidence (actual output)

```
TwinCheck run: run-20261203-213145-0acdc6
Scenarios: 2, steps: 10
Differences: 4
  [DATE_SERIALIZATION] phase1-date-regression/read-seeded-account/DATE_SERIALIZATION$.createdAt
      old=2024-01-15 09:30:00
      new=2024-01-15T09:30:00
  [CAPTURE_MISMATCH] phase1-date-regression/read-seeded-account/CAPTURE_MISMATCH/createdAt
  [DATE_SERIALIZATION] phase1-date-regression/list-seeded-transactions/...createdAt  (two rows)
Report: reports/run-20261203-213145-0acdc6/report.html
Evidence: reports/run-20261203-213145-0acdc6/report.json
```

Report summary from `report.json`: `phase1-baseline` → **0 differences**;
`phase1-date-regression` → **4 differences**. Generated-ID reuse is visible in the baseline
evidence: the deposit step resolved to `/accounts/3/deposit` in both versions with identical
bodies (`"amount":4.7500,"balanceAfter":30.2500`).

## Acceptance criteria

- Date serialization regression detected: **yes**, exact paths and values in report.
- Identical behaviour produces no false positives: **yes**, 0 differences in baseline scenario.
- Real request/response evidence shown: **yes**, JSON + HTML with both exchanges per step.

## Honest limitations at this point

- No persisted-state comparison: a 200 response with a wrong row in the DB would pass Phase 1.
- Only authored scenarios; no retry/concurrency/invalid-input generation yet.
- Only one of six regressions is active; the other five are documented, not planted yet.
- No SQL capture, no business invariants, no `reproduce` command.
- Generated-ID mappings are reported as "none" and not applied; scenarios rely on deterministic IDs.
- Reports classify nothing yet (violation / expected / inconclusive comes in Phase 5).
