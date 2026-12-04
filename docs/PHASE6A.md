# Phase 6A — Redis Cross-Version State Compatibility

Phase 6A extends TwinCheck with shared-state compatibility verification. It runs old and new application versions simultaneously against the same isolated Redis Testcontainers instance while preserving per-version PostgreSQL isolation.

## What it verifies

- Redis-backed sessions
- Redis cache entries
- Redis-backed application state
- Application-level serialized Java objects

For writer/reader scenarios, TwinCheck executes four directions:

1. `SAME_VERSION_OLD` control (old writes, old reads)
2. `SAME_VERSION_NEW` control (new writes, new reads)
3. `OLD_WRITES_NEW_READS` forward compatibility
4. `NEW_WRITES_OLD_READS` rollback compatibility

If a same-version control fails, the corresponding cross-version direction is reported as `INCONCLUSIVE` with `CONTROL_TEST_FAILED`.

## Scenario format

Steps may include `target: old|new|writer|reader`.

```yaml
name: redis-object-compat
type: state-compatibility
stateType: serialized-object
stateProvider: redis
observedKeys: [obj:shared-object]
steps:
  - name: write-object
    target: writer
    request:
      method: POST
      path: /redis/object/shared-object
      body: {id: shared-object, value: payload-v1}
  - name: read-object
    target: reader
    request:
      method: GET
      path: /redis/object/shared-object
```

## Capture support

Scenario captures support:

- JSON body pointers (`$.id`)
- Response headers (`header:Location`)
- Set-Cookie values (`set-cookie:SESSION` or `cookie:SESSION`)

Captured values can be reused in request headers/body/path templates. Captured cookies/session tokens are redacted from JSON/HTML reports and logs.

## Safety

- Redis is started as an isolated Testcontainers instance.
- Before any destructive flush/reset, TwinCheck verifies the Redis sentinel identity belongs to the active container. If verification fails, cleanup is refused.
- Redis state is reset between scenarios and between compatibility directions.
- Reports include safe metadata only: key names, data types, TTL, size, hash. Raw Redis values are never reported.

## Verdicts and reason codes

Verdicts: `PASS`, `FAIL`, `INCONCLUSIVE`.

Reason codes include `DESERIALIZATION_ERROR`, `MISSING_STATE`, `FORMAT_MISMATCH`, `TTL_MISMATCH`, `CONTROL_TEST_FAILED`.

TTL differences within `redis-ttl-tolerance-seconds` are acceptable. Ambiguous TTL observations may be reported as `INCONCLUSIVE`.

## Demo regressions

Demo apps expose optional Redis endpoints under Maven profile `-Predis` and Spring profile `redis`. Regression mode is selected by `twincheck.redis.regression` / `--redis-regression`:

- `none`: compatible behavior
- `bidirectional`: v2 cannot read v1 serialized payloads and v1 cannot read v2 payloads
- `directional`: v2 can read v1 payloads, but v1 cannot read v2 payloads
