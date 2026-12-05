# VoiceGuard

**Problem 4 — AI Voice Agent Safety & Invariant Verification**

Yubi Engineering Campus Challenge 2027 · Technical Submission

## Submission Details

| Field | Information |
| --- | --- |
| Candidate Name | PV ROHAN |
| Institution & Roll Identifier | VIT Bhopal University \| 23BCE11428 |
| GitHub Repository Link | [ROHAN-3105/VoiceGuard](https://github.com/ROHAN-3105/VoiceGuard) |
| Target Commit Hash | `1a48cd17141ce3640a85ed5cddf45629e60db2bf` (pre-freeze baseline; final submission identified by tag `yubi-problem-4-final-v5` and externally supplied SHA) |

---

## 1. Problem Definition

Audit autonomous financial-services voice agents against safety and compliance policies at 100,000 calls per day. Identify threats, unauthorized disclosures, misleading claims and other violations while retaining attributable evidence, policy versions and explicit outcomes for ambiguous calls.

## 2. Solution Approach with Use Case

1. Submit a transcript, JSON batch or CSV upload.
2. Track verification, authorization and opt-out state across turns.
3. Evaluate eight configurable policies and return findings with exact evidence.
4. Monitor asynchronous jobs, inspect paginated outcomes and resolve uncertain findings.

**Decision trade-off:** STANDARD uses offline Java checks for speed and reproducibility. Optional HYBRID adds semantic analysis without overriding confirmed Java violations.

## 3. User Interface Design

The React dashboard presents persisted audit KPIs, trends, search, evidence, batch progress, policy definitions and human reviews. It highlights transcript spans and reports semantic availability. Nginx serves the interface and proxies API requests. [Application screenshots](README.md#application-screenshots).

## 4. System Architecture & Technical Approach

Java 21 and Spring Boot implement a modular monolith with a versioned policy registry, precompiled patterns, conversation-state tracking, decision logic and runtime invariant verification. Ollama with Qwen2.5 1.5B provides optional semantic analysis. Transcript content is untrusted; Java validates speaker attribution, evidence offsets, policy metadata and authorization. Semantic findings remain uncertain and may trigger review.

MySQL 8.4, Flyway and Spring Data JPA persist transcripts, findings, batch progress and reviewer history. H2 supports local development. A network-disabled Docker evaluator runs the same Java engine independently of database and model services. [Architecture](docs/ARCHITECTURE.md).

## 5. Invariants, Concurrency & Edge Conditions

Confirmed violations cannot receive PASS; incomplete selected inference routes otherwise clean calls to review. Findings must reference the correct call, speaker, policy and exact evidence. Bounded batch queues and a separate inference executor enforce admission limits and timeouts. Tests cover prompt injection, invalid evidence, overload, state isolation and sequential/parallel agreement.

Transactional persistence preserves audits, evidence and batch links. Identical completed requests reuse results; changed call content returns HTTP 409. Restart recovery retains committed items and marks unfinished items interrupted. Versioned review updates preserve original machine decisions.

## 6. Empirical Benchmarks & Performance Metrics

**Reported environment:** Java 21.0.9, MySQL 8.4.13 integration, Windows 11, Docker Engine 29.9.3, Compose 5.7.0, Linux/amd64 containers. Inputs are synthetic. Engine throughput excludes HTTP, persistence and inference.

| Metric | Measured result |
| --- | ---: |
| Automated tests | **107 passed** (96 Java, 9 frontend, 2 Playwright) |
| Sample / held-out / adversarial F1 (50 / 500 / 200 calls) | 100% / 75.0% / 81.8% |
| 100,000 calls, sequential / four workers | 10.46 s / **3.11 s** |
| Four-worker throughput | ~32,149 calls/s; zero failures or rejections |
| Docker image size | 528.3 → 372.6 MB |
| Cold source execution | 986.7 → 508.4 s |
| Cached / existing image execution | 13.9 / 4.0 s |

**Limitation:** Cold source execution misses the 180-second requirement. Cold downloads dominate. [Measurements](benchmarks/PHASE9.md).

On 100 paired held-out calls, HYBRID ALL_CALLS retained 74.8% confirmed F1 but escalated all ten safe calls and generated 54 invalid responses. Warm inference averaged 743 ms with 994 ms P95 on an RTX 4050 laptop. These findings support STANDARD as default. [Evaluation](docs/EVALUATION.md).

## 7. Trade-Off Analysis & Scalability Limits

Deterministic checks favor throughput and explainability but miss indirect or obfuscated language. Synthetic data limits generalization; HYBRID introduces latency and false alarms. Production authentication and database-backed throughput remain unverified or unimplemented as documented.

At 1 million calls/day (10× target), likely bottlenecks are database writes, single-instance batch coordination and inference capacity. Proposed improvements include durable distributed queues, horizontally scaled stateless audit workers, partitioned storage, batched writes and independently scaled inference workers, retaining idempotency and evidence validation. These improvements are proposed, not implemented.

## 8. AI Assistance Audit Log

**Tools:** OpenAI Codex (implementation, tests, documentation); ChatGPT (submission editing); Qwen2.5 1.5B (runtime semantic auditing).

### AI-generated logic issue

**Bug and diagnosis:** A contextual rule incorrectly passed discriminatory refusals because negation suppressed the policy match.

**Fix and verification:** Scoped negation to the matched action; subsequent Java verification passed all 30 tests. [Detailed AI assistance log](docs/AI_ASSISTANCE_LOG.md).
