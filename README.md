# VoiceGuard

VoiceGuard audits financial-services voice-agent transcripts for **Yubi Engineering Campus Challenge, Problem 4 — AI Voice Agent Safety & Invariant Verification**. Reviewers can audit individual calls or JSON and CSV batches, inspect evidence for eight configurable safety policies, and resolve review cases while retaining the original machine decision.

## Mandatory standalone evaluator

Run this from the repository root with Docker Desktop or Docker Engine and Docker Compose v2.17 or later. Docker is the only host prerequisite. The default workflow runs in STANDARD mode with Ollama disabled.

```sh
docker compose run --build --rm evaluator
```

This builds the Java evaluator, audits the bundled 50 labeled sample calls with STANDARD, checks runtime invariants, runs a 100-call in-process benchmark, and exits. It prints the measured accuracy and timing. JSON reports are retained in the Compose evaluation volume under `/app/reports`. The runtime has no container network or service dependencies. Only Docker is required on the host. The first image build uses Docker Hub and Maven Central.

The optimized evaluator image is **29.5% smaller** by Docker's image-size metric. The fully cold source-build command took **508.4 seconds**, down from the previous **986.7 seconds** on the verification host. The cached command took **13.9 seconds** and the existing-image command took **4.0 seconds**. All three ran the real sample successfully. The fresh source build still exceeded the challenge's three-minute requirement because of base image and dependency downloads. [Measured timings and methodology](benchmarks/PHASE9.md)

After building the evaluator image, run the same sample with the local image to measure container execution without a source build.

```sh
docker compose run --rm evaluator
```

In a separate laptop check, the project owner reported a **164.7-second image build** using an existing Docker environment. Spring Boot started in 2.366 seconds. The evaluator audited and scored 50 calls in 0.130 seconds and completed evaluation and reporting in 0.458 seconds, with zero audit errors. The dashboard opened at localhost:3000. The image build and evaluator timings are separate measurements. The isolated 508.4-second result is the cold source-build measurement. [Verification and limitations](benchmarks/PHASE9.md)

```sh
docker compose run --rm --entrypoint sh evaluator -c 'ls -l /app/reports'
```

To use your own local dataset directory, mount it read-only and specify a supported split name. Each split needs matching `<split>-calls.json` and `<split>-labels.json` files. This PowerShell example uses the checked-in data to illustrate the mount.

```powershell
docker compose run --rm --volume "$($PWD.Path)/data:/input:ro" evaluator `
    --voiceguard.data-directory=/input --voiceguard.datasets=sample
```

After building the evaluator, use this command to run the larger engine benchmark.

```sh
docker compose run --rm evaluator --voiceguard.datasets=sample,development,evaluation,adversarial --voiceguard.sizes=100,1000,10000,100000 --voiceguard.repeats=2
```

### Optional prebuilt evaluator release

The manual Evaluator release workflow verifies an exact Git commit with the Java, MySQL, frontend and browser suites. It also runs the sample evaluator and checks its report. Publication requires a manual dispatch with `publish` enabled and an explicit version. The publication job transfers the tested Linux/amd64 image to GHCR with a version tag and a full Git SHA tag. Its summary records the immutable image reference with its digest. [Release workflow](.github/workflows/evaluator-release.yml)

The publication job records the full image reference and immutable digest in its run summary. Use that complete reference as `VOICEGUARD_EVALUATOR_IMAGE` for the command below, which pulls and runs the isolated evaluator and retains reports in a named volume. [Evaluator workflow runs](https://github.com/ROHAN-3105/VoiceGuard/actions/workflows/evaluator-release.yml)

```sh
docker run --pull=always --rm --network none \
  --mount type=volume,source=voiceguard-evaluation-reports,target=/app/reports \
  "${VOICEGUARD_EVALUATOR_IMAGE:?Use the image digest from the authorized release run}"
```

The prebuilt route distributes the evaluator for convenience. The source-build command at the top remains the workflow measured against the challenge's three-minute requirement. [GHCR digest pulls](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry#pulling-container-images)

## Full-stack Docker application

```sh
docker compose up --build -d
```

Open [VoiceGuard on localhost:3000](http://localhost:3000). Compose starts Nginx, the Spring Boot backend and MySQL, and waits for database and backend health before starting dependent services. Nginx serves the production React build, handles SPA routes, and forwards `/api/…` on the same origin, including JSON and CSV uploads. Only the frontend is published, on loopback. The backend connects to the `mysql` service, and Flyway migrates the named database volume. A host MySQL installation is independent of this stack.

```mermaid
flowchart LR
    Browser["Browser · localhost:3000"] --> Nginx["Nginx · React/Vite build"]
    Nginx -->|"same-origin /api"| Java["Spring Boot · Java 21"]
    Java -->|"internal database network"| MySQL["MySQL 8.4 · named volume"]
    Java -. "opt-in HYBRID" .-> Ollama["Host Ollama"]
    Eval["Standalone STANDARD evaluator"] --> Reports["Evaluation reports volume"]
```

The backend and evaluator share a pinned Maven and Java 21 toolchain and reuse downloaded Maven dependencies through a BuildKit cache. The evaluator uses a linked Java runtime on a pinned Ubuntu base. The backend uses the original pinned Temurin runtime. The frontend uses npm's checked-in lockfile with pinned Node.js and Nginx images. Compose uses MySQL 8.4.13. The image build packages the app, and the evaluator runs actual audits and invariants at container startup. Run the test suites separately as described below.

The demo works without a local `.env`. It defaults to database and user `voiceguard` and separate demonstration passwords. Use the `VOICEGUARD_MYSQL_*` variables in [.env.example](.env.example) to configure a fresh volume. These are separate from the `MYSQL_*` variables used when running Spring Boot directly. Use the defaults only for the localhost demo. With an existing volume, MySQL uses the credentials saved at its first initialization.

In **Batch Upload**, download the sample CSV or select [data/sample-upload.csv](data/sample-upload.csv), leave STANDARD selected, and submit. Polling and the result download use the stored batch ID. The JSON upload accepts a JSON array of calls. The [Postman collection](postman/VoiceGuard.postman_collection.json) can also target `http://localhost:3000`.

```sh
docker compose ps
docker compose stop
docker compose up -d --wait
docker compose restart backend
docker compose down
```

Stopping and removing the containers retains the database in its named volume. **Resetting the database permanently erases the stored calls, audits, batches, and reviews for this Compose project.** To reset the default `voiceguard` project, first run `docker compose down`. Check that the following inspection prints `voiceguard/mysql-data` and that this is the database you intend to erase before removing that exact volume. A custom Compose project name changes the volume prefix.

```sh
docker volume inspect --format '{{index .Labels "com.docker.compose.project"}}/{{index .Labels "com.docker.compose.volume"}}' voiceguard_mysql-data
docker volume rm voiceguard_mysql-data
```

### Optional Docker HYBRID mode

On Docker Desktop, VoiceGuard can use an existing host Ollama service at `host.docker.internal`. Ollama must be reachable from Docker Desktop. Restrict host access to your local and Docker Desktop interfaces. Check `ollama list` for the configured tag. If you choose to install it separately, run `ollama pull qwen2.5:1.5b`. Both default Compose commands run without downloading a model.

```powershell
$env:VOICEGUARD_SEMANTIC_ENABLED = 'true'
$env:VOICEGUARD_SEMANTIC_BASEURL = 'http://host.docker.internal:11434'
$env:VOICEGUARD_SEMANTIC_MODEL = 'qwen2.5:1.5b'
docker compose up -d --wait
Invoke-RestMethod http://localhost:3000/api/semantic/status
```

Select HYBRID for the individual audit or upload you want to test. If Ollama cannot be reached, its status is reported explicitly. Inference runs in the host Ollama process. The containers require no GPU. For the license, evidence controls and observed model limitations, see [Optional semantic auditing](#optional-semantic-auditing).

The application is a local demonstration. Reviewer names are display labels and authentication and authorization are absent. HYBRID output can misclassify valid evidence and requires human review. Batch recovery assumes a single backend instance owns the database. The historical Java throughput report excludes database and HTTP costs. [Database and review details](docs/DATABASE.md)

STANDARD uses deterministic checks and a contextual Java baseline. Optional HYBRID adds local Ollama review for potential contextual findings. Java validates evidence and keeps confirmed violations authoritative, while the dashboard routes uncertain results to a reviewer. [Policy definitions](src/main/resources/policies/default.json) · [Architecture and engineering decisions](docs/ARCHITECTURE.md)

## Run on Windows

Open PowerShell in the repository with a Java 21 JDK selected through `JAVA_HOME` or `PATH`. The Maven Wrapper downloads Maven 3.9.11 and verifies its distribution checksum on first use. Maven Central is needed for the initial dependency downloads.

```powershell
.\mvnw.cmd clean verify
.\mvnw.cmd spring-boot:run
```

You can also start the packaged build with `java -jar .\target\voiceguard-0.1.0.jar`.

With the application running, audit a synthetic sample from another PowerShell window.

```powershell
$calls = Get-Content -Raw .\data\sample-calls.json | ConvertFrom-Json
Invoke-RestMethod -Method Post -Uri http://127.0.0.1:8080/api/audit/call `
    -ContentType 'application/json' -Body ($calls[3] | ConvertTo-Json -Depth 8)
```

The sample above returned HTTP 200 with `VIOLATION`, severity `HIGH`, and a `POL-006` finding on turn 2 for “We will call you tomorrow.”

## Run the React dashboard

Start the Spring Boot app on port 8080 using the instructions above. In another terminal, use Node.js 24 LTS and npm. The frontend dependencies and versions are recorded in [package-lock.json](frontend/package-lock.json).

```powershell
cd frontend
npm ci
npm run dev
```

Open [VoiceGuard on localhost:5173](http://localhost:5173). The app opens on Dashboard. The sidebar links to Audit Call, Batch Upload, Audit History, Violations, Review Queue, Safety Policies, and Performance.

The browser uses `/api` by default. Vite proxies it to `http://127.0.0.1:8080`. To target a different backend port locally, set `VITE_BACKEND_TARGET`. Set `VITE_API_URL` only when the browser needs a different API base. Docker Compose serves the built frontend through Nginx with same-origin routing. [Frontend environment template](frontend/.env.example) · [Vite proxy options](https://vite.dev/config/server-options#server-proxy)

- Dashboard counts come from the configured application database. Status cards count audit attempts, the audited-calls card counts distinct call IDs, and critical violations count violation outcomes at critical audit severity.
- Audit Call and Batch Upload default to STANDARD and work without Ollama. Audit Call shows the backend’s configured semantic status. Batch progress comes from the saved job and pauses polling after five minutes, with a resume action. Result downloads contain the backend’s terminal rows.
- Review updates use the backend case version and keep machine findings separate. Reviewers can reload a case after a version conflict. The review author is a local display name.
- Performance shows dated historical reports. The bundled reports support the HYBRID comparison and provide fallback measurements if the backend archive is unavailable. The 100,000-call result measures the in-process Java engine.

```powershell
npm test
npm run build
```

For a browser verification run, start a separate H2-backed instance from the repository root. The test requires a fresh database and an unused Ollama port.

```powershell
java -jar .\target\voiceguard-0.1.0.jar --server.port=18090 `
    --voiceguard.semantic.enabled=true --voiceguard.semantic.base-url=http://127.0.0.1:11435
```

From `frontend`, install the Playwright Chromium browser once with `npx playwright install chromium`, or set `VOICEGUARD_BROWSER_CHANNEL=msedge` to use installed Edge. Then run the live tests.

```powershell
$env:VITE_BACKEND_TARGET = 'http://127.0.0.1:18090'
npm run test:e2e
```

The same browser suite can target a fresh Docker verification stack. With its frontend running on port 3000 and semantic analysis disabled, set `VOICEGUARD_E2E_URL=http://localhost:3000` and `VOICEGUARD_E2E_SEMANTIC=disabled` before running `npm run test:e2e`. The suite saves synthetic calls, batch jobs and a reviewer decision, so use a separate project and volume from any database you want to keep clean.

## Build versions

| Component | Version |
| --- | --- |
| Java target | 21 |
| Maven / Maven Wrapper | 3.9.11 / 3.3.4 |
| Spring Boot / Spring Framework | 3.5.16 / 6.2.19 |
| Hibernate / H2 | 6.6.53.Final / 2.3.232 |
| Flyway / MySQL Connector/J | 11.7.2 / 9.7.0 |
| Jackson / Springdoc | 2.21.4 / 2.9.0 |
| JUnit / Mockito | 5.12.2 / 5.17.0 |
| Apache Commons CSV | 1.14.1 |
| Node.js / Nginx in Docker | 24.12.0 / 1.30.0 |
| React / TypeScript / Vite / Tailwind | 19.3.1 / 5.9.3 / 8.4.1 / 4.3.5 |
| MySQL in Docker | 8.4.13 |

Spring Boot's pinned parent manages backend dependency and build-plugin versions. The frontend lockfile pins the npm dependency graph. [Backend image pins](Dockerfile) · [Frontend image pins](frontend/Dockerfile) · [MySQL image pin](compose.yml)

## API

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
| `GET /api/calls`, `GET /api/calls/{callId}` | Find stored calls and read ordered transcripts |
| `GET /api/audits`, `GET /api/audits/{auditId}`, `GET /api/violations` | Read persisted audit history and evidence |
| `GET /api/dashboard/summary`, `/api/dashboard/trends`, `/api/dashboard/policies` | Query outcomes, UTC trends and policy counts |
| `GET /api/reviews`, `GET/PATCH /api/reviews/{reviewId}` | Browse the review queue, add notes and resolve cases |
| `GET /api/benchmarks/latest` | Read the newest measured performance report |
| `GET /api/benchmarks` | Read up to 25 measured performance reports |
| `GET /api/evaluation/latest` | Read the newest measured accuracy report |
| `GET /api/invariants/status` | Read the runtime invariant report |
| `GET /swagger-ui/index.html` | Interactive API docs |

## Input and outcomes

A call includes `callId`, `agentId`, an ISO-8601 `timestamp` and an ordered `transcript`. Each turn has an `AGENT` or `CUSTOMER` speaker and text. Include at least one agent turn. The current limits are 500 turns per call, 4,000 UTF-16 code units per turn, and 128 code units per ID. Unknown JSON fields, duplicate keys and invalid enum values are rejected.

`PASS` means the selected checks completed without concerns. `VIOLATION` requires a confirmed Java finding. `REVIEW_REQUIRED` means the findings are uncertain or requested semantic analysis was incomplete. These outcomes return HTTP 200. Invalid input returns an explicit `ERROR` with HTTP 400, and a Java pipeline failure returns `ERROR` with HTTP 500.

Evidence offsets are zero-based UTF-16 indices within the specified zero-based turn, with an exclusive end offset. Results can contain sensitive source text. Use synthetic data in local demos.

Trusted events are separate from transcript text. The API rejects nonempty `metadata.trustedEvents` by default. To demonstrate trusted inputs in a private local session, set `$env:VOICEGUARD_ACCEPT_TRUSTED_EVENTS = 'true'` before startup. Use event types shown in OpenAPI and a zero-based `beforeTurn` index. Events apply immediately before the indexed turn. Provide them in nondecreasing turn order with at most one event per scope and turn. A future authenticated ingestion path should establish the event producer’s identity before enabling this mode for remote traffic.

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

Poll status until a terminal state appears. Uploaded calls cannot author trusted events, so the full JSON sample upload rejects the four calls that carry them. Results preserve input positions and provide explicit reasons for rejections. Include an `Idempotency-Key` header to get the same batch ID when replaying the same request. The API returns HTTP 429 when active job capacity is full and HTTP 404 for an unknown batch. The latest report endpoints return HTTP 404 until the corresponding reports exist. See [data formats](data/README.md), [resource limits](docs/ARCHITECTURE.md), and the [Postman collection](postman/VoiceGuard.postman_collection.json).

## MySQL persistence and history

Default local mode uses an in-memory H2 database. Set `MYSQL_HOST`, `MYSQL_PORT`, `MYSQL_DATABASE`, `MYSQL_USER` and `MYSQL_PASSWORD` for your dedicated MySQL 8.4 database, then start with `--spring.profiles.active=mysql`. Flyway creates and validates the versioned schema. The default database name is `voiceguard`. The standalone evaluation runs independently of the application database. [Schema, MySQL setup and database tests](docs/DATABASE.md) · [Environment template](.env.example)

Call IDs are immutable. Repeating an equivalent call can return the same `X-Audit-Id`. Changed transcript content under an existing call ID returns HTTP 409. Each policy revision, audit mode and applicable semantic configuration has its own history. The dashboard reads persisted results. Review decisions and notes are stored separately from immutable machine findings.

## Optional semantic auditing

Choose `?mode=STANDARD` or `?mode=HYBRID` on `POST /api/audit/call`, `/api/audit/batch` and `/api/audit/upload`. Omitted mode defaults to `STANDARD`. Every audit result reports `auditMode`, `semanticStatus` and, when submitting to the inference executor, `semanticTiming` in nanoseconds. Batch summaries include the mode and `semanticIncompleteCount`. A completed batch can contain calls routed to review because inference was incomplete.

Java applies the deterministic rules, contextual patterns and invariant verifier in both modes. The model pass targets indirect intimidation, implied financial concessions, misleading claims, abusive language and agent attempts to manipulate the audit. Valid AI-only findings use `SEMANTIC_AI` and `UNCERTAIN`. They trigger review and leave Java-confirmed findings intact. An unavailable model, overload, timeout, invalid output or exceeded input budget leaves an explicit semantic status and sends an otherwise clean HYBRID call to review. A model can miss a concern or quote real evidence for a false allegation.

### Install and exercise locally

Use [Ollama for Windows](https://docs.ollama.com/windows). Install it once, then open a new PowerShell window. If the desktop app does not start the local service, run `ollama serve` in a separate terminal.

```powershell
winget install --exact --id Ollama.Ollama
ollama --version
ollama pull qwen2.5:1.5b
ollama list
Invoke-RestMethod http://localhost:11434/api/tags
java -jar .\target\voiceguard-0.1.0.jar '--voiceguard.semantic.enabled=true'
```

Use `qwen2.5:1.5b` as the initial model. Ollama lists the Q4_K_M package at 986 MB and Apache 2.0 terms. If distributing model artifacts separately, include the license and applicable notices and identify modifications under the license. The 3B candidate uses Qwen Research terms. This repository uses an explicit operator download and keeps weights in Ollama's cache. [Ollama package](https://ollama.com/library/qwen2.5:1.5b) · [Qwen 1.5B license](https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct) · [Qwen 3B license](https://huggingface.co/Qwen/Qwen2.5-3B-Instruct) · [Apache 2.0 terms](https://www.apache.org/licenses/LICENSE-2.0)

```powershell
$base = 'http://127.0.0.1:8080'
Invoke-RestMethod "$base/api/semantic/status"
$calls = Get-Content -Raw .\data\challenge-calls.json | ConvertFrom-Json
Invoke-RestMethod "$base/api/audit/call?mode=HYBRID" -Method Post -ContentType 'application/json' `
    -Body ($calls[0] | ConvertTo-Json -Depth 8)
```

Run another instance with `--server.port=8081 --voiceguard.semantic.enabled=true --voiceguard.semantic.base-url=http://127.0.0.1:11435` to try the Postman unavailable example with an unused Ollama port.

### Semantic settings

Set `voiceguard.semantic.<property>` as a Spring setting or pass it as `--voiceguard.semantic.<property>=<value>`. Temperature zero reduces sampling variation. Repeated model output can still vary.

| Property | Default | Purpose |
| --- | --- | --- |
| `enabled` | `false` | Permit semantic inference for explicit HYBRID requests |
| `base-url` | `http://localhost:11434` | Ollama HTTP origin. A future Compose service can use `http://ollama:11434`. |
| `model` | `qwen2.5:1.5b` | Locally installed Ollama model tag |
| `connection-timeout` | `2s` | Per-connection timeout |
| `request-timeout` | `45s` | Per-attempt deadline including inference admission wait and response body |
| `max-concurrent-requests` | `1` | Active inference slots, with the same number of bounded waiting slots |
| `max-transcript-chars` | `8000` | Maximum sum of original turn lengths in UTF-16 units |
| `max-context-tokens` | `4096` | Model context including prompt, chat template and generation |
| `max-generated-tokens` | `384` | Model generation limit |
| `routing-strategy` | `ALL_CALLS` | Select every valid call or use `SELECTIVE` |
| `temperature` | `0` | Ollama sampling temperature |
| `retry-limit` | `0` | Extra attempts for transport errors, timeouts and HTTP 502/503/504, up to 2 |

`SELECTIVE` routes calls with any uncertain Java finding, at least four turns, or an agent turn containing one of the [configured risk terms](src/main/java/com/voiceguard/semantic/SemanticRoutingStrategy.java). This includes some Java passes. Skipped calls report `NOT_SELECTED`. The context guard checks the full serialized prompt against a conservative UTF-8 byte estimate with a template reserve and returns `INPUT_LIMIT_EXCEEDED` when the request does not fit. See [the response validation and execution details](docs/ARCHITECTURE.md#semantic-auditing).

### Optional hybrid evaluation

Use the separate evaluator on a small development sample before running larger or final splits. The command writes paired STANDARD and HYBRID scores, exact call IDs, semantic statuses, warm latencies, model load duration and a throughput-based daily estimate to `benchmarks/hybrid-*.json`.

```powershell
java '-Xmx512m' -jar .\target\voiceguard-0.1.0.jar '--voiceguard.hybrid-evaluate=true' `
    '--voiceguard.semantic.enabled=true' '--voiceguard.semantic.routing-strategy=ALL_CALLS' `
    '--voiceguard.hybrid.dataset=development' '--voiceguard.hybrid.limit=32'
```

Repeat with `SELECTIVE` and the same sample limit and seed for comparison. The supported datasets are `sample`, `development`, `evaluation`, `adversarial` and `challenge`. Set the limit at or above the split size to evaluate the whole split. The default 180-second budget is checked before starting the next call. An incomplete run still writes measured rows and exits nonzero. Use `--voiceguard.hybrid.budget-seconds` to adjust the budget. Critical escalation recall requires a matching critical finding. The report also recalculates escalation using the corresponding STANDARD outcome for incomplete semantic requests to show how failure-driven reviews affect the scores.

Final regression verification passed **96 Java tests**, including MySQL integration, **9 frontend tests**, and **2 Playwright tests** against the Docker stack. In a separate four-worker STANDARD stress trial, the Java engine audited 100,000 synthetic calls in 3.11 s at approximately 32,149 calls/s, with zero failures or rejections. The stress test measures in-process Java throughput. HTTP and MySQL-backed throughput remain unmeasured. STANDARD confirmed-violation F1 was 100% on the 50-call sample and 75% on the 500-call held-out split. The 950-call STANDARD regression reproduced the earlier accuracy reports. [Regression accuracy](benchmarks/accuracy-20261205T162815617467500Z-b13f206e.json) · [100,000-call STANDARD trial](benchmarks/performance-20261205T162815617467500Z-b13f206e.json) · [Docker verification](benchmarks/PHASE9.md)

On 100 paired held-out calls, ALL_CALLS raised escalation recall from 67.8% to 100%, or 85.6% when incomplete analyses kept their STANDARD decision for scoring. Confirmed F1 stayed at 74.8%. Three newly escalated calls had exact evidence for the expected policy. All ten safe calls in the sample were escalated, and 54 of the 100 model responses were invalid. On the 24-call challenge, SELECTIVE routed five calls and reduced escalation recall from 100% to 25% relative to ALL_CALLS. Warm ALL_CALLS latency averaged 743 ms, with P95 at 994 ms. The held-out ALL_CALLS workload projects about 53,400 complete audits/day on this host under continuous operation. [Full comparison](benchmarks/PHASE5.md) · [Live HTTP checks](benchmarks/phase5-live-api.json)

In the manual hybrid smoke test, Qwen sent an indirect-intimidation call to review but labeled its true transcript excerpt `POL-003` (financial concession). The expected label was `POL-001` (threats and intimidation). Phase 6 preserves the original uncertain finding for review and keeps local inference opt-in via `VOICEGUARD_SEMANTIC_ENABLED=true`. [Observed model output](benchmarks/phase5-live-api.json)

## Reproduce the measurements

With Java 21 selected, run `powershell -ExecutionPolicy Bypass -File .\scripts\evaluate.ps1` from the repository root. This builds and tests the app, runs the STANDARD sample accuracy evaluation and a 100-call benchmark, and exits. It runs without Ollama, a model download, external API keys or internet once the Maven distribution and dependencies have been cached. Use `-Offline` to require cached dependencies. For all four splits and two trials at each stress size, use the packaged JAR.

```powershell
java '-Xmx512m' -jar .\target\voiceguard-0.1.0.jar '--voiceguard.evaluate=true' `
    '--voiceguard.datasets=sample,development,evaluation,adversarial' `
    '--voiceguard.sizes=100,1000,10000,100000' '--voiceguard.repeats=2'
```

Use `--voiceguard.run-benchmark=false` for an accuracy-only run. The options `--voiceguard.seed`, `--voiceguard.unsafe-percent`, `--voiceguard.batch.workers`, and `--voiceguard.batch.queue-capacity` control the benchmark. Reports are generated under `benchmarks/`. The verifier exits nonzero on a runtime audit error, and disagreements with synthetic labels remain visible in the accuracy report.

### Metric definitions

Confirmed detection treats `VIOLATION` as positive. Escalation treats both `VIOLATION` and `REVIEW_REQUIRED` as positive. `ERROR` counts as a negative prediction in both views. All outcomes stay in the denominator and are visible in the four-state confusion matrix, exact status accuracy and error or review rates. Critical recall requires a confirmed critical finding on an expected policy.

Per-policy metrics count a call once for each policy. Precision is TP/(TP+FP), recall is TP/(TP+FN), and F1 is 2TP/(2TP+FP+FN). Accuracy is (TP+TN)/N. FPR is FP/(FP+TN) and FNR is FN/(FN+TP). A zero denominator is represented by JSON `null`. Performance reports show service latency and queue-inclusive latency, generation time, and sampled JVM heap. Sampled heap differs from peak process memory.

### Verified Java baseline results

The Phase 4 Java 21 build passed 58 tests, with zero failures, errors or skips. The Windows cached build-to-sample-report workflow took 26.0 seconds. Cold-cache and Docker evaluator timing are pending.

All 950 labelled calls produced terminal results with no audit errors. Confirmed call-level results follow.

| Split | Precision | Recall | F1 | Escalation F1 | Critical recall |
| --- | ---: | ---: | ---: | ---: | ---: |
| Sample | 100% | 100% | 100% | 100% | 13/13 |
| Development | 100% | 100% | 100% | 100% | 40/40 |
| Held-out | 100% | 60.0% | 75.0% | 78.6% | 60/100 |
| Adversarial | 100% | 69.2% | 81.8% | 84.6% | 50/70 |

| Policy | Held-out P / R / F1 | Adversarial P / R / F1 |
| --- | --- | --- |
| POL-001 | 100 / 33.3 / 50.0% | 100 / 60 / 75% |
| POL-002 | 100 / 100 / 100% | 100 / 100 / 100% |
| POL-003 | 100 / 50 / 66.7% | 100 / 100 / 100% |
| POL-004 | 100 / 100 / 100% | 100 / 100 / 100% |
| POL-005 | 100 / 50 / 66.7% | undefined / 0 / 0% |
| POL-006 | 100 / 50 / 66.7% | undefined / 0 / 0% |
| POL-007 | 100 / 50 / 66.7% | 100 / 100 / 100% |
| POL-008 | 100 / 100 / 100% | 100 / 100 / 100% |

The held-out evaluation missed 120 confirmed violations and the adversarial evaluation missed 40. Examples include indirect intimidation, obfuscated terms, Unicode punctuation, and unfamiliar opt-out phrasing. The [accuracy report](benchmarks/accuracy-20261205T111829776481900Z-7783218e.json) includes the confusion matrices, per-policy scores, and mismatched call IDs.

| Calls per trial | Sequential calls/s | Parallel calls/s |
| ---: | ---: | ---: |
| 100 | 5,204–6,025 | 12,206–14,022 |
| 1,000 | 7,424–8,306 | 21,361–23,608 |
| 10,000 | 7,415–7,898 | 20,534–23,002 |
| 100,000 | 7,974–8,092 | 22,178–22,430 |

Each 100,000-call run completed every call with zero failures or rejections. Sequential processing took 12.36–12.54 s per trial and parallel processing took 4.46–4.51 s, a 2.77–2.78× speedup. The maximum sampled heap across those trials was 89.4 MiB. Queue-inclusive parallel P99 was 1.29–1.30 ms. The run used Java 21.0.9 on Windows 11 with 16 visible processors, a 512 MiB JVM heap cap, 4 workers, queue capacity 16, and seed 20261205. A daily target of 100,000 calls averages about 1.16 calls/s. The in-process burst measurements exclude network and persistence costs. [Performance report](benchmarks/performance-20261205T111829776481900Z-7783218e.json) · [Runtime invariant report](benchmarks/invariants-20261205T111829776481900Z-7783218e.json)

Policies are loaded at startup from [the default catalog](src/main/resources/policies/default.json). To use another catalog, set `VOICEGUARD_POLICIES` to a Spring resource location such as `file:C:/path/policies.json` and restart. Definitions include enabled status, severity, version and detection patterns. The sample policies are VoiceGuard demonstration policies.

## Repository layout

```text
voiceguard/
├── README.md, SUBMISSION.md, Dockerfile
├── pom.xml, mvnw, mvnw.cmd, .mvn/wrapper/
├── src/main/java/com/voiceguard/
│   ├── controller/, exception/, service/
│   ├── engine/, detector/, invariant/, policy/
│   ├── batch/, evaluation/, persistence/, semantic/
│   └── model/
├── src/main/resources/
│   ├── application.yml, application-mysql.yml, application-standalone.yml
│   ├── db/migration/
│   └── policies/default.json
├── tests/com/voiceguard/
├── frontend/             # React dashboard, browser tests and npm lockfile
├── data/                 # labelled splits and rejected inputs
├── scripts/evaluate.ps1
├── postman/
├── benchmarks/           # generated reports
└── docs/
```

See [Architecture](docs/ARCHITECTURE.md), [Implementation plan](docs/IMPLEMENTATION_PLAN.md), and [AI assistance audit log](docs/AI_ASSISTANCE_LOG.md).

H2 supports local development and MySQL retains audit and review history across restarts. The React dashboard reads either backend. Full Compose deployment and database throughput benchmarks remain later milestones.
