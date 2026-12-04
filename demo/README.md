# Demo workspace — bank-v1 and bank-v2

Two realistic Spring Boot banking applications with **equivalent HTTP APIs** and one shared,
deterministic starting state. TwinCheck uses `bank-v1` as the behavioural oracle and `bank-v2`
as the upgraded application under test.

## Versions

| App | Spring Boot | Java | Build command |
|---|---|---|---|
| `bank-v1` | 2.7.18 | 17 | `JAVA_HOME=<jdk17-home> mvn -B -q -f demo/bank-v1/pom.xml clean package -DskipTests` |
| `bank-v2` | 3.5.16 | 21 | `JAVA_HOME=<jdk21-home> mvn -B -q -f demo/bank-v2/pom.xml clean package -DskipTests` |

Jars are `demo/bank-v1/target/bank-v1.jar` and `demo/bank-v2/target/bank-v2.jar`.
Neither app initializes its own database (`spring.sql.init.mode=never`): TwinCheck applies
[`shared/schema.sql`](shared/schema.sql) and [`shared/data.sql`](shared/data.sql) to both
containers before startup. This makes the starting state literally the same files on both sides.

## API (identical in both versions during Phase 1)

| Method | Path | Notes |
|---|---|---|
| POST | `/accounts` | body `{owner, initialBalance}` → `{id, owner, balance}` |
| GET | `/accounts/{id}` | header `X-User-Id` → account incl. `createdAt` |
| GET | `/accounts/{id}/transactions` | header `X-User-Id` → list incl. `createdAt` |
| POST | `/accounts/{id}/deposit` | header `X-User-Id`, body `{amount, reference}` |
| POST | `/accounts/{id}/withdraw` | header `X-User-Id`, body `{amount, reference}`; rejects overdraft |
| POST | `/transfers` | header `X-User-Id`, body `{fromAccountId, toAccountId, amount, reference}` |
| POST | `/payments` | headers `X-User-Id`, `Idempotency-Key`; body `{accountId, amount, reference}` |
| GET | `/actuator/health` | readiness probe |

Balances are `NUMERIC(19,4)`. Money is rounded to scale 4 with `HALF_UP` in both versions in
Phase 1. All write paths are transactional; balance reads use `FOR UPDATE`.

Seed data: alice (id 1, balance 90.0000), bob (id 2, balance 50.0000), three transactions with
**fixed** `created_at` values (`2024-01-15 09:30:00`, `2024-02-20 14:45:00`, `2024-03-01 11:00:00`),
and no payments. Fixed timestamps make read scenarios repeatable; DB-generated timestamps only
appear in write responses, which intentionally omit them in Phase 1.

## Planted regressions

Per your instruction, regressions are planted **in the phase that detects them**. The table below
documents all six and the observable evidence expected when each becomes active.

| # | Regression | Phase | Version behaviour when active | Expected evidence | Status |
|---|---|---|---|---|---|
| 1 | Duplicate payment | 3 | v2 stores a fresh key per retry instead of reusing `Idempotency-Key`, so a retry inserts another payment | Two `payments` rows for one key; balance debited twice; retry HTTP response differs | **Planted and detected** |
| 2 | Monetary precision | 2 | `Money.persist()` rounds to scale 2 with `HALF_EVEN` at every DB write while API responses keep scale-4 values | `accounts.balance` / `transactions.amount` differ (e.g. 11.0100 vs 11.0000, 1.0050 vs 1.0000); exact PK and column reported | **Planted and detected** |
| 3 | Concurrent withdrawal | 3 | v2 loses the `FOR UPDATE` lock / check, allowing overdraft | Concurrent status distribution differs and/or `accounts.balance` becomes negative/incorrect; reported as observed frequency | **Planted and detected** |
| 4 | Partial transfer | 2 | v2 commits the first transfer leg in its own transaction; the second leg can fail independently | A transfer to a missing account returns the same HTTP 404 in both versions, but v2 has an extra `TRANSFER_OUT` row and a reduced `accounts.balance` | **Planted and detected** |
| 5 | Authorization | 4 | v2 removes the ownership check | User A receives 200 + user B's account data; v1 returns 403 | **Not planted yet** |
| 6 | Date serialization | 1 | v2 emits `yyyy-MM-dd'T'HH:mm:ss`, v1 emits `yyyy-MM-dd HH:mm:ss` | `DATE_SERIALIZATION` at `$.createdAt` and `$.rows[i].createdAt`; same instant, different JSON text | **Planted and detected** |

Phase 1: the only source difference was `DateFormats.java`. Phase 2 additionally changed v2's
`Money.persist()` (used only at DB write sites) and split `BankService.transfer()` into two independently
committed legs. Phase 3 additionally plants an idempotency-key handling regression in `pay()` and removes
the `FOR UPDATE` lock from `withdraw()`. API responses still use `Money.normalize()` (scale 4), so the
precision regression is initially silent over HTTP. The remaining regressions are planted in their
detecting phases.

## Local manual run (without TwinCheck)

Start PostgreSQL, apply the two shared SQL files, then:

```bash
java -jar demo/bank-v1/target/bank-v1.jar \
  --server.port=18081 \
  --spring.datasource.url=jdbc:postgresql://127.0.0.1:5432/bank_v1 \
  --spring.datasource.username=bank --spring.datasource.password=bank

curl -H 'X-User-Id: alice' http://127.0.0.1:18081/accounts/1
```

TwinCheck automates all of this with per-version Java paths, isolated containers and cleanup.

## Phase 6A Redis state compatibility

The demo apps include optional Redis endpoints behind Maven profile `-Predis` and Spring profile `redis`.
Build with `mvn -q -DskipTests -Predis clean package` in each demo app. State compatibility scenarios live in
`examples/state-compat/` and cover session, cache, and serialized Java object compatibility. Demo regression
mode is controlled by `--redis-regression none|bidirectional|directional` (or `twincheck.redis.regression`).
