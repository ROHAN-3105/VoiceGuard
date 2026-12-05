Problem 4 — AI Voice Agent Safety & Invariant Verification
- Candidate name: PV ROHAN
- Institution and roll number: VIT Bhopal University | 23BCE11428
- GitHub repository: https://github.com/ROHAN-3105/VoiceGuard
- Target commit SHA: 5ccb3ec (implementation and README baseline; final submission SHA to be recorded externally after this documentation update).
- Published evaluator: v0.1.0, source commit 1a24c6bbc9f14a73f972ae5ce24ddf151469aa7d. Immutable image reference and execution instructions are in [README.md](README.md).
1. Problem Definition
Audit autonomous financial-services voice agents against safety and compliance policies at 100,000 calls per day. Identify threats, unauthorized disclosures, misleading claims and other violations while retaining attributable evidence, policy versions and explicit outcomes for ambiguous calls.
2. Solution Approach with Use Case
A reviewer submits a transcript, JSON batch or CSV upload. VoiceGuard tracks verification, authorization and opt-out state across conversation turns, evaluates eight configurable policies and returns findings with exact evidence. Reviewers can monitor asynchronous jobs, inspect paginated outcomes and resolve uncertain findings. STANDARD uses offline Java checks for reproducibility and speed; optional HYBRID adds local semantic analysis for contextual concerns without allowing model output to override confirmed Java violations.
3. User Interface Design
The React dashboard presents persisted audit KPIs, trends, search, evidence, batch progress, policy definitions and human reviews. It highlights transcript spans and reports semantic availability. Nginx serves the interface and proxies API requests. Application screenshots.
4. System Architecture & Technical Approach
Java 21 and Spring Boot implement a modular monolith with a versioned policy registry, precompiled patterns, conversation-state tracking, decision logic and runtime invariant verification. Ollama with Qwen2.5 1.5B provides optional semantic analysis. Transcript content is untrusted; Java validates speaker attribution, evidence offsets, policy metadata and authorization. Semantic findings remain uncertain and may trigger review.

MySQL 8.4, Flyway and Spring Data JPA persist transcripts, findings, batch progress and reviewer history. H2 supports local development. A network-disabled Docker evaluator runs the same Java engine independently of database and model services. [Architecture](docs/ARCHITECTURE.md).
5. Invariants, Concurrency & Edge Conditions
Confirmed violations cannot receive PASS; incomplete selected inference routes otherwise clean calls to review. Findings must reference the correct call, speaker, policy and exact evidence. Bounded batch queues and a separate inference executor enforce admission limits and timeouts. Tests cover prompt injection, invalid evidence, overload, state isolation and sequential/parallel agreement.

Transactional persistence preserves audits, evidence and batch links. Identical completed requests reuse results; changed call content returns HTTP 409. Restart recovery retains committed items and marks unfinished items interrupted. Versioned review updates preserve original machine decisions.
6. Empirical Benchmarks & Performance Metrics
Java 21.0.9, MySQL 8.4.13 integration, frontend and browser suites passed 107 tests (96 Java, nine frontend, two Playwright). STANDARD achieved 100% confirmed F1 on 50 synthetic sample calls, 75.0% on 500 held-out calls and 81.8% on 200 adversarial calls. Four Java workers processed 100,000 generated calls in 3.11 seconds (~32,149 calls/s), versus 10.46 seconds sequentially, without failures or rejections. This excludes HTTP, persistence and inference.

On Windows 11, Docker Desktop Engine 29.9.3, Compose 5.7.0 and Linux/amd64 containers, optimized evaluator size fell from 528.3 MB to 372.6 MB. Fully cold source execution improved from 986.7 to 508.4 seconds but missed the 180-second requirement. Cached execution took 13.9 seconds; an existing image took 4.0 seconds. Cold downloads dominate. [Measurements](benchmarks/PHASE9.md).

On 100 paired held-out calls, HYBRID ALL_CALLS retained 74.8% confirmed F1 but escalated all ten safe calls and generated 54 invalid responses. Warm inference averaged 743 ms with 994 ms P95 on an RTX 4050 laptop. These findings support STANDARD as default. [Evaluation](docs/EVALUATION.md).
7. Trade-Off Analysis & Scalability Limits
Deterministic checks favor throughput and explainability but miss indirect or obfuscated language. Synthetic data limits generalization; HYBRID introduces latency and false alarms. Production authentication and database-backed throughput remain unverified or unimplemented as documented.

At 1 million calls/day (10× target), likely bottlenecks are database writes, single-instance batch coordination and inference capacity. Proposed improvements include durable distributed queues, horizontally scaled stateless audit workers, partitioned storage, batched writes and independently scaled inference workers, retaining idempotency and evidence validation. These improvements are proposed, not implemented.
8. AI Assistance Audit Log
OpenAI Codex assisted implementation, testing and documentation; ChatGPT assisted submission editing. Qwen2.5 1.5B supports runtime semantic auditing. During AI-assisted development, a contextual rule incorrectly passed discriminatory refusals because negation suppressed the policy match. The correction scoped negation to the matched action; the subsequent Java verification passed all 30 tests. [Detailed AI assistance log](docs/AI_ASSISTANCE_LOG.md).
