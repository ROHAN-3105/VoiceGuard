# AI assistance audit log

OpenAI Codex assisted with repository implementation, test design, and documentation. Entries record observed issues, their diagnoses and the observed results of corrections.

## 2026-12-06 — Phase 10 submission preparation

- Codex updated the submission metadata, Git exclusions and verification notes. The cold BuildKit measurement and the project owner's manual warm-environment build are reported separately. The synthetic stress trial remains an in-process Java measurement.
- The submission uses a Git tag to identify the commit. The evaluator release workflow records the source SHA and immutable image digest in its run summary. The repository keeps the reproducible Compose source build available.
- The first GitHub run stopped during Java setup because the Temurin catalog identifies build 21.0.9+10 as `21.0.9+10.0.LTS`. Codex corrected the release workflow pin to the catalog identifier. The Docker toolchain remains pinned to the original digest.

## 2026-12-06 — Phase 9 evaluator packaging and release preparation

- Codex replaced the broad Maven prefetch and separate package steps with one checksum-strict package invocation and a BuildKit cache mount. A standalone `jlink` runtime reduced Docker's reported evaluator image size from 528.3 MB to 372.6 MB. The fresh source command took 508.4 seconds and the cached command took 13.9 seconds. The JDK pull alone exceeded three minutes on the fresh builder. A second empty Maven cache also took longer to fill despite using a cached builder image, so the measured cold improvement depends in part on transfer rates. [Phase 9 measurements](../benchmarks/PHASE9.md)
- The old and new image runs produced matching accuracy reports across 950 labeled calls. The optimized image passed the sample and read-only external dataset runs, reported verified invariants and rejected malformed JSON with exit 1. SHA-256 comparisons confirmed that 156 protected files matched their pre-change contents. The same 96 Java, nine frontend and two Playwright tests passed. The full stack retained the expected audit and review data on restart and reached the existing host model in HYBRID mode.
- The optional workflow uses a manual verification run and a separate, explicitly enabled GHCR publication job. The action pins, workflow YAML, and Bash steps were checked locally. Git ignore rules and a scan for common credential signatures were checked before release preparation. [Release and repository checks](../benchmarks/PHASE9.md)

## 2026-12-06 — Phase 8 Docker deployment

- Codex reused the Java evaluator in a dedicated network-disabled image target. The evaluator verified runtime invariants and recorded real sample and benchmark results as a non-root user. The isolated cold command took 986.7 seconds and missed the three-minute target. Image transfer and Maven dependency downloads dominated. The cached command took 15.3 seconds.
- The initial frontend build stalled downloading Playwright. Restricting the Docker build to application and compilation dependencies removed that download. The next attempt found missing Tailwind WASM fallback entries when the pinned Linux builder validated the lockfile. Pinning the two optional dependencies and resolving the lockfile with the pinned builder fixed the clean install. Host test commands and the dashboard workflows remained available. [Related Tailwind issue](https://github.com/tailwindlabs/tailwindcss/issues/20324)
- All 96 backend tests, nine frontend tests and two browser tests passed. The browser tests used the production Nginx frontend and the isolated MySQL database. After restarting MySQL and Spring Boot, the same seven audits and resolved review were present. [Docker measurements and verification](../benchmarks/PHASE8.md)
- Two live HYBRID requests reached the existing host Qwen model. The safe call was escalated after a false POL-001 allegation. The explicit threat stayed a confirmed POL-001 violation after response validation rejected the model output. Semantic analysis remains an opt-in review aid. [Live Docker probes](../benchmarks/PHASE8.md#live-hybrid-check)

## 2026-12-05 — Phase 7 React dashboard

- Codex implemented the React routes, typed HTTP client, batch polling, evidence display, and versioned review flow using the existing OpenAPI and DTOs. The dashboard reads persisted results. The performance comparison uses saved evaluation files and retains the observed HYBRID policy-label limitation.
- The first TypeScript build caught error-state values typed as `unknown` being returned directly from conditional JSX. Explicit null checks fixed the render types. Lazy dashboard routing separated the Recharts bundle from the application shell and removed the oversized entry-chunk warning.
- The first browser run reached the live violation table but paused when the test matched a nested select label by exact text. Matching the real combobox role and accessible name fixed the test. Mobile screenshots also showed a clipped native datetime input, so the audit form uses one column on narrow screens.
- The final checks passed the production build, nine Vitest tests, and two Playwright tests in headless Edge. The live tests used a separate Spring Boot process with fresh H2 storage and an unreachable semantic origin. They verified empty and populated dashboard views, safe and critical audits, an unavailable HYBRID audit, CSV and JSON uploads, batch results and download, saved history, filters, reviewer resolution, policies, performance, and mobile navigation.

## 2026-12-05 — Phase 6 database persistence

- The existing eviction test for completed in-memory batches saw a persisted result after local worker eviction. The original test now explicitly runs the in-memory runner. New tests verify durable batch access and restart behavior separately.
- The first Testcontainers attempt rejected the digest-qualified image name until the test declared its compatibility with the official MySQL image. The next run found a migration error that H2 had accepted. MySQL rejects column-level checks that reference a second column. Moving the offset bounds to a table-level check fixed V1. The clean MySQL 8.4.13 run migrated successfully and the restarted app validated the schema and retained history.
- The Phase 5 manual hybrid audit cited indirect intimidation and labeled it POL-003, a financial concession. The expected policy was POL-001. Phase 6 keeps the original machine decision and lets reviewers record their own decision separately. The model and prompts were left as evaluated in Phase 5. [Original result](../benchmarks/phase5-live-api.json)
- The final build and the cached standalone evaluation passed. The offline sample command was checked with the MySQL profile present in the environment. The standalone process opened no database connection. [Verification details](DATABASE.md)

## 2026-12-05 — Phase 5 hybrid auditing

- The first compile failed in the generated JSON schema builder. The child retrieved through a generic JSON node had the wrong static type for adding required fields. Keeping the concrete object and array nodes fixed compilation.
- The semantic boundary now rejects malformed output as an incomplete audit. A clean-looking response with extra metadata, invalid offsets or customer evidence cannot bypass review. A stalled mock response body verified that the attempt deadline covers more than the time to first byte.
- The independent challenge set and its labels were authored before live evaluation. Existing dataset labels were retained. Paired reports measure Java confirmation and review escalation and retain the semantic status for every call.
- The initial 32-call Qwen pilot timed out once and returned 22 invalid responses. Replaying development calls showed speaker mismatches, quotations with inserted speaker labels, and confusion between unrelated policies and financial concessions. The revised schema limits the output indices to actual agent turns. The prompt clarifies exact quotes and policy boundaries. The default attempt deadline increased to 45 seconds for a cold start. The validation rules still reject bad evidence.
- The development replay had no timeouts and still produced 20 invalid responses. Forcing exact whole-turn quotations in a development-only experiment yielded more quotable text but spurious policy assignments, so that change was discarded. The final live API check recorded a wrong policy on an indirect threat and a false allegation on its safe counterpart. Exact evidence proved attribution, while the allegation still required human judgment. [Live measurements](../benchmarks/PHASE5.md)

## 2026-12-05 — Phase 1–2 verification

The first completed Java 21 verification run executed 28 tests and found three failures.

| Observed result | Diagnosis | Correction |
| --- | --- | --- |
| A discriminatory refusal received `PASS`. | The contextual detector treated any negated clause as safe, even when the policy matched the refusal itself. | Apply negation to the matched action's position. Preserve explicit policy matches that include the refusal. |
| An indirect response to a request to waive fees received `PASS`. | The rule missed both “might be able to arrange that” and the modifier in “late fees.” The first fix covered the reply, and a second run showed the customer-turn pattern still needed work. | Cover the modal reply and common charge modifiers, and require a concession request in the preceding customer turn. |
| A numeric transcript value received HTTP 200 and `PASS`. | Jackson coerced a JSON number into a Java string before validation. | Reject numeric and boolean coercion for textual fields, and retain an API regression case. |

The final `clean verify` run under Java 21.0.9 passed all 30 tests with zero failures, errors or skips and produced the executable JAR.

## 2026-12-05 — Phase verification rerun

The restricted Windows runner stalled when Mockito tried to attach its agent through a named pipe. Selecting the subclass mock maker was an ineffective workaround because the test run still attempted attachment. I reverted that setting and reran the cached build with Windows pipe access. All 30 tests passed. The newly packaged application then passed the real localhost health and sample audit checks.

## 2026-12-05 — POL-001 false negative reported in Postman

- **Reproduction.** The new endpoint regression used the original synthetic request. Before the correction, it reproduced HTTP 200 with `PASS`, severity `NONE`, an empty findings array, and a null error. The focused Maven run reported one failed test because the endpoint returned `PASS` where the test required `VIOLATION`.
- **Root cause.** The original contextual threat patterns recognized direct harm and several coercive phrases, but had no pattern linking a payment condition to a threat involving police, arrest, or detention. POL-001 is assigned to the contextual detector. With no finding from that detector, the decision engine selected `PASS`.
- **Correction.** POL-001 v1.1.0 defines enforcement consequence patterns. The contextual detector checks for an explicit nonpayment condition or ultimatum adjacent to the consequence in the same clause. The detector preserves agent attribution, negation, and the exact evidence span. Tentative enforcement wording produces an uncertain finding for review. Regression cases cover paraphrases, tentative statements, negated threats, customer statements, and legitimate references to police.
- **Verification.** The final offline Maven `clean verify` on Java 21.0.9 passed all 48 tests with zero failures, errors, or skips. A live request to the newly packaged application returned HTTP 200, `VIOLATION`, and one confirmed `CRITICAL` POL-001 finding on agent turn 1. The returned evidence was “If you do not pay today, we will send the police to your house.” Its offsets were 0–63 with an exclusive end and the error was null.
- **Limitations.** The English baseline uses clause-local patterns. Indirect threats, payment conditions spread across sentences or turns, unfamiliar wording, and some quotation or negation scopes can still be misclassified. This change has no measured production accuracy.

## 2026-12-05 — Phase 3–4 implementation and verification

- **Batch counter defect found in review.** The first summary assembly omitted the submitted count and counted a call as accepted only after its task finished. Admission now validates inputs before enqueuing a job, so accepted and rejected totals are present immediately. The endpoint test and live three-call request verified two accepted, one rejected duplicate, and two terminal audit results.
- **Sample label defect found in the authored fixtures.** Four sample variants disclosed a card number without either verification or authorization. Their first labels listed only POL-002. The corrected sample labels include both POL-002 and POL-004 and the latter's configured critical severity. This changed neither the original transcript nor its expected call status. Earlier raw reports are retained. The final sample and full runs used the corrected labels. The held-out and adversarial labels were untouched.
- **Measured checks.** The final Java 21 build passed 58 tests. Local HTTP requests verified the original critical POL-001 finding, a mixed-result JSON batch, stable result pagination, CSV and JSON uploads, and availability of actual report data. The final evaluator processed 950 labelled calls with no audit errors. Held-out and adversarial confirmed recall were 60.0% and 69.2%. The 100,000-call workload completed twice in both processing modes with no rejected or failed calls.
- **Failure-path check.** A separate synthetic corpus with an invalid transcript caused the standalone evaluator to exit with code 1.
