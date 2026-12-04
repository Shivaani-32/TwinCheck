# Phase 5 — Upgrade Impact Evidence Pack

## Objective

Phase 5 adds a deterministic, evidence-backed impact analysis layer on top of existing Phase 1–4 findings. It does **not** claim root cause; it reports change inventory and correlations with explicit uncertainty.

## What it adds

- **Change inventory**: compares old/new application artifacts and reports added/removed/modified items for:
  - Maven dependencies and versions
  - Java / Spring Boot / build properties
  - Configuration files (`application*.properties/yml/yaml`, selected resource config)
  - Source-code files under `src/main/java`
  - DB migration scripts (configured scripts/directories and common migration locations)
- **Regression correlation**: links detected Phase 1–4 findings to actual detected changes. Supported finding sources include HTTP differences, DB differences, concurrent distribution differences, invariant violations, preservation findings, and schema evolution findings.
- **Impact analysis**: aggregates affected endpoints, tables, columns, invariants, scenarios, and components from evidence-backed correlations.
- **Evidence classification**: each correlation is classified as `DIRECT_EVIDENCE`, `STRONG_CORRELATION`, `POSSIBLE_CORRELATION`, or `INCONCLUSIVE`.
- **Report integration**: `impactEvidencePack` is added to `report.json` and rendered in `report.html` when enabled.

## CLI / config

```bash
java -jar twincheck/target/twincheck.jar run ... --impact-analysis
```

Config:

```yaml
impact-analysis: true
```

## Evidence rules

- Every correlation references an actual regression/finding and an actual change inventory item.
- Correlations include supporting evidence and uncertainty.
- Correlation never proves causation.
- If no supporting change evidence is found, no fabricated correlation is emitted.

## Demo findings (banking demo)

Using `--impact-analysis` on the existing demo regressions:

- **Date serialization regression** (`DATE_SERIALIZATION`): correlated to the actual `src/main/java/com/example/bank/DateFormats.java` change with `STRONG_CORRELATION`.
- **Monetary precision regression** (HTTP `JSON_VALUE` + DB `DB_NUMERIC_VALUE`): correlated to actual `Money.java` and `BankService.java` changes with `STRONG_CORRELATION`.
- **Transaction-related regression** (partial transfer, `ROW_INSERTED`/DB value evidence): correlated to actual `BankService.java` changes; row-presence correlation reported as `POSSIBLE_CORRELATION` because transaction behavior can have multiple causes.

## Validation

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home mvn -B -pl twincheck -am test
```

## Limitations

- Deterministic heuristic analysis, not semantic root-cause proof.
- Scans available project artifacts; may miss external/runtime/build-plugin/generated changes.
- Source comparison is file/text evidence oriented; not AST/dataflow slicing.
- Correlations are emitted only when actual evidence supports them.
