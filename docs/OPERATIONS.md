# VoiceGuard operations

Start with the [Docker quick start](../README.md#quick-start). Commands run from the repository root unless a step changes directories.

## Docker lifecycle and batch uploads

The backend and evaluator share a pinned Maven and Java 21 toolchain and reuse downloaded Maven dependencies through a BuildKit cache. The evaluator uses a linked Java runtime on a pinned Ubuntu base. The backend uses the original pinned Temurin runtime. The frontend uses npm's checked-in lockfile with pinned Node.js and Nginx images. Compose uses MySQL 8.4.13. The image build packages the app, and the evaluator runs actual audits and invariants at container startup. Run the test suites separately as described below.

The demo works without a local `.env`. It defaults to database and user `voiceguard` and separate demonstration passwords. Use the `VOICEGUARD_MYSQL_*` variables in [.env.example](../.env.example) to configure a fresh volume. These are separate from the `MYSQL_*` variables used when running Spring Boot directly. Use the defaults only for the localhost demo. With an existing volume, MySQL uses the credentials saved at its first initialization.

In **Batch Upload**, download the sample CSV or select [data/sample-upload.csv](../data/sample-upload.csv), leave STANDARD selected, and submit. Polling and the result download use the stored batch ID. The JSON upload accepts a JSON array of calls. The [Postman collection](../postman/VoiceGuard.postman_collection.json) can also target `http://localhost:3000`.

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

## MySQL persistence and history

Default local mode uses an in-memory H2 database. Set `MYSQL_HOST`, `MYSQL_PORT`, `MYSQL_DATABASE`, `MYSQL_USER` and `MYSQL_PASSWORD` for your dedicated MySQL 8.4 database, then start with `--spring.profiles.active=mysql`. Flyway creates and validates the versioned schema. The default database name is `voiceguard`. The standalone evaluation runs independently of the application database. [Schema, MySQL setup and database tests](DATABASE.md) · [Environment template](../.env.example)

Call IDs are immutable. Repeating an equivalent call can return the same `X-Audit-Id`. Changed transcript content under an existing call ID returns HTTP 409. Each policy revision, audit mode and applicable semantic configuration has its own history. The dashboard reads persisted results. Review decisions and notes are stored separately from immutable machine findings.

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

Start the Spring Boot app on port 8080 using the instructions above. In another terminal, use Node.js 24 LTS and npm. The frontend dependencies and versions are recorded in [package-lock.json](../frontend/package-lock.json).

```powershell
cd frontend
npm ci
npm run dev
```

Open [VoiceGuard on localhost:5173](http://localhost:5173). The app opens on Dashboard. The sidebar links to Audit Call, Batch Upload, Audit History, Violations, Review Queue, Safety Policies, and Performance.

The browser uses `/api` by default. Vite proxies it to `http://127.0.0.1:8080`. To target a different backend port locally, set `VITE_BACKEND_TARGET`. Set `VITE_API_URL` only when the browser needs a different API base. Docker Compose serves the built frontend through Nginx with same-origin routing. [Frontend environment template](../frontend/.env.example) · [Vite proxy options](https://vite.dev/config/server-options#server-proxy)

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

## Pinned build and dependency versions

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

Spring Boot's pinned parent manages backend dependency and build-plugin versions. The frontend lockfile pins the npm dependency graph. [Backend image pins](../Dockerfile) · [Frontend image pins](../frontend/Dockerfile) · [MySQL image pin](../compose.yml)

## Optional Docker HYBRID mode

On Docker Desktop, VoiceGuard can use an existing host Ollama service at `host.docker.internal`. Ollama must be reachable from Docker Desktop. Restrict host access to your local and Docker Desktop interfaces. Check `ollama list` for the configured tag. If you choose to install it separately, run `ollama pull qwen2.5:1.5b`. Both default Compose commands run without downloading a model.

```powershell
$env:VOICEGUARD_SEMANTIC_ENABLED = 'true'
$env:VOICEGUARD_SEMANTIC_BASEURL = 'http://host.docker.internal:11434'
$env:VOICEGUARD_SEMANTIC_MODEL = 'qwen2.5:1.5b'
docker compose up -d --wait
Invoke-RestMethod http://localhost:3000/api/semantic/status
```

Select HYBRID for the individual audit or upload you want to test. If Ollama cannot be reached, its status is reported explicitly. Inference runs in the host Ollama process. The containers require no GPU. For the license, evidence controls and observed model limitations, see [Local Ollama setup](#install-and-exercise-locally).

## Install and exercise locally

Use [Ollama for Windows](https://docs.ollama.com/windows). Install it once, then open a new PowerShell window. If the desktop app does not start the local service, run `ollama serve` in a separate terminal.

```powershell
winget install --exact --id Ollama.Ollama
ollama --version
ollama pull qwen2.5:1.5b
ollama list
Invoke-RestMethod http://localhost:11434/api/tags
java -jar .\target\voiceguard-0.1.0.jar '--voiceguard.semantic.enabled=true'
```

The configured model is `qwen2.5:1.5b`. The Phase 5 verification used the Q4_K_M package, listed at 986 MB under Apache 2.0 terms. If distributing model artifacts separately, include the license and applicable notices and identify modifications under the license. The 3B candidate uses Qwen Research terms. This repository uses an explicit operator download and keeps weights in Ollama's cache. [Ollama package](https://ollama.com/library/qwen2.5:1.5b) · [Qwen 1.5B license](https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct) · [Qwen 3B license](https://huggingface.co/Qwen/Qwen2.5-3B-Instruct) · [Apache 2.0 terms](https://www.apache.org/licenses/LICENSE-2.0)

```powershell
$base = 'http://127.0.0.1:8080'
Invoke-RestMethod "$base/api/semantic/status"
$calls = Get-Content -Raw .\data\challenge-calls.json | ConvertFrom-Json
Invoke-RestMethod "$base/api/audit/call?mode=HYBRID" -Method Post -ContentType 'application/json' `
    -Body ($calls[0] | ConvertTo-Json -Depth 8)
```

Run another instance with `--server.port=8081 --voiceguard.semantic.enabled=true --voiceguard.semantic.base-url=http://127.0.0.1:11435` to try the Postman unavailable example with an unused Ollama port.

## Semantic settings

Set `voiceguard.semantic.<property>` as a Spring setting or pass it as `--voiceguard.semantic.<property>=<value>`. Temperature zero reduces sampling variation. Repeated model output can still vary.

| Property | Default | Purpose |
| --- | --- | --- |
| `enabled` | `false` | Permit semantic inference for explicit HYBRID requests |
| `base-url` | `http://localhost:11434` | Ollama HTTP origin. Docker Desktop can use the host address shown above. |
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

`SELECTIVE` routes calls with any uncertain Java finding, at least four turns, or an agent turn containing one of the [configured risk terms](../src/main/java/com/voiceguard/semantic/SemanticRoutingStrategy.java). This includes some Java passes. Skipped calls report `NOT_SELECTED`. The context guard checks the full serialized prompt against a conservative UTF-8 byte estimate with a template reserve and returns `INPUT_LIMIT_EXCEEDED` when the request does not fit. See [the response validation and execution details](ARCHITECTURE.md#semantic-auditing).

## Configure policies

Policies are loaded at startup from [the default catalog](../src/main/resources/policies/default.json). To use another catalog, set `VOICEGUARD_POLICIES` to a Spring resource location such as `file:C:/path/policies.json` and restart. Definitions include enabled status, severity, version and detection patterns. The sample policies are VoiceGuard demonstration policies.
