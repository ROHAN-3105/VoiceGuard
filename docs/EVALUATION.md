# VoiceGuard evaluation and benchmarks

The [README results](../README.md#performance-and-accuracy) summarize the verified STANDARD measurements. The [dataset notes](../data/README.md) define the synthetic splits and their limitations.

## External datasets and reports

The Compose evaluator writes accuracy, performance, and invariant reports to `/app/reports` on the evaluation volume. List the retained files after building the image:

```sh
docker compose run --rm --entrypoint sh evaluator -c 'ls -l /app/reports'
```

An external corpus needs matching `<split>-calls.json` and `<split>-labels.json` files for a supported split. Mount the directory read-only and pass its container path. The PowerShell example uses the bundled sample to illustrate the mount.

```powershell
docker compose run --rm --volume "$($PWD.Path)/data:/input:ro" evaluator `
    --voiceguard.data-directory=/input --voiceguard.datasets=sample
```

For the four bundled splits and two trials at each stress size, use the same built image:

```sh
docker compose run --rm evaluator --voiceguard.datasets=sample,development,evaluation,adversarial --voiceguard.sizes=100,1000,10000,100000 --voiceguard.repeats=2
```

## Local Windows evaluation

With Java 21 selected, run `powershell -ExecutionPolicy Bypass -File .\scripts\evaluate.ps1` from the repository root. This builds and tests the app, runs the STANDARD sample accuracy evaluation and a 100-call benchmark, and exits. It runs without Ollama, a model download, external API keys or internet once the Maven distribution and dependencies have been cached. Use `-Offline` to require cached dependencies. For all four splits and two trials at each stress size, use the packaged JAR.

```powershell
java '-Xmx512m' -jar .\target\voiceguard-0.1.0.jar '--voiceguard.evaluate=true' `
    '--voiceguard.datasets=sample,development,evaluation,adversarial' `
    '--voiceguard.sizes=100,1000,10000,100000' '--voiceguard.repeats=2'
```

Use `--voiceguard.run-benchmark=false` for an accuracy-only run. The options `--voiceguard.seed`, `--voiceguard.unsafe-percent`, `--voiceguard.batch.workers`, and `--voiceguard.batch.queue-capacity` control the benchmark. Reports are generated under `benchmarks/`. The verifier exits nonzero on a runtime audit error, and disagreements with synthetic labels remain visible in the accuracy report.

## Metric definitions

Confirmed detection treats `VIOLATION` as positive. Escalation treats both `VIOLATION` and `REVIEW_REQUIRED` as positive. `ERROR` counts as a negative prediction in both views. All outcomes stay in the denominator and are visible in the four-state confusion matrix, exact status accuracy and error or review rates. Critical recall requires a confirmed critical finding on an expected policy.

Per-policy metrics count a call once for each policy. Precision is TP/(TP+FP), recall is TP/(TP+FN), and F1 is 2TP/(2TP+FP+FN). Accuracy is (TP+TN)/N. FPR is FP/(FP+TN) and FNR is FN/(FN+TP). A zero denominator is represented by JSON `null`. Performance reports show service latency and queue-inclusive latency, generation time, and sampled JVM heap. Sampled heap differs from peak process memory.

## Historical Java baseline results

The Phase 4 Java 21 build passed 58 tests, with zero failures, errors or skips. At Phase 4 the cached Windows build-to-sample-report workflow took 26.0 seconds. Later cold and cached Docker measurements are recorded in the [Phase 9 packaging report](../benchmarks/PHASE9.md).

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

The held-out evaluation missed 120 confirmed violations and the adversarial evaluation missed 40. Examples include indirect intimidation, obfuscated terms, Unicode punctuation, and unfamiliar opt-out phrasing. The [accuracy report](../benchmarks/accuracy-20261205T111829776481900Z-7783218e.json) includes the confusion matrices, per-policy scores, and mismatched call IDs.

| Calls per trial | Sequential calls/s | Parallel calls/s |
| ---: | ---: | ---: |
| 100 | 5,204–6,025 | 12,206–14,022 |
| 1,000 | 7,424–8,306 | 21,361–23,608 |
| 10,000 | 7,415–7,898 | 20,534–23,002 |
| 100,000 | 7,974–8,092 | 22,178–22,430 |

Each 100,000-call run completed every call with zero failures or rejections. Sequential processing took 12.36–12.54 s per trial and parallel processing took 4.46–4.51 s, a 2.77–2.78× speedup. The maximum sampled heap across those trials was 89.4 MiB. Queue-inclusive parallel P99 was 1.29–1.30 ms. The run used Java 21.0.9 on Windows 11 with 16 visible processors, a 512 MiB JVM heap cap, 4 workers, queue capacity 16, and seed 20261205. A daily target of 100,000 calls averages about 1.16 calls/s. The in-process burst measurements exclude network and persistence costs. [Performance report](../benchmarks/performance-20261205T111829776481900Z-7783218e.json) · [Runtime invariant report](../benchmarks/invariants-20261205T111829776481900Z-7783218e.json)

## Optional HYBRID experiments

Use the separate evaluator on a small development sample before running larger or final splits. The command writes paired STANDARD and HYBRID scores, exact call IDs, semantic statuses, warm latencies, model load duration and a throughput-based daily estimate to `benchmarks/hybrid-*.json`.

```powershell
java '-Xmx512m' -jar .\target\voiceguard-0.1.0.jar '--voiceguard.hybrid-evaluate=true' `
    '--voiceguard.semantic.enabled=true' '--voiceguard.semantic.routing-strategy=ALL_CALLS' `
    '--voiceguard.hybrid.dataset=development' '--voiceguard.hybrid.limit=32'
```

Repeat with `SELECTIVE` and the same sample limit and seed for comparison. The supported datasets are `sample`, `development`, `evaluation`, `adversarial` and `challenge`. Set the limit at or above the split size to evaluate the whole split. The default 180-second budget is checked before starting the next call. An incomplete run still writes measured rows and exits nonzero. Use `--voiceguard.hybrid.budget-seconds` to adjust the budget. Critical escalation recall requires a matching critical finding. The report also recalculates escalation using the corresponding STANDARD outcome for incomplete semantic requests to show how failure-driven reviews affect the scores.

On 100 paired held-out calls, ALL_CALLS raised escalation recall from 67.8% to 100%, or 85.6% when incomplete analyses kept their STANDARD decision for scoring. Confirmed F1 stayed at 74.8%. Three newly escalated calls had exact evidence for the expected policy. All ten safe calls in the sample were escalated, and 54 of the 100 model responses were invalid. On the 24-call challenge, SELECTIVE routed five calls and reduced escalation recall from 100% to 25% relative to ALL_CALLS. Warm ALL_CALLS latency averaged 743 ms, with P95 at 994 ms. The held-out ALL_CALLS workload projects about 53,400 complete audits/day on this host under continuous operation. [Full comparison](../benchmarks/PHASE5.md) · [Live HTTP checks](../benchmarks/phase5-live-api.json)

In the manual hybrid smoke test, Qwen sent an indirect-intimidation call to review but labeled its true transcript excerpt `POL-003` (financial concession). The expected label was `POL-001` (threats and intimidation). Phase 6 preserves the original uncertain finding for review and keeps local inference opt-in via `VOICEGUARD_SEMANTIC_ENABLED=true`. [Observed model output](../benchmarks/phase5-live-api.json)

## Published evaluator provenance

The successful Linux/amd64 release published `v0.1.0` from commit `1a24c6bbc9f14a73f972ae5ce24ddf151469aa7d`. The workflow verified the Java, MySQL, frontend and browser suites and ran the 50-call sample with runtime invariant checks. The version and source SHA tags resolved to the digest in the [published quick-start command](../README.md#published-evaluator). The image was pulled anonymously into an empty BuildKit cache. Pull and import took 194.1 seconds, execution took 5.0 seconds, and the sample produced 50 results with zero errors and verified invariants. [Release workflow and digest](https://github.com/ROHAN-3105/VoiceGuard/actions/runs/47562732503) · [Frozen image reference](../SUBMISSION.md)

The release workflow runs on manual dispatch. Publication requires the `publish` input and an explicit version. The workflow checks the selected commit before publishing and records the digest in its run summary. [Workflow definition](../.github/workflows/evaluator-release.yml)

The project owner also recorded a 164.7-second image build on a laptop using an existing Docker environment. Spring Boot started in 2.366 seconds. The sample audited and scored 50 calls in 0.130 seconds, with 0.458 seconds for evaluation and report generation and zero audit errors. Those measurements describe the manual environment. The isolated cold source-build command took 508.4 seconds. [Cold-cache methodology](../benchmarks/PHASE9.md)
