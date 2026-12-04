# TwinCheck

Differential stateful verifier for Spring Boot upgrades.

TwinCheck answers: *after upgrading a Spring Boot application, does it still produce the same correct behaviour — including persisted state — under retries, concurrency and invalid inputs, even when HTTP responses look successful?*

It runs an **old** version (behavioural oracle) and a **new** version against **separate isolated PostgreSQL databases** initialized from the same deterministic snapshot, replays the same scenario against both, and compares HTTP and database end-state evidence. With `--adversarial`, it also generates retry, concurrent and boundary scenarios. Later phases add SQL invariants and reporting.

> **Current status: Phases 1–6A implemented.** External OSS validation is intentionally not implemented yet.
> See [docs/PHASE1.md](docs/PHASE1.md), [docs/PHASE2.md](docs/PHASE2.md), [docs/PHASE3.md](docs/PHASE3.md),
> [docs/PHASE4.md](docs/PHASE4.md), [docs/PHASE5.md](docs/PHASE5.md) and [docs/KNOWN_LIMITATIONS.md](docs/KNOWN_LIMITATIONS.md).

## Layout

```
demo/shared/schema.sql, data.sql   canonical schema + deterministic seed (one source of truth)
demo/bank-v1/                     Spring Boot 2.7.18, Java 17 (oracle)
demo/bank-v2/                     Spring Boot 3.5.16, Java 21 (upgrade under test)
twincheck/                        Java 21 CLI (Picocli + Spring Boot 3 + Testcontainers)
examples/scenarios/               YAML scenarios
examples/invariants/              example invariant definitions (consumed in Phase 4)
docs/                             architecture, phase notes, limitations
reports/                          generated per-run HTML + JSON evidence
.tools/                           local JDK 17 (not installed system-wide, gitignored)
```

## Prerequisites

- Java 21, Maven 3.9+, Docker daemon running (Testcontainers).
- Java 17 executable for `bank-v1`. This workspace contains an extracted Temurin JDK 17 at
  `.tools/jdk-17.0.21.1+2/Contents/Home/bin/java` — nothing was installed globally.

## Build and test

```bash
# Build demo applications with their own JDKs
JAVA_HOME=$PWD/.tools/jdk-17.0.21.1+2/Contents/Home mvn -B -q -f demo/bank-v1/pom.xml clean package -DskipTests
JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home mvn -B -q -f demo/bank-v2/pom.xml clean package -DskipTests

# Unit + integration + end-to-end tests (real apps, two PostgreSQL containers)
mvn -B -f twincheck/pom.xml test
```

Actual Phase 3 result: `Tests run: 41, Failures: 0, Errors: 0, Skipped: 0 — BUILD SUCCESS`.

## Run

```bash
mvn -B -q -f twincheck/pom.xml package -DskipTests

java -jar twincheck/target/twincheck.jar run \
  --old demo/bank-v1 \
  --new demo/bank-v2 \
  --scenarios examples/scenarios \
  --old-java "$PWD/.tools/jdk-17.0.21.1+2/Contents/Home/bin/java" \
  --new-java /Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home/bin/java \
  --skip-build \
  --adversarial
```

`--adversarial` generates retry, concurrent-withdrawal and boundary/invalid-input scenarios. Concurrent outcomes are reported as observed frequency, not deterministic proof.

`--migration-aware` (or `migration-aware: true` in config) runs Phase 4 migration-aware stateful upgrade verification: it initializes the old DB, copies old data to an isolated upgrade DB, executes the configured migration path, compares schema evolution and preservation contracts, then runs equivalent scenarios against the old app and the new app on the migrated DB. See `examples/migration-aware/safe.yaml` and `examples/migration-aware/unsafe.yaml`.

`--impact-analysis` (or `impact-analysis: true` in config) generates a Phase 5 upgrade impact evidence pack: a deterministic change inventory (dependencies, Java/Spring Boot, config, source code, DB migration scripts) and evidence-backed correlations from detected Phase 1–4 regressions to actual changes. Correlations are classified as `DIRECT_EVIDENCE`, `STRONG_CORRELATION`, `POSSIBLE_CORRELATION`, or `INCONCLUSIVE`; correlation never proves causation.

## Phase 6A: Redis cross-version state compatibility

Phase 6A verifies whether state written by one Spring Boot app version can be read by another over a shared Redis Testcontainers instance.

```bash
java -jar twincheck/target/twincheck.jar run \
  --old demo/bank-v1 --new demo/bank-v2 \
  --scenarios examples/scenarios/phase1-baseline.yaml \
  --state-compatibility-scenarios examples/state-compat \
  --redis-enabled --redis-regression none --skip-build \
  --old-java .tools/jdk-17.0.21.1+2/Contents/Home/bin/java \
  --new-java $JAVA_HOME/bin/java
```

Key options/config:

- `--redis-enabled` / `redis-enabled: true`
- `--redis-image` / `redis-image: redis:7`
- `--redis-ttl-tolerance-seconds` / `redis-ttl-tolerance-seconds: 2`
- `--state-compatibility-scenarios` / `state-compatibility-scenarios: [...]`
- `--redis-regression none|bidirectional|directional` (demo planted regression mode)

State compatibility scenarios support `target: old|new|writer|reader`. Writer/reader scenarios run same-version controls and both cross-version directions. Reports include verdicts (`PASS|FAIL|INCONCLUSIVE`), reason codes, control outcomes, and safe Redis metadata only (key names, type, TTL, size, hash). Raw Redis values, cookies, and session tokens are redacted from JSON/HTML reports and logs.

`--skip-build` reuses jars built above; omit it to have TwinCheck build each version with its own JDK.
Copy `twincheck-config.example.yaml` to `twincheck-config.yaml` and pass `--config` to change timeouts,
postgres image, ignored headers/paths, or report directory. Every active normalization rule is printed
in the report.

A successful CLI run writes `reports/<run-id>/report.html`, `report.json`, `junit.xml`, `report.sarif`, and separate redacted stdout/stderr logs for both applications. Exit codes: `0` clean/no blocking findings, `2` regression/fail/unsafe detected, `3` inconclusive with `--fail-on-inconclusive`.

## Phase plan

| Phase | Feature | Status |
|---|---|---|
| 1 | Runner + HTTP differential testing | **Implemented, tested** |
| 2 | Database end-state comparison | **Implemented, tested** |
| 3 | Adversarial scenario generation | **Implemented** |
| 4 | Migration-aware upgrade verification + invariants | **Implemented** |
| 5 | Upgrade impact evidence pack | **Implemented** |
| — | `reproduce` command / full reporting workflow | Not started |
| — | External OSS application validation | Not started |

## Design in one paragraph

Two independently built and launched applications, two isolated PostgreSQL containers, one canonical
SQL snapshot applied to both before *every* scenario, an HTTP comparator and a database end-state
comparator that both report evidence (exact status/headers/JSON paths or table/primary key/column and
both values). Generated IDs are captured from the old version and reused in both; configured ID
mappings are applied before row matching. Nothing is normalized unless explicitly configured, and
even ignored differences are preserved as evidence. The old version is an oracle for **equivalence**,
not proof of business correctness — independent invariants are a later phase.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Demo application and planted regressions](demo/README.md)
- [Phase 1 notes and results](docs/PHASE1.md)
- [Known limitations](docs/KNOWN_LIMITATIONS.md)
- [Example scenarios](examples/scenarios) · [Example invariants](examples/invariants)
