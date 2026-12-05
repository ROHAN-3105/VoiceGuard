# VoiceGuard database and dashboard API

## Run profiles

| Mode | Data source | Behavior |
| --- | --- | --- |
| Default application | In-memory H2 in MySQL compatibility mode | Flyway migrates the schema and Hibernate validates it. The audit, batch, history and review APIs persist data for the process lifetime. |
| `mysql` profile | MySQL 8.4 | Same schema and APIs. History survives application restart. |
| Standalone evaluator | None | The evaluator activates `standalone` and runs the in-process Java engine. The mandatory STANDARD command uses no MySQL, Ollama, GPU, API key or frontend. |

Spring Boot 3.5.16 pins Flyway 11.7.2, MySQL Connector/J 9.7.0, Hibernate 6.6.53.Final, H2 2.3.232 and Testcontainers 1.21.4. Flyway applies [the versioned migration](../src/main/resources/db/migration/V1__audit_history.sql) and verifies its checksum at startup. Hibernate validates tables and column mappings. Changes to released schemas belong in a subsequent migration.

| Environment variable | Default | Description |
| --- | --- | --- |
| `MYSQL_HOST` | `127.0.0.1` | Database host for direct Spring Boot startup. Compose sets this to its private `mysql` service. |
| `MYSQL_PORT` | `3306` | TCP port. |
| `MYSQL_DATABASE` | `voiceguard` | Existing database name. |
| `MYSQL_USER` | `voiceguard` | Dedicated database principal with DDL and DML access to this database. |
| `MYSQL_PASSWORD` | Required in the MySQL profile | Set through the process environment. |
| `VOICEGUARD_SEMANTIC_ENABLED` | `false` | Enables local inference for explicit HYBRID requests. |

[.env.example](../.env.example) lists the Compose-only `VOICEGUARD_MYSQL_*` variables. Compose maps them to the application and database containers. When running Spring Boot directly, set the table's `MYSQL_*` variables in the process environment. The official MySQL container initializes an empty volume with a dedicated user and a separate root password. Flyway then creates the application tables. An existing MySQL server only needs a dedicated account and empty schema.

One isolated local database can be started on port 3307 if Docker is available. Use your own local passwords in place of the examples.

```powershell
$env:MYSQL_DATABASE = 'voiceguard'
$env:MYSQL_USER = 'voiceguard'
$env:MYSQL_PASSWORD = 'replace-with-local-app-password'
$env:MYSQL_ROOT_PASSWORD = 'replace-with-local-root-password'
$env:MYSQL_PORT = '3307'
docker run --name voiceguard-mysql -d -p 127.0.0.1:3307:3306 `
  --mount type=volume,src=voiceguard-mysql-data,dst=/var/lib/mysql `
  -e MYSQL_DATABASE -e MYSQL_USER -e MYSQL_PASSWORD -e MYSQL_ROOT_PASSWORD `
  'mysql@sha256:a81d043930e51745522bd5c430961cf8286f0a23f0a9a2a6e0108f7ea71b0902'
# Wait for MySQL to report that it is ready for connections.
java -jar .\target\voiceguard-0.1.0.jar '--spring.profiles.active=mysql'
```

## Schema

| Table | Parent and identity | Data |
| --- | --- | --- |
| `calls` | SHA-256 key for the exact call ID | Caller and agent IDs, precise conversation timestamp, trusted event snapshot, content hash, ingestion time |
| `conversation_turns` | Call key and zero-based position | Speaker and exact utterance |
| `audit_results` | Generated audit ID and call key | Policy revision, mode, status, severity, semantic status and timing, error and creation time |
| `policy_violations` | Audit ID and unique ordinal | Policy ID/version/category, certainty, source, speaker and exact turn evidence with UTF-16 offsets, explanation, recommended action |
| `batch_jobs` | Batch UUID | Mode, status, submitted size, optional idempotency key hash, request hash, and job timestamps |
| `batch_items` | Batch UUID and unique input index, optional audit FK | Submitted ID, worker outcome and error, progress timestamp |
| `review_cases` | One per REVIEW_REQUIRED audit | Status, resolution, optimistic version, creation and update timestamps |
| `review_history` | Review case ID and ordered entry ID | Status, resolution, reviewer label, note, timestamp |

An audit and its findings are immutable snapshots. Calls use exact ID identity, including case. The ordered transcript, agent, full-precision timestamp and trusted events are fingerprinted. Reusing the call ID with a different fingerprint returns HTTP 409 `CALL_ID_CONFLICT`. A missing metadata object and an empty trusted-event list are equivalent.

Completed decisions replay the same stored audit ID for the same call, policy revision, requested mode and applicable semantic configuration. Configuration-determined skips are also reusable. Transient semantic failures and engine errors are recorded as separate attempts so a later request can recover. An initial insert race is retried once after a duplicate-key rollback. A database row lock and unique replay key serialize concurrent commits for an existing call; concurrent requests can still perform duplicate inference outside the transaction. The transcript, machine result, ordered findings, any review case and its initial history, and any batch link commit together.

For JSON batch and multipart submissions, supply a stable `Idempotency-Key` of up to 128 characters to get the same batch UUID for a replay of the same parsed input and mode. A different request using that key returns HTTP 409 `IDEMPOTENCY_CONFLICT`. Submissions without a key create new jobs while reusing eligible individual audit results. Duplicate call IDs within one input batch are rejected at later input positions.

Each job persists its input slots before execution. Progress is derived from committed slot outcomes so counts and item pages agree after restart. Terminal items and their audit links survive. At startup, outstanding QUEUED and RUNNING jobs become terminal and their unfinished slots receive `BATCH_INTERRUPTED`. Resubmit original input with a fresh batch key to retry. This recovery policy assumes one VoiceGuard instance owns a database. The existing bounded worker lanes and HTTP 429 admission apply. Storage failure returns HTTP 503 `PERSISTENCE_UNAVAILABLE` for a synchronous request. Batch write failures are surfaced through failed items or a 503 when storage cannot be queried. The next successful read reconciles a locally finished job whose final state could not be committed.

## History and dashboard

Every persisted `POST /api/audit/call` returns `X-Audit-Id`. Batch result items with a stored result expose `auditId`.

| Endpoint | Use |
| --- | --- |
| `GET /api/calls` | Search and page transcript summaries |
| `GET /api/calls/{callId}` | Read one transcript with ordered turns |
| `GET /api/calls/by-id?callId=…` | Read exact call IDs that contain path delimiters |
| `GET /api/audits` | Browse chronological audit attempts |
| `GET /api/audits/{auditId}` | Retrieve complete machine findings and semantic status |
| `GET /api/violations` | Browse rows for confirmed and uncertain findings |
| `GET /api/dashboard/summary` | Read outcome counts, open reviews, finding count and five recent audits |
| `GET /api/dashboard/trends` | UTC day counts by outcome, including empty days |
| `GET /api/dashboard/policies` | Finding and distinct audit counts by policy |
| `GET /api/reviews`, `GET /api/reviews/{reviewId}` | Read the review queue or one case and the linked audit |
| `GET /api/reviews/{reviewId}/history` | Page the append-only review history |
| `PATCH /api/reviews/{reviewId}` | Append a human note or resolve a case using its current version |

Lists accept zero-based `page`, `size` from 1 to 100, and `sort=NEWEST|OLDEST`. Search with `q` across call IDs and agent IDs, or use `callId` for an exact ID and `agentId` for a case-insensitive match. Use `status`, `severity`, `policyId` and `mode` to filter audits. UTC `from` (inclusive) and `to` (exclusive) refer to audit creation time. Finding lists and policy distributions apply severity and policy filters to the finding itself. The review list adds `reviewStatus`. Trends default to the previous 30 UTC calendar days including today and accept a maximum interval of 366 days.

To resolve a case, send its current `version`, `status=RESOLVED`, `resolution` (`CONFIRMED_VIOLATION`, `NO_VIOLATION`, or `INCONCLUSIVE`), `reviewer`, and a `note`. Open cases also accept `OPEN` or `IN_REVIEW` updates without a resolution. Versions protect concurrent reviewers and a stale version returns HTTP 409. The human outcome is recorded separately from the machine result. The reviewer field is a display label in this local API. Authentication and access control are future integration work.

## Verification commands

Use Java 21 and run `.\mvnw.cmd clean verify`. This includes the H2 migration, API, concurrency, rollback and recovery suite. Enable the isolated test with `.\mvnw.cmd "-Dvoiceguard.test.mysql=true" clean verify` when Docker is running. The MySQL test uses the pinned image above and drives real HTTP against a temporary database, including across an application restart. Run the mandatory STANDARD sample workflow with `powershell -ExecutionPolicy Bypass -File .\scripts\evaluate.ps1 -Offline` after caching dependencies. The standalone throughput reports measure Java execution. Database throughput and cold-cache Docker evaluator timing remain separate measurements.

On 5 December 2026 the full build passed 96 tests with Java 21.0.9, including 11 new H2 persistence tests and the MySQL 8.4.13 Testcontainers test. Flyway emitted its MySQL version verification advisory. The pinned instance successfully applied V1, passed Hibernate schema validation, and validated the same migration on the second application startup. Six concurrent HTTP submissions reused one audit ID. History, filters, UTC trends, reviewer updates, and interrupted-batch recovery were exercised with real HTTP. The second application retrieved the original audit, resolved case and committed batch item, and reported the unfinished item as interrupted.

The cached offline sample workflow finished in 30.2 seconds. It ran with the MySQL profile selected and with the semantic origin pointing at an unused port. Its standalone stage opened no database connection. The 50 audited calls reproduced 100% confirmed precision, recall and F1 with five review outcomes and zero errors. Across all 950 STANDARD regression calls, the original scores reproduced, including 75.0% held-out F1 and 81.8% adversarial F1. The prior 100,000-call benchmark remains the in-process Java measurement.
