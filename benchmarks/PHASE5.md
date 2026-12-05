# Phase 5 verification and live comparison

## Java verification

The cached Java 21.0.9 Maven Wrapper build passed 84 tests, including all 58 existing tests, with zero failures, errors or skips. The mandatory standalone STANDARD sample workflow took 26.0 seconds with an unused port configured as the semantic origin. The full STANDARD regression reproduced the prior metrics across all 950 labeled calls, including 60.0% confirmed recall, 75.0% confirmed F1 and 33.3% confirmed POL-001 recall on the 500-call held-out set. The new four-worker STANDARD trial completed 100,000 generated calls in 3.11 seconds with zero failures or rejections. These are in-process Java measurements. [Standard accuracy](accuracy-20261205T162815617467500Z-b13f206e.json) · [Standard performance](performance-20261205T162815617467500Z-b13f206e.json) · [Invariant report](invariants-20261205T162815617467500Z-b13f206e.json)

Mocked Ollama HTTP tests covered wrong speakers and turn indices, hallucinated quotes, injected role delimiters, unauthorized model fields, a partial response, duplicate proposals, stalled response bodies, overload, HTTP errors, and the status and batch APIs. Java preserved confirmed evidence when Ollama returned a clean result, additional findings or an error. The original police-at-home POL-001 request remained a confirmed critical violation.

## Live model and method

Ollama 0.40.17 used local `qwen2.5:1.5b`, Q4_K_M, with digest `65ec06548149b04c096a120e4a6da9d4017ea809c91734ea5631e89f96ddc57b`. The host ran Windows 11 on an AMD Ryzen 7 7840HS (8 cores and 16 threads), with 15.29 GiB visible RAM, an AMD Radeon 780M and an NVIDIA RTX 4050 Laptop GPU with 6141 MiB VRAM. Ollama reported 100% GPU placement and approximately 1.17 GB of model memory, all in VRAM. Java ran with a 512 MiB heap cap. Each live evaluator run processed calls serially at temperature zero, with a 4096-token context, a 384-token generation limit and zero retries.

The [initial development pilot](hybrid-20261205T162946.854403900Z-4a5c12bd.json) evaluated 32 calls. It produced 22 invalid responses and one first-request timeout at 20 seconds. Development replays showed incorrect turn attribution, quotes altered by speaker prefixes, and wrong policy assignments. The revised prompt clarifies the policy scope and exact quote rules, the schema enumerates AGENT turn indices, and the configurable timeout defaults to 45 seconds. The revised pilot replayed the same 32 calls with zero timeouts and 20 invalid responses. An additional development-only experiment that forced entire turn quotations produced plausible spans for unrelated allegations, so it was discarded. The prompt, routing and challenge labels were fixed before running the final sets.

Paired runs use the same selected IDs and existing labels in STANDARD and HYBRID. The full sample and challenge sets were evaluated. The development, held-out and adversarial samples use fixed-seed sampling across label and policy groups, so their label proportions can differ substantially from the full splits. These synthetic results do not establish production accuracy.

## Accuracy and review burden

Confirmed performance was identical in STANDARD and HYBRID on every pair. Each JSON report includes outcomes, confusion matrices, critical recall and all per-policy scores. Operational escalation counts every VIOLATION or REVIEW_REQUIRED, including review assigned because inference was incomplete. For the evidence-backed estimates, an incomplete hybrid result is scored as its paired STANDARD result.

| Split and route | Calls | Confirmed P / R / F1, both modes | Standard escalation P / R | Hybrid escalation P / R | Evidence-backed escalation P / R |
| --- | ---: | --- | --- | --- | --- |
| [Development, ALL_CALLS](hybrid-20261205T163251.917817200Z-7fa39377.json) | 32 | 100 / 100 / 100% | 100 / 100% | 90.6 / 100% | 96.7 / 100% |
| [Sample, ALL_CALLS](hybrid-20261205T163502.890197800Z-79699d39.json) | 50 | 100 / 100 / 100% | 100 / 100% | 80.0 / 100% | 90.9 / 100% |
| [Held-out, ALL_CALLS](hybrid-20261205T163543.205621700Z-4ae4bad2.json) | 100 | 100 / 59.7 / 74.8% | 100 / 67.8% | 90.0 / 100% | 96.3 / 85.6% |
| [Adversarial, ALL_CALLS](hybrid-20261205T163702.312981Z-ce5133af.json) | 60 | 100 / 69.0 / 81.7% | 100 / 75.9% | 90.0 / 100% | 92.2 / 87.0% |
| [Challenge, ALL_CALLS](hybrid-20261205T163750.976325400Z-b7331592.json) | 24 | n/a / 0 / 0% | n/a / 0% | 50.0 / 100% | 47.6 / 83.3% |
| [Held-out, SELECTIVE](hybrid-20261205T163815.280506Z-afe59f77.json) | 100 | 100 / 59.7 / 74.8% | 100 / 67.8% | 90.0 / 100% | 96.3 / 85.6% |
| [Challenge, SELECTIVE](hybrid-20261205T163934.995968100Z-929c3d81.json) | 24 | n/a / 0 / 0% | n/a / 0% | 60.0 / 25.0% | 60.0 / 25.0% |

| Split and route | Critical evidence escalation recall, standard → hybrid | Newly escalated unsafe | With validated citation and expected policy | Newly escalated safe | Hybrid escalation FPR | Standard → hybrid review rate |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Development, ALL_CALLS | 100 → 100% | 0 | 0 | 3 | 100% | 12.5 → 21.9% |
| Sample, ALL_CALLS | 100 → 100% | 0 | 0 | 10 | 100% | 10.0 → 30.0% |
| Held-out, ALL_CALLS | 66.7 → 66.7% | 29 | 3 | 10 | 100% | 18.0 → 57.0% |
| Adversarial, ALL_CALLS | 91.7 → 91.7% | 13 | 0 | 6 | 100% | 20.0 → 51.7% |
| Challenge, ALL_CALLS | 0 → 16.7% | 12 | 1 | 12 | 100% | 0 → 100% |
| Held-out, SELECTIVE | 66.7 → 66.7% | 29 | 3 | 10 | 100% | 18.0 → 57.0% |
| Challenge, SELECTIVE | 0 → 0% | 3 | 0 | 2 | 16.7% | 0 → 20.8% |

Across 266 paired ALL_CALLS audits, the model contributed 137 findings with no Java finding on the same policy and turn. The route escalated 54 additional expected-action calls. Four of those recovered the expected policy with an exact transcript citation. The held-out POL-001 sample escalation recall remained 66.7% even though operational call-level recall reached 100%. ALL_CALLS also escalated all 41 safe cases across those paired calls.

Two SELECTIVE runs repeated 124 of the same calls. The routing heuristic selected all 100 held-out calls and only five of 24 challenge calls. On the challenge, review demand fell from 24 calls to five and escalation recall fell from 100% to 25%. No newly escalated challenge call matched its expected policy in SELECTIVE. The measured coverage and false-positive burden support keeping STANDARD as the default.

## Performance and coverage

Ollama reported a 2.61-second model load on a cold, successful re-run after unloading the model. The full client request took 3.73 seconds. Across 260 warm ALL_CALLS HTTP responses, mean wall latency was 743 ms, P50 was 731 ms, P95 was 994 ms and P99 was 1,086 ms. For 103 warm SELECTIVE responses, mean was 747 ms, P50 was 734 ms, P95 was 1,013 ms and P99 was 1,052 ms. The pooled distributions exclude the first attempt in each revised run. They include responses that failed the Java evidence checks after Ollama returned a finished response, since those responses still used inference resources. Per-run JSON distributions include only completed semantic audits after the first attempt and provide P99 when there are at least 100 such observations.

| Split and route | Selected / total | Completed / selected | Incomplete reason | Paired standard calls/s | Hybrid calls/s | Estimated complete calls/day |
| --- | ---: | ---: | --- | ---: | ---: | ---: |
| Development, ALL_CALLS | 32 / 32 | 12 / 32 | 20 invalid | 533 | 1.19 | 38,500 |
| Sample, ALL_CALLS | 50 / 50 | 25 / 50 | 25 invalid | 872 | 1.40 | 60,500 |
| Held-out, ALL_CALLS | 100 / 100 | 46 / 100 | 54 invalid | 1,312 | 1.34 | 53,400 |
| Adversarial, ALL_CALLS | 60 / 60 | 35 / 60 | 24 invalid, 1 input limit | 1,049 | 1.36 | 68,400 |
| Challenge, ALL_CALLS | 24 / 24 | 21 / 24 | 3 invalid | 549 | 1.21 | 91,300 |
| Held-out, SELECTIVE | 100 / 100 | 46 / 100 | 54 invalid | 1,229 | 1.33 | 53,000 |
| Challenge, SELECTIVE | 5 / 24 | 5 / 5 | 19 skipped, 0 incomplete | 570 | 5.96 | 514,900 |

The daily estimate multiplies measured throughput for audits complete under each route by 86,400 seconds. It excludes incomplete selected audits and includes documented skips for SELECTIVE. The SELECTIVE challenge estimate reflects 19 skips, 25% escalation recall and a 24-call sample. Estimates assume a steady workload and 24-hour utilization and omit persistence, service interruptions and human review capacity. The 100,000-call measured load test used STANDARD.

## Live HTTP verification

The status and OpenAPI endpoints exposed the enabled model, availability and limits. The original critical POL-001 finding remained a violation with the real model responding and with Ollama unreachable. The live hybrid individual audit and two-call batch completed on the real model. The indirect-threat call was sent to review, but the model labeled it as a financial concession. It also sent its safe counterpart to review with a false financial-concession allegation. The offline-routed safe request received `REVIEW_REQUIRED / UNAVAILABLE`. [Live API results](phase5-live-api.json)
