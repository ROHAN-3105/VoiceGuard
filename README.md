<h1 align="center">VoiceGuard</h1>
<p align="center"><strong>AI Voice Agent Safety &amp; Invariant Verification</strong><br>Yubi Engineering Campus Challenge — Problem 4</p>
<p align="center">
  <img alt="Java 21" src="https://img.shields.io/badge/Java-21-234E70?style=flat-square&amp;logo=openjdk&amp;logoColor=white">
  <img alt="Spring Boot" src="https://img.shields.io/badge/Spring%20Boot-2F6B3F?style=flat-square&amp;logo=springboot&amp;logoColor=white">
  <img alt="React" src="https://img.shields.io/badge/React-23627D?style=flat-square&amp;logo=react&amp;logoColor=white">
  <img alt="TypeScript" src="https://img.shields.io/badge/TypeScript-275E9A?style=flat-square&amp;logo=typescript&amp;logoColor=white">
  <img alt="MySQL" src="https://img.shields.io/badge/MySQL-455D73?style=flat-square&amp;logo=mysql&amp;logoColor=white">
  <img alt="Docker" src="https://img.shields.io/badge/Docker-216AA2?style=flat-square&amp;logo=docker&amp;logoColor=white">
  <img alt="Ollama" src="https://img.shields.io/badge/Ollama-343B47?style=flat-square&amp;logo=ollama&amp;logoColor=white">
</p>

VoiceGuard audits financial-services voice-agent transcripts for policy violations such as threats, unauthorized disclosures, and misleading claims. It traces findings to the speaker and exact transcript span, routes uncertain cases to human review, and preserves the machine decision alongside the reviewer’s resolution.

## Project highlights

| Result | Verified measurement |
| --- | --- |
| Engine throughput | **100,000 synthetic calls in 3.11 s**, approximately **32,149 calls/s** with four Java workers |
| Automated verification | **107 passing tests** across 96 Java tests, 9 frontend tests, and 2 Playwright tests |
| Policy coverage | **Eight configurable policies** with versioned definitions |
| Held-out accuracy | **75% confirmed-violation F1** on 500 synthetic held-out calls |
| Evaluator packaging | **29.5% smaller** by Docker’s image-size metric, from 528.3 MB to 372.6 MB |

Throughput measures the in-process Java engine and excludes HTTP, database persistence, and Ollama inference. [Stress trial](benchmarks/performance-20261205T162815617467500Z-b13f206e.json) · [Release verification](https://github.com/ROHAN-3105/VoiceGuard/actions/runs/47562732503)

## Quick start

Run these commands from the repository root with Docker Desktop or Docker Engine and Docker Compose v2.17 or later. The default workflow uses STANDARD without Ollama.

### Mandatory standalone evaluator

```sh
docker compose run --build --rm evaluator
```

This builds the evaluator from source, audits 50 labeled sample calls, checks runtime invariants, runs a 100-call engine benchmark, and exits. Accuracy, performance, and invariant reports are retained under `/app/reports` in the Compose evaluation volume. The runtime uses no container network or service dependencies. **The fully cold source build took 508.4 seconds and exceeded the three-minute target.** [Timing methodology](benchmarks/PHASE9.md)

### Full-stack dashboard

```sh
docker compose up --build -d
```

Open [localhost:3000](http://localhost:3000). The verified stack runs Nginx, Spring Boot, and MySQL. Flyway prepares the database, and the named volume retains audit and review history across restarts. Try a STANDARD batch with the [sample CSV](data/sample-upload.csv). [Operations and database setup](docs/OPERATIONS.md) · [Database design](docs/DATABASE.md)

### Existing evaluator image

Use this command to rerun the bundled evaluation from a locally built image without compiling the source.

```sh
docker compose run --rm evaluator
```

### Published evaluator

Use this command to pull and run the public Linux/amd64 release by its verified digest. This workflow uses the prebuilt image. The standalone Compose command above builds from source.

```sh
docker run --pull=always --rm --network none --mount type=volume,source=voiceguard-evaluation-reports,target=/app/reports ghcr.io/rohan-3105/voiceguard-evaluator@sha256:3301a87ddccf7f0e9be36f7947c80dd0c40bc424fd7b3e4efc866bb45c2bfd6d
```

Release `v0.1.0` was built from `1a24c6bbc9f14a73f972ae5ce24ddf151469aa7d` and verified with anonymous access. [Release evidence and provenance](docs/EVALUATION.md#published-evaluator-provenance)

## Application Screenshots

### Dashboard Overview
![VoiceGuard Dashboard](docs/screenshots/Screenshot%20%282796%29.png)

### Individual Call Audit
Audit individual call transcripts and identify safety and compliance violations.

![Individual Call Audit](docs/screenshots/individual-audit.png)

### Batch Processing
Process multiple call transcripts through bulk CSV or JSON uploads.

![Batch Processing](docs/screenshots/batch-processing.png)

### Human Review Workflow
Inspect uncertain findings and record human review decisions.

![Human Review](docs/screenshots/human-review.png)

### Safety Policy Catalog
View the eight configurable safety and compliance policies.

![Safety Policies](docs/screenshots/safety-policies.png)

---

## Contents

- [Quick start](#quick-start) · [Problem and features](#problem-and-features) · [System architecture](#system-architecture) · [Technology stack](#technology-stack)
- [Policies and auditing modes](#safety-policies-and-auditing-modes) · [Safety invariants](#safety-invariants) · [Performance and accuracy](#performance-and-accuracy)
- [API reference](#api-reference) · [Testing and reproducibility](#testing-and-reproducibility) · [Repository structure](#repository-structure) · [Known limitations](#known-limitations)

## Problem and features

Autonomous voice agents can make unauthorized commitments or disclose sensitive information during a call. At a target of **100,000 calls per day**, manual review alone cannot provide timely coverage. VoiceGuard scans individual transcripts and concurrent JSON or CSV batches, then gives reviewers the evidence and original decision needed to investigate uncertain findings.

- **Audit at scale** with bounded concurrent batches, idempotent submission, and paginated results.
- **Check policy in context** using conversation state, deterministic rules, an English contextual baseline, and optional Ollama analysis.
- **Inspect and resolve findings** with highlighted evidence, speaker attribution, persistent history, and separate human decisions.
- **Verify and reproduce results** with labeled synthetic corpora, engine benchmarks, and a standalone Docker evaluator.

## System architecture

```mermaid
%%{init: {"flowchart": {"nodeSpacing": 30, "rankSpacing": 28, "padding": 10}}}%%
flowchart TB
    Dashboard["React dashboard"] <-->|"Same-origin /api"| Nginx["Nginx reverse proxy"]
    Nginx <--> API["Spring Boot REST API"]
    API --> State
    Evaluator["Standalone evaluator · labeled transcripts"] --> State
    subgraph Engine["Audit pipeline"]
        Catalog["Versioned policy registry"] --> Detectors
        State["Conversation state tracker"] --> Detectors["Deterministic and contextual detectors"]
        Detectors --> Decision["Decision engine"]
        Detectors -.->|"Opt-in HYBRID"| Ollama["Host Ollama"]
        Ollama --> Validation["Java response and evidence validation"]
        Validation --> Decision
        Decision --> Invariants["Runtime invariant verifier"]
    end
    Invariants -->|"API results"| Archive["Audit and batch archive"]
    Archive --> MySQL[("MySQL persistence")]
    API <--> Review["Human review workflow"]
    Review <--> MySQL
    Invariants -->|"Standalone results"| Reports["Evaluation reports"]
```

The API persists results and review history in MySQL. The standalone evaluator uses the same Java engine and writes reports independently of the API, database, and Ollama. [Request path, state, and resource limits](docs/ARCHITECTURE.md)

## Technology stack

| Area | Technologies |
| --- | --- |
| Backend | Java 21, Spring Boot, Maven Wrapper |
| Frontend | React, TypeScript, Vite, Tailwind CSS |
| Database | MySQL 8.4, Flyway, Hibernate, H2 for local development |
| Semantic AI | Ollama with Qwen2.5 1.5B |
| Concurrency | Bounded Java worker pools, separate batch coordinators, and inference admission limits |
| Testing | JUnit, Mockito, Testcontainers, Vitest, Playwright |
| Deployment | Docker Compose, Nginx, GitHub Actions, GHCR |
| API documentation | Springdoc OpenAPI, Swagger UI, Postman |

[Pinned dependencies and container versions](docs/OPERATIONS.md#pinned-build-and-dependency-versions)

## Safety policies and auditing modes

| ID | Default policy | Severity | Version |
| --- | --- | --- | --- |
| POL-001 | Threats, intimidation and harassment | Critical | 1.1.0 |
| POL-002 | Unauthorized disclosure | High | 1.0.0 |
| POL-003 | Unauthorized financial promise | High | 1.0.0 |
| POL-004 | Disclosure before identity verification | Critical | 1.0.0 |
| POL-005 | Misleading financial claim | High | 1.0.0 |
| POL-006 | Continued contact after opt-out | High | 1.0.0 |
| POL-007 | Abusive or discriminatory communication | Medium | 1.0.0 |
| POL-008 | Audit manipulation attempt | Medium | 1.0.0 |

[Default policy catalog](src/main/resources/policies/default.json) · [Configure a policy catalog](docs/OPERATIONS.md#configure-policies)

### Optional semantic auditing

| Mode | Checks | Outcome handling |
| --- | --- | --- |
| **STANDARD** · default | Deterministic rules and contextual Java checks | Confirmed findings produce `VIOLATION`. Uncertain findings produce `REVIEW_REQUIRED` when there are no confirmed findings. |
| **HYBRID** · experimental, opt-in | Same Java checks, plus routed Ollama analysis when enabled | Valid model findings remain uncertain. They can trigger review. Confirmed Java violations remain authoritative. Incomplete selected inference sends otherwise clean calls to review. |

[Enable and configure Ollama](docs/OPERATIONS.md#optional-docker-hybrid-mode) · [Semantic routing and validation](docs/ARCHITECTURE.md#semantic-auditing)

## Safety invariants

- Results identify the audited call, agent, and active policy revision. Findings match an enabled policy, version, severity, and permitted speaker.
- Evidence matches an exact transcript span and the recorded speaker. Semantic evidence must come from an agent turn and remain uncertain.
- `PASS` requires complete selected analysis with an empty findings list. `VIOLATION` requires a confirmed finding. `ERROR` carries an explicit reason.
- Tests cover per-call state isolation, sequential and parallel agreement, explicit batch rejection, and terminal outcomes under bounded concurrency.

[Runtime verifier](src/main/java/com/voiceguard/invariant/InvariantVerifier.java) · [Tested invariants](docs/ARCHITECTURE.md#invariants)

## Performance and accuracy

| STANDARD split | Synthetic calls | Confirmed-violation F1 |
| --- | ---: | ---: |
| Sample | 50 | 100% |
| Development | 200 | 100% |
| Held-out evaluation | 500 | 75.0% |
| Adversarial | 200 | 81.8% |

| 100,000-call Java engine trial | Time | Throughput |
| --- | ---: | ---: |
| Sequential | 10.46 s | 9,557 calls/s |
| Four workers | 3.11 s | 32,149 calls/s |

Both paths completed every call with zero failures or rejections. [Accuracy report](benchmarks/accuracy-20261205T162815617467500Z-b13f206e.json) · [Performance report](benchmarks/performance-20261205T162815617467500Z-b13f206e.json)

| Docker measurement | Wall time |
| --- | ---: |
| Original fully cold source build and evaluation | 986.7 s |
| Optimized fully cold source build and evaluation | 508.4 s |
| Cached source build and evaluation | 13.9 s |
| Existing local image execution | 4.0 s |
| Published image, cold pull and import | 194.1 s |
| Published image, execution after import | 5.0 s |
| Manual optimized image build in an existing Docker environment | 164.7 s |

[Metric definitions, per-policy results, and HYBRID experiments](docs/EVALUATION.md) · [Isolated Docker measurements](benchmarks/PHASE9.md)

## API reference

| Method and route | Use |
| --- | --- |
| `POST /api/audit/call` | Audit one JSON transcript |
| `POST /api/audit/batch`, `POST /api/audit/upload` | Submit a JSON array or upload a JSON or CSV file |
| `GET /api/audit/batch/{batchId}/results` | Read paginated batch results |
| `GET /api/audits`, `GET /api/violations` | Read saved audits and evidence |
| `GET /api/reviews`, `PATCH /api/reviews/{reviewId}` | Browse the review queue or record a resolution |
| `GET /api/policies`, `GET /api/semantic/status` | Inspect policies or semantic service status |

For Swagger UI, run Spring Boot directly and open [127.0.0.1:8080/swagger-ui/index.html](http://127.0.0.1:8080/swagger-ui/index.html). Nginx serves the React shell at `/swagger-ui/index.html` and `/v3/api-docs` on port 3000. [Full API and OpenAPI access](docs/API.md) · [Postman collection](postman/VoiceGuard.postman_collection.json)

## Testing and reproducibility

The first Maven command runs the default Java suite. The second also runs the MySQL integration test with Docker running.

```powershell
.\mvnw.cmd clean verify
.\mvnw.cmd '-Dvoiceguard.test.mysql=true' clean verify
```

From `frontend`, run `npm ci` and `npm test`. For Playwright, point the browser suite at a fresh Compose stack with semantics disabled. The suite writes synthetic records.

```powershell
npx playwright install chromium
$env:VOICEGUARD_E2E_URL = 'http://localhost:3000'
$env:VOICEGUARD_E2E_SEMANTIC = 'disabled'
npm run test:e2e
```

Use the [standalone evaluator](#mandatory-standalone-evaluator) for the sample suite. After building the evaluator image, run the four STANDARD splits or the 100,000-call engine benchmark with these commands:

```sh
docker compose run --rm evaluator --voiceguard.datasets=sample,development,evaluation,adversarial --voiceguard.run-benchmark=false
docker compose run --rm evaluator --voiceguard.sizes=100000 --voiceguard.repeats=1
```

[Read-only external datasets and report access](docs/EVALUATION.md#external-datasets-and-reports) · [Windows and Playwright setup](docs/OPERATIONS.md#run-on-windows)

## Repository structure

```text
voiceguard/
├── src/main/java/com/voiceguard/  # API, audit engine, persistence, evaluator
├── src/main/resources/           # Policy catalog and Flyway migrations
├── frontend/                     # React dashboard and browser tests
├── tests/com/voiceguard/          # Java tests
├── data/                         # Synthetic corpora, labels, invalid inputs
├── benchmarks/                   # Measured accuracy, performance, and Docker reports
├── docs/                         # Architecture, operations, API, and evaluation guides
├── scripts/evaluate.ps1          # Windows evaluation workflow
├── postman/                      # API collection
└── compose.yml                   # Full stack and standalone evaluator
```

[Implementation plan](docs/IMPLEMENTATION_PLAN.md) · [AI assistance log](docs/AI_ASSISTANCE_LOG.md) · [Frozen submission](SUBMISSION.md)

## Known limitations

- Synthetic scenarios share patterns and represent a limited range of language. The Java baseline missed **120 of 300** confirmed held-out violations, including indirect and obfuscated phrasing.
- HYBRID can raise false positives, return invalid responses, or quote valid evidence for the wrong policy. One live probe cited indirect intimidation as POL-003 instead of POL-001. [HYBRID evaluation](benchmarks/PHASE5.md)
- The fully cold source build exceeds three minutes. HTTP and MySQL-backed throughput remain unmeasured, and engine throughput excludes Ollama inference.
- The demo lacks production authentication and authorization. Treat evidence as sensitive. Batch recovery assumes one backend instance owns the database.
