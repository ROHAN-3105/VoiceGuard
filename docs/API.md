# VoiceGuard API reference

## Endpoints

| Endpoint | Purpose |
| --- | --- |
| `GET /api/health` | Application status |
| `GET /actuator/health` | Spring and configured database health |
| `GET /api/policies` | Policy definitions and SHA-256 revision |
| `GET /api/semantic/status` | Probe Ollama and the configured model and read routing and resource limits |
| `POST /api/audit/call` | Audit one JSON transcript |
| `POST /api/audit/batch` | Submit a JSON array of calls and receive HTTP 202 with a batch ID |
| `POST /api/audit/upload` | Submit a multipart `file` containing a UTF-8 JSON array or CSV |
| `GET /api/audit/batch/{batchId}` | Read progress, counts and processing duration |
| `GET /api/audit/batch/{batchId}/results?page=0&size=25` | Read a page of terminal items |
| `GET /api/calls`, `GET /api/calls/{callId}`, `GET /api/calls/by-id?callId=…` | Find stored calls and read ordered transcripts |
| `GET /api/audits`, `GET /api/audits/{auditId}`, `GET /api/violations` | Read persisted audit history and evidence |
| `GET /api/dashboard/summary`, `/api/dashboard/trends`, `/api/dashboard/policies` | Query outcomes, UTC trends and policy counts |
| `GET /api/reviews`, `GET/PATCH /api/reviews/{reviewId}` | Browse the review queue, add notes and resolve cases |
| `GET /api/reviews/{reviewId}/history` | Read the review case event history |
| `GET /api/benchmarks/latest` | Read the newest measured performance report |
| `GET /api/benchmarks` | Read up to 25 measured performance reports |
| `GET /api/evaluation/latest` | Read the newest measured accuracy report |
| `GET /api/invariants/status` | Read the runtime invariant report |
| `GET /swagger-ui/index.html`, `GET /v3/api-docs` | Interactive Swagger UI and OpenAPI JSON on Spring Boot |

## Swagger and OpenAPI

Run Spring Boot directly with `./mvnw spring-boot:run` or `.\mvnw.cmd spring-boot:run` on Windows. Open [Swagger UI](http://127.0.0.1:8080/swagger-ui/index.html) or [OpenAPI JSON](http://127.0.0.1:8080/v3/api-docs). [Windows setup](OPERATIONS.md#run-on-windows)

On the default Compose stack, Nginx forwards `/api/` and serves the React shell at the Swagger and OpenAPI paths. The Spring Boot port stays internal. To read the schema from the running backend container, use:

```sh
docker compose exec -T backend curl -fsS http://127.0.0.1:8080/v3/api-docs
```

Use `http://localhost:3000` as the base URL in the [Postman collection](../postman/VoiceGuard.postman_collection.json) when calling the proxied `/api/` routes.

## Input and outcomes

A call includes `callId`, `agentId`, an ISO-8601 `timestamp` and an ordered `transcript`. Each turn has an `AGENT` or `CUSTOMER` speaker and text. Include at least one agent turn. The current limits are 500 turns per call, 4,000 UTF-16 code units per turn, and 128 code units per ID. Unknown JSON fields, duplicate keys and invalid enum values are rejected.

`PASS` means the selected checks completed without concerns. `VIOLATION` requires a confirmed Java finding. `REVIEW_REQUIRED` means the findings are uncertain or requested semantic analysis was incomplete. These outcomes return HTTP 200. Invalid input returns an explicit `ERROR` with HTTP 400, and a Java pipeline failure returns `ERROR` with HTTP 500.

Evidence offsets are zero-based UTF-16 indices within the specified zero-based turn, with an exclusive end offset. Results can contain sensitive source text. Use synthetic data in local demos.

Trusted events are separate from transcript text. The API rejects nonempty `metadata.trustedEvents` by default. To demonstrate trusted inputs in a private local session, set `$env:VOICEGUARD_ACCEPT_TRUSTED_EVENTS = 'true'` before startup. Use event types shown in OpenAPI and a zero-based `beforeTurn` index. Events apply immediately before the indexed turn. Provide them in nondecreasing turn order with at most one event per scope and turn. A future authenticated ingestion path should establish the event producer’s identity before enabling this mode for remote traffic.

## Auditing mode and semantic status

Choose `?mode=STANDARD` or `?mode=HYBRID` on `POST /api/audit/call`, `/api/audit/batch` and `/api/audit/upload`. Omitted mode defaults to `STANDARD`. Every audit result reports `auditMode`, `semanticStatus` and, when submitting to the inference executor, `semanticTiming` in nanoseconds. Batch summaries include the mode and `semanticIncompleteCount`. A completed batch can contain calls routed to review because inference was incomplete.

## Submit a batch

```powershell
$base = 'http://127.0.0.1:8080'
$calls = Get-Content -Raw .\data\sample-calls.json | ConvertFrom-Json
$job = Invoke-RestMethod "$base/api/audit/batch" -Method Post `
    -ContentType 'application/json' -Body (ConvertTo-Json -InputObject ($calls[0..5]) -Depth 10)
Invoke-RestMethod "$base/api/audit/batch/$($job.batchId)"
Invoke-RestMethod "$base/api/audit/batch/$($job.batchId)/results?page=0&size=10"
curl.exe -f -F "file=@data/sample-upload.csv" "$base/api/audit/upload"
curl.exe -f -F "file=@data/sample-calls.json" "$base/api/audit/upload"
```

Poll status until a terminal state appears. Uploaded calls cannot author trusted events, so the full JSON sample upload rejects the four calls that carry them. Results preserve input positions and provide explicit reasons for rejections. Include an `Idempotency-Key` header to get the same batch ID when replaying the same request. The API returns HTTP 429 when active job capacity is full and HTTP 404 for an unknown batch. The latest report endpoints return HTTP 404 until the corresponding reports exist. See [data formats](../data/README.md), [resource limits](ARCHITECTURE.md), and the [Postman collection](../postman/VoiceGuard.postman_collection.json).
