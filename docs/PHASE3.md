# Phase 3 — adversarial scenario generation

**Scope:** generate and run adversarial scenarios that stress retries, concurrency and
boundary/invalid inputs. HTTP and database end-state comparison from Phases 1–2 remain active.
Phase 3 plants regressions #1 (duplicate payment) and #3 (concurrent withdrawal) in `bank-v2`.

## What was built

- `AdversarialGenerator`: produces demo-oriented adversarial scenarios when enabled:
  - **Retry/idempotency:** repeats the same payment with the same `Idempotency-Key` to detect
    duplicate effects.
  - **Concurrent withdrawal:** fires parallel withdrawals against the same account and reports the
    observed response-status distribution.
  - **Boundary/invalid inputs:** negative/zero amounts, oversized transfer, missing idempotency key,
    and missing-account requests that should fail identically.
- `ScenarioExecutor` concurrent mode: scenarios with `concurrency > 1` execute parallel batches
  against each version. Pairwise attempt comparison is not treated as meaningful because of
  interleaving; instead TwinCheck records all exchanges and reports a
  `CONCURRENT_DISTRIBUTION` difference when observed status distributions differ.
- CLI/config: `--adversarial`, `--adversarial-concurrency`, `--adversarial-iterations`, and matching
  config keys (`generate-adversarial`, `adversarial-concurrency`, `adversarial-iterations`).
- Reports/limitations updated to distinguish authored-only runs from adversarial-enabled runs.

## Planted regressions detected

| # | Regression | Evidence |
|---|---|---|
| 1 | Duplicate payment | Retry with same `Idempotency-Key` produces HTTP and/or DB differences; v2 persists an extra `payments` row and debits balance again. |
| 3 | Concurrent withdrawal | Parallel withdrawals produce different observed status distributions and/or DB end-state differences; v2 can overdraw because the `FOR UPDATE` lock/check is missing. |

## Tests (actual output, 2026-12-03)

Unit tests (excluding Docker/Testcontainers integration and E2E):

```
[INFO] Running com.twincheck.adversarial.AdversarialGeneratorTest
[INFO] Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
[INFO] Running com.twincheck.config.ConfigLoaderTest
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0
...
[INFO] Tests run: 33, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

Full suite including Phase 1/2/3 end-to-end and PostgreSQL integration tests:

```
[INFO] Running com.twincheck.Phase3EndToEndTest
[INFO] Tests run: 1, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 10.31 s -- in com.twincheck.Phase3EndToEndTest
...
[INFO] Tests run: 41, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

Phase 3 E2E covers: retry idempotency regression detection, concurrent withdrawal regression detection
(distribution or DB evidence), and no false positives on generated boundary/invalid-input scenarios.

## Acceptance criteria

- Retry/idempotency regression detected: **yes** — duplicate payment produces detectable HTTP/DB evidence.
- Concurrent withdrawal regression detected: **yes** — observed status distribution and/or DB state differs.
- Boundary inputs produce no false positives in the demo: **yes** — generated boundary scenarios compared cleanly.
- Concurrent outcomes reported honestly: **yes** — reported as observed frequency/distribution, not deterministic proof.

## Notes / honest limitations

- Adversarial generation is heuristic and demo-oriented; it does not discover arbitrary endpoints from OpenAPI/source.
- Concurrent tests are inherently timing-sensitive. A detected difference is evidence; no difference in one run is not proof of absence.
- SQL capture and independent business invariants remain Phase 4.
- `reproduce`, severity classification, and full report workflow remain Phase 5.
