# Problem 4 — AI Voice Agent Safety & Invariant Verification

- **Full name** [YOUR FULL NAME]
- **Institution** VIT Bhopal University
- **Roll number** [YOUR ROLL NUMBER]
- **GitHub repository** [ROHAN-3105/VoiceGuard](https://github.com/ROHAN-3105/VoiceGuard)
- **Submission commit** Identified by the `yubi-problem-4-final-v2` Git tag and the full SHA in the external submission record.
- **Published evaluator** `v0.1.0` was built from `1a24c6bbc9f14a73f972ae5ce24ddf151469aa7d`. Its immutable reference is `ghcr.io/rohan-3105/voiceguard-evaluator@sha256:3301a87ddccf7f0e9be36f7947c80dd0c40bc424fd7b3e4efc866bb45c2bfd6d`. This submission revision updates candidate documentation only. [Evaluator release verification](https://github.com/ROHAN-3105/VoiceGuard/actions/runs/47562732503)

## 1. Problem definition

Audit financial-services voice agents against safety policies at a target volume of 100,000 calls per day. Reviewers need the original evidence, the policy revision applied and a clear outcome for ambiguous calls.

## 2. Solution approach with use case

A reviewer sends a transcript, JSON batch or CSV upload to the local API. VoiceGuard reconstructs verification, authorization and opt-out state by turn and links findings to transcript spans. The reviewer can poll asynchronous jobs and page through outcomes. The default STANDARD mode runs offline Java checks. Optional HYBRID mode also asks a local model to identify indirect threats and other contextual concerns.

## 3. User interface design

The React dashboard connects to persisted audit KPIs, search, policy evidence, trends, batch jobs and reviews. It highlights exact transcript spans and displays semantic availability. Nginx serves the dashboard on localhost:3000 and proxies its backend requests. Two browser tests passed against the Docker stack. Seven audits and a completed review survived a backend and MySQL restart.

## 4. System architecture and technical approach

A Java 21 Spring Boot monolith applies versioned deterministic and contextual rules. Hybrid review uses Ollama and the Apache 2.0 licensed Qwen2.5 1.5B model. The system message includes policy definitions. Separately encoded transcript data remains untrusted. Java enforces agent attribution, exact evidence, policy metadata and trusted authorization. Accepted semantic findings are uncertain and can trigger human review. Java confirmation remains authoritative. [Model and setup](README.md#optional-semantic-auditing)

Flyway migrations and Spring Data JPA retain transcripts, machine audits, findings, batch progress and reviewer history in MySQL 8.4. Each policy revision and audit mode retains its own results. H2 supports local development, and the mandatory evaluator runs the Java engine independently of storage. [Database design](docs/DATABASE.md)

## 5. Invariants, concurrency and edge conditions

A confirmed finding cannot pass. Findings must match the source call and speaker scope. Standard and hybrid batch lanes have bounded queues. A separate bounded inference executor enforces timeouts and reports overload explicitly. Incomplete selected inference sends a Java pass to review while keeping existing Java violations. Tests exercise evidence validation, prompt injection, trusted authorization, overload and the POL-001 enforcement regression.

Audit, evidence, and batch links commit in one transaction after inference. Identical completed requests reuse the saved audit. Changed call content produces HTTP 409. Restart retains committed batch items and marks unfinished items interrupted. Versioned reviewer updates and append-only notes preserve the machine decision.

## 6. Empirical benchmarks and performance metrics

The Java 21.0.9 build passed 96 tests, including MySQL 8.4.13 integration. The Docker evaluator processed 50 sample calls with 100% confirmed F1 and verified invariants. A linked Java runtime and cached Maven packaging reduced Docker's reported image size from 528.3 MB to 372.6 MB. The fresh command took 508.4 seconds, down from 986.7 seconds, and still exceeded three minutes. Cached execution took 13.9 seconds and an existing image ran in 4.0 seconds. The 950-call STANDARD regression reproduced 75.0% held-out F1 and 81.8% adversarial F1. Four Java workers audited 100,000 generated calls in 3.11 seconds at about 32,149 calls per second with zero failures or rejections. [Docker verification](benchmarks/PHASE9.md) · [Standard benchmark](benchmarks/performance-20261205T162815617467500Z-b13f206e.json)

On 100 paired held-out calls, ALL_CALLS kept confirmed F1 at 74.8% and raised escalation recall from 67.8% to 100%. Recall was 85.6% after retaining STANDARD decisions for incomplete analyses. Three additional calls were escalated with exact evidence for the expected policy. All ten safe calls were escalated, and 54 model responses were invalid. On the 24-call independent challenge, SELECTIVE routed five calls and reached 25% escalation recall. Warm ALL_CALLS latency averaged 743 ms with a 994 ms P95 on an RTX 4050 laptop. Held-out ALL_CALLS throughput projects about 53,400 complete audits per day under continuous use. The measured review burden and routing misses support using STANDARD by default. [Live comparison](benchmarks/PHASE5.md)

## 7. Trade-offs and scalability limits

Precompiled rules produce repeatable decisions and traceable evidence. The baseline misses some indirect threats. In a manual audit the model quoted an intimidation attempt and labeled it POL-003 instead of POL-001. Synthetic datasets share scenario patterns. The in-process Java benchmark excludes network and persistence. Authentication, horizontal batch coordination and database throughput measurement remain future work.

## 8. AI assistance audit log

OpenAI Codex assisted with implementation and tests. See [the engineering log](docs/AI_ASSISTANCE_LOG.md) for observed mistakes, diagnoses and fixes.
