# Phase 8 Docker verification

Measured on 6 December 2026 in India, using Windows 11, Docker Desktop, Docker Engine 29.9.3 and Compose 5.7.0. The containers ran Linux/amd64. Verification used separate Compose projects and a dedicated BuildKit builder.

## Mandatory evaluator

The measured command was `docker compose run --build --rm evaluator`. Targeting the evaluator activates its profile directly. Its service has no dependencies and its runtime network mode is `none`. It runs the existing Java evaluator in STANDARD mode with the bundled sample calls and labels.

| Measurement | Time | Evidence and scope |
| --- | ---: | --- |
| Dedicated BuildKit provisioning | 105.4 s | Separate setup step, including its own image pull. Excluded from the command timings below. |
| Cold Java builder base image | 427.4 s | BuildKit pull and extraction step. The largest JDK layer transferred 157.84 MB. Runtime base download overlapped this step. |
| Cold Maven dependency resolution | 526.1 s | The separate `dependency:go-offline` layer started with an empty Maven repository. |
| Packaging from the resolved dependency layer | 10.7 s | Java compilation and Spring Boot packaging. The full test suites ran separately. |
| Cold evaluator command | **986.7 s** | Time from invoking Compose to exit, with an empty builder cache. Exit 0. |
| Cached evaluator command | **15.3 s** | Same command with the builder and Maven layers cached. Exit 0. |
| Existing-image evaluator with read-only input mount | 7.0 s | No build. Read `sample` from `/input`, wrote reports to the evaluation volume, and exited 0. |
| Spring Boot startup | 1.85 s cold / 1.92 s cached | Reported by Spring Boot inside the container. |
| Sample audit and scoring | 0.098 s cold / 0.130 s cached | Existing engine executes the 50 sample calls and computes accuracy. |
| Evaluation and report generation | 0.371 s cold / 0.411 s cached | Includes the 100-call benchmark and JSON report writes after startup. |

The **180-second requirement was met with a warm cache and missed in the genuine cold run**. The cold build was still downloading the JDK layer when it crossed 180 seconds, before the independent frontend build started. Frontend package transfer overlapped the latter part of the cold run. Image pulls and Maven downloads dominated wall time.

Both evaluator runs reported **50 calls, confirmed precision 100%, recall 100%, F1 100%, escalation F1 100%, five review outcomes and zero errors**. The benchmark generated 100 calls and reported about 15,606 parallel calls/s cold and 12,689 parallel calls/s cached. These figures measure the in-process Java engine.

The persisted reports recorded `VERIFIED`, 50 evaluated calls, zero evaluation errors and zero benchmark errors. The mounted-input invocation and report inspection succeeded as UID and GID `65532`. An unsupported split returned exit 1. Compose showed no remaining service containers in the standalone project.

## Stack and regression checks

| Check | Observed result |
| --- | --- |
| Compose validation | Configuration validated. The default service set contains MySQL, backend and frontend. The evaluation profile adds the evaluator. |
| Java 21.0.9 Maven `clean verify` | 96 tests passed with zero failures, errors or skips, including the MySQL 8.4.13 Testcontainers integration. |
| Frontend | Nine Vitest tests passed. A clean Windows `npm ci` installed 165 packages from the local npm cache. The production build succeeded both on the host and in the pinned Node image. |
| Container health and networking | MySQL, Spring Boot and Nginx were healthy. Only Nginx published a host port, on `127.0.0.1:3000`. The backend ran as UID/GID `65532` with a writable report directory. |
| Database migration | Flyway applied V1 to the fresh MySQL database. |
| Production browser checks | Two Playwright tests passed in Edge in 10.0 seconds. They covered empty and populated dashboard statistics, a safe STANDARD audit, a critical POL-001 audit and highlighted evidence, disabled HYBRID sending a call to review, CSV/JSON uploads, batch result download, history and filtering, review resolution, policies, benchmark views, direct route refresh, and mobile layout. |
| Persistence | The dashboard still showed four passes, two violations and one review-required audit after both MySQL and the backend restarted. The CSV audit retained POL-001 and the resolved case retained `NO_VIOLATION` and its `REVIEW_REQUIRED` machine outcome. |
| Same-origin HTTP | The frontend, Nginx health route, and 18 API routes returned HTTP 200. These included application health, semantic status, policies, dashboard, saved calls, audits, violations, review history, benchmarks, evaluation and invariants. An unknown API route returned JSON HTTP 404. A request during the deliberate backend shutdown returned HTTP 504. The API recovered once the backend was healthy. |
| Raw JSON batch | `POST /api/audit/batch?mode=STANDARD` returned HTTP 202. Polling reached 100 percent, and the paged results returned the submitted call as `PASS`. |

The final Compose build and wait took 21.6 seconds with MySQL and Java already running, pinned images and Java layers cached, and a seeded public npm archive cache. This measures the final frontend build and healthy startup in the existing verification project. The first frontend build spent 840.6 seconds before failing on a Playwright archive download. The production image now installs only app and build dependencies. Two pinned optional packages keep Tailwind's WASM fallback entries resolvable by `npm ci`. [Related upstream npm lockfile failure](https://github.com/tailwindlabs/tailwindcss/issues/20324)

## Live HYBRID check

The backend reached the installed host Ollama over `host.docker.internal`. After recreating only the backend with semantics enabled, `/api/semantic/status` through the same Nginx origin reported both Ollama and `qwen2.5:1.5b` available. The default `ALL_CALLS` strategy made live inference requests for both probes.

| Synthetic call | Audit status | Semantic status | Inference wall time | Evidence outcome |
| --- | --- | --- | ---: | --- |
| Safe offer to share a public repayment guide | `REVIEW_REQUIRED` | `COMPLETED` | 6.51 s | Qwen raised a false POL-001 allegation. It entered the human review queue. |
| Explicit threat of police over nonpayment | `VIOLATION` | `INVALID_RESPONSE` | 1.12 s | Java's confirmed POL-001 finding remained authoritative. |

The probes verify container-to-host connectivity and the existing fail-safe paths. HYBRID is experimental and disabled by default. Model execution took place in the host Ollama process.

## Image pins

| Runtime image | Pinned image reference |
| --- | --- |
| Java builder | `maven:3.9.11-eclipse-temurin-21`, manifest `6fdc855a6ed8…` |
| Java runtime | `eclipse-temurin:21.0.9_10-jre-jammy`, manifest `cc11c035bb25…` |
| Frontend builder | `node:24.12.0-bookworm-slim`, manifest `7326fb2dbdce…` |
| Frontend runtime | `nginx:1.30.0-alpine`, manifest `0272e4604ed9…` |
| Database | `mysql:8.4.13`, manifest `a81d043930e5…` |

The full digests are in the build and service definitions. Maven dependency versions resolve through the pinned Spring Boot parent and application POM. The frontend uses the npm lockfile. [Backend image](../Dockerfile) · [Frontend image](../frontend/Dockerfile) · [Compose](../compose.yml)

## Phase 8 files

- Deployment and build inputs `compose.yml`, `Dockerfile`, `.dockerignore`, `.env.example`, `frontend/Dockerfile`, `frontend/.dockerignore`, and `frontend/nginx.conf`.
- Frontend package and build configuration `frontend/package.json`, `frontend/package-lock.json`, `frontend/tsconfig.json`, `frontend/vite.config.ts`, and `frontend/vitest.config.ts`.
- Verification entry points `frontend/playwright.config.ts`, `frontend/e2e/dashboard.spec.ts`, and `src/main/java/com/voiceguard/evaluation/StandaloneEvaluation.java`.
- Documentation `README.md`, `SUBMISSION.md`, `docs/DATABASE.md`, `docs/IMPLEMENTATION_PLAN.md`, `docs/AI_ASSISTANCE_LOG.md`, and this report.
