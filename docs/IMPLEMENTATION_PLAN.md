# Implementation plan

| Phase | Scope | Status |
| --- | --- | --- |
| 1 | Java 21 project, Maven Wrapper, H2, API/domain models and validation | Complete, verified |
| 2 | Configurable policies, deterministic checks, contextual baseline, evidence and initial verification | Complete, verified |
| 3 | Separate labelled and adversarial corpora, seeded dataset generation, broader invariant coverage | Complete, verified |
| 4 | JSON/CSV batch ingestion, bounded executor, terminal results, detection and performance benchmarks | Complete, verified |
| 5 | Optional Ollama/Qwen semantic review, bounded hybrid auditing and paired evaluation | Complete, mock and live verification |
| 6 | MySQL migrations, persisted audits, idempotency and human review workflow | Complete, verified on H2 and MySQL 8.4 |
| 7 | React dashboard with API-backed evidence, policies, benchmark and review views | Complete, browser-verified |
| 8 | Standalone Compose evaluator and full-stack deployment with Nginx | Complete, deployment verified |
| 9 | Optimize evaluator packaging, verify preserved behavior and prepare an optional image release | Packaging verified, cold timing exceeds target |
| 10 | Prepare GitHub submission metadata and freeze the authorized target commit | Submission identified by `yubi-problem-4-final` |

## Phase 1–2 verification

On 5 December 2026, the pinned Maven Wrapper completed an offline `clean verify` on Java 21.0.9 in 13.7 seconds with cached dependencies. All 30 tests passed. The packaged application reported `UP` from both health endpoints, listed eight policies, and returned HTTP 200 from the individual audit endpoint for all six sample calls. The sample decisions were two passes, three violations, and one review required.

## Phase 3–4 verification

On 5 December 2026, the final Java 21 build passed 58 tests. The cached PowerShell build-to-sample command finished in 26.0 seconds. The standalone runner processed 950 labelled calls with zero audit errors, and rejected a malformed synthetic evaluation transcript with exit code 1. The two 100,000-call trials per mode completed without rejected or failed calls.

Live HTTP verification confirmed the original critical POL-001 finding, a three-call batch with one rejected duplicate, stable pagination, both multipart formats, and availability of measured reports. The Postman collection was validated as JSON. Live checks were made separately with PowerShell HTTP requests. See the [historical Java baseline results](EVALUATION.md#historical-java-baseline-results).

## Phase 5 verification

The Java 21.0.9 Maven Wrapper build passed all 84 tests. Existing tests retain the critical POL-001 enforcement regression. New mocked HTTP tests exercise model response validation, injection isolation, timeouts, overload, the status endpoint and async results. The cached mandatory STANDARD workflow finished in 26.0 seconds with the semantic origin pointed at an unused port. The separate STANDARD run reproduced the accuracy metrics across all 950 labeled calls.

Qwen2.5 1.5B was downloaded into the local Ollama cache. The live API status, individual audits, batch results and unreachable-service outcomes were verified. The final settings ran on 266 distinct calls in ALL_CALLS, with SELECTIVE repeating 124 of those calls. Both strategies carried substantial accuracy trade-offs. Hybrid review remains opt-in. [Results and limits](../benchmarks/PHASE5.md)

## Phase 6 verification

All 96 tests passed under Java 21.0.9. The isolated MySQL 8.4.13 test exercised actual HTTP, concurrent audit replay and a second application startup against the same database. The 30.2-second cached offline run and the 950-call STANDARD regression reproduced prior scores. Phase 7 can use the persisted history, aggregate and review endpoints. [Schema, API and verification](DATABASE.md)

## Phase 7 verification

The pinned frontend built successfully. Nine component and client tests passed. Two Playwright tests in headless Edge exercised the dashboard and audit workflows against the existing Spring Boot application, with fresh H2 data and an unreachable local inference origin. No backend implementation changes were needed. [Frontend setup and test commands](OPERATIONS.md#run-the-react-dashboard)

## Phase 8 verification

The standalone Docker evaluator processed 50 labeled calls and verified the runtime invariants in an isolated container. The warm-cache command took 15.3 seconds. The fully cold command took 986.7 seconds, with image downloads and Maven resolution accounting for most of that time. Java 21 passed 96 tests, the frontend passed nine, and both production Playwright tests passed. The live stack verified STANDARD audits, persisted reviews after a MySQL and backend restart, and optional HYBRID through host Ollama. [Docker verification](../benchmarks/PHASE8.md)

## Phase 9 verification

The source build uses one Maven package invocation with a BuildKit artifact cache. The evaluator uses a linked Java 21 runtime and retains the original application JAR and datasets. The optimized image is 29.5% smaller by Docker's size metric. The fresh command took 508.4 seconds, the cached command took 13.9 seconds, and the existing-image command took 4.0 seconds. All 950 labeled calls reproduced the earlier accuracy results. The manual GHCR workflow is prepared locally. [Packaging results and release status](../benchmarks/PHASE9.md)

## Final evaluation checklist

The PDF requires a pinned build, automated invariant tests, adversarial generalization, an 800-word write-up and one end-to-end sample command within three minutes. It gives correctness and invariants 35%, engineering rigor 25%, benchmarking 20% and technical defense 20%. The final delivery needs a repository accessible to the reviewer, the candidate and problem details, and the exact target commit SHA.

The PDF's protocol examples contain problem-number/title mismatches. The main list identifies Problem 4 as AI Voice Agent Safety & Invariant Verification. VoiceGuard applies the invariant mandate to transcript safety and audit processing.
