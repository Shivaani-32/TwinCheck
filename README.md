# TwinCheck

**Differential, Stateful Verification for Spring Boot Upgrades**

TwinCheck runs your old and new Spring Boot versions side by side, replays the same scenarios against both, and compares what each returns and what each leaves in the database.

It catches upgrade bugs that healthy-looking HTTP responses can hide: double-applied payments, lost precision, dropped rows, and unreadable sessions.

## What It Does

- **HTTP Comparison:** Compares status codes, headers, and JSON bodies, showing the exact path and both values for every difference.
- **Database Comparison:** Performs row-by-row, primary-key-matched comparisons after every scenario, detecting inserted, deleted, and changed rows, including type, nullability, and decimal-scale differences.
- **Adversarial Scenarios (`--adversarial`):** Generates retry, concurrency, and boundary/invalid-input tests.
- **Migration Verification (`--migration-aware`):** Runs the new migration on a copy of the old populated database, then checks schema changes, data preservation contracts, and business invariants, with separate verdicts for each.
- **Impact Analysis (`--impact-analysis`):** Links detected regressions to dependency, configuration, source-code, or migration changes that may explain them, with confidence levels.
- **Redis State Compatibility (`--redis-enabled`):** Checks whether sessions, cache entries, and application state written by one version can be read by the other, in both directions, with same-version controls.
- **Evidence Reports:** Generates HTML, JSON, JUnit XML, and SARIF reports, with sensitive values redacted.

Each version is built and run using its own JDK against an isolated PostgreSQL container. Both databases are reset to the same snapshot before every scenario.

## How It Differs

| Tool | What It Does | What TwinCheck Adds |
|---|---|---|
| OpenRewrite, Spring Boot Migrator | Automate code changes for upgrades | Shows what changed in application behaviour and persisted data afterwards |
| Flyway, Liquibase, Atlas | Run and validate migrations | Verifies the application and migrated data, not just the migration scripts |
| Diffy, behaviordiff | Compare responses or application state between versions | Spring Boot upgrade focus, per-version JDKs, migration checks, invariants, impact analysis, and Redis compatibility |
| migcheck | Finds old-release queries that fail on a new schema | Compares application behaviour and persisted data |
| EvoMaster, Keploy | Generate or replay API tests | Compares two live application versions side by side |

## Quick Start

**Prerequisites:** Java 21, Maven 3.9+, a Java 17 executable for the demo, and Docker running.

Set your Java paths:

```bash
export JAVA17_HOME=/path/to/jdk-17
export JAVA21_HOME=/path/to/jdk-21
```

**Build the demo applications and TwinCheck:**

```bash
JAVA_HOME=$JAVA17_HOME mvn -B -q -f demo/bank-v1/pom.xml clean package -DskipTests

JAVA_HOME=$JAVA21_HOME mvn -B -q -f demo/bank-v2/pom.xml clean package -DskipTests

JAVA_HOME=$JAVA21_HOME mvn -B -q -f twincheck/pom.xml package -DskipTests
```

**Run TwinCheck:**

```bash
java -jar twincheck/target/twincheck.jar run \
  --old demo/bank-v1 --new demo/bank-v2 \
  --scenarios examples/scenarios \
  --old-java "$JAVA17_HOME/bin/java" \
  --new-java "$JAVA21_HOME/bin/java" \
  --skip-build --adversarial
```

Open `reports/<run-id>/report.html` to view the results.

**Run the test suite:**

```bash
JAVA_HOME=$JAVA21_HOME mvn -B -f twincheck/pom.xml test
```

## Common Runs

| Goal | Option |
|---|---|
| Verify a migration | `--migration-aware --config examples/migration-aware/safe.yaml` (or `unsafe.yaml`) |
| Find likely regression causes | `--impact-analysis` |
| Check Redis state compatibility | `--state-compatibility-scenarios examples/state-compat --redis-enabled` |

Copy `twincheck-config.example.yaml` and pass it using `--config` to configure ignore rules, ID mappings, database scripts, preservation contracts, and invariants.

Run `java -jar twincheck/target/twincheck.jar run --help` for the complete command-line reference.

## Using TwinCheck With Your Own Application

1. Point `--old` and `--new` to the respective application project directories or JARs.
2. Configure `--old-java` and `--new-java` with the appropriate Java executables.
3. Ensure each application exposes a working `/actuator/health` endpoint.
4. Provide database schema and seed SQL scripts.
5. Write YAML scenarios for the workflows you want to verify. See `examples/scenarios`.
6. Configure ignore rules for fields that legitimately differ between versions.

## Reports and Exit Codes

Every run generates a directory under `reports/<run-id>/`:

| File | Purpose |
|---|---|
| `report.html` | Human-readable verification report |
| `report.json` | Machine-readable evidence |
| `junit.xml` | JUnit-compatible test results |
| `report.sarif` | Static analysis and code-scanning integration |
| Application logs | Redacted stdout and stderr from both versions |

**Exit codes:**

| Code | Meaning |
|---|---|
| `0` | Clean |
| `2` | Regression, failure, or unsafe change detected |
| `3` | Inconclusive result (with `--fail-on-inconclusive`) |

## Demo Applications and Documentation

The repository includes two demo applications:

- **bank-v1:** Spring Boot 2.7, Java 17 — behavioural reference.
- **bank-v2:** Spring Boot 3.5, Java 21 — upgraded application under test.

The demos include planted regressions, along with safe and unsafe migration examples.

For more details, see:

- [`demo/README.md`](demo/README.md) — Demo applications and planted regressions.
## Architecture Flow

```mermaid
flowchart LR
    A[User / CI runs TwinCheck] --> B[Load config + scenarios]
    B --> C[Preflight checks<br/>Docker, Java, files, jars, YAML]
    C --> D[Start isolated test setup<br/>Testcontainers Postgres/Redis]

    D --> E1[Start OLD app version]
    D --> E2[Start NEW app version]

    E1 --> F[Run same scenarios on both]
    E2 --> F

    F --> G1[Compare API responses<br/>status / headers / JSON]
    F --> G2[Compare database end-state<br/>tables / rows / columns]
    F --> G3[Optional checks<br/>migration, impact, Redis, operational]

    G1 --> H[Build RunReport + Coverage map]
    G2 --> H
    G3 --> H

    H --> I[Generate evidence artifacts]
    I --> J1[report.json / report.html]
    I --> J2[junit.xml / report.sarif]
    I --> J3[repro bundle zip]

    J1 --> K[Dashboard / Developer review]
    J2 --> L[CI / GitHub Actions]
    J3 --> K
```

---

**TwinCheck — Verify that your Spring Boot upgrade still does the right thing, not just that it runs.**
