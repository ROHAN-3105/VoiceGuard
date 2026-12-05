# Phase 9 evaluator packaging and verification

## Source-build bottleneck

Phase 8 measured 986.7 seconds for the fully cold Compose command on Windows 11 with Docker Desktop. BuildKit spent 427.4 seconds pulling and extracting the Maven builder, and Maven spent 526.1 seconds in `dependency:go-offline` before a 10.7-second packaging step. The largest builder layer was the 157.84 MB JDK. The dedicated builder recorded 274.5 MB for the old Maven prefetch layer and the prefetch log listed 493 resolved plugin or dependency entries. The evaluator itself took 0.371 seconds to audit, benchmark and write reports after startup. [Phase 8 measurements](PHASE8.md)

## Packaging changes

- The pinned toolchain packages the existing Spring Boot JAR using a single Maven invocation with strict checksum validation. The BuildKit cache mount keeps Maven artifacts across changes to source and packaging layers. The Maven cache and build tools stay in the builder. [Docker cache mounts](https://docs.docker.com/build/cache/optimize/#use-cache-mounts)
- The standalone target links Java SE and additional runtime providers from the pinned Java 21 JDK. It runs the original JAR and datasets as UID/GID `65532` on a pinned Ubuntu 22.04 base. The full-stack backend uses its original Temurin JRE. [Java 21 jlink](https://docs.oracle.com/en/java/javase/21/docs/specs/man/jlink.html)
- The Alpine Maven alternative had 195.7 MB of compressed linux/amd64 layers versus 242.3 MB for the selected image, based on registry manifests. The selected builder also publishes ppc64le, riscv64 and s390x manifests. The Alpine alternative publishes amd64 and arm64. The Dockerfile keeps the existing builder's platform coverage.

## Measured results

Measured on 6 December 2026 with Docker Desktop, Engine 29.9.3, Compose 5.7.0 and Linux/amd64 containers. The optimized cold measurement used a new Docker-container builder with empty application layer and Maven caches. BuildKit was bootstrapped separately in 5.3 seconds using the existing local BuildKit image. The benchmark command includes image export, container creation and execution.

| Measurement | Phase 8 | Phase 9 |
| --- | ---: | ---: |
| Image size reported by `docker image inspect` | 528,335,744 bytes | **372,554,253 bytes** |
| Fully cold `docker compose run --build --rm evaluator` | 986.7 s | **508.4 s** |
| Cached equivalent | 15.3 s | **13.9 s** |
| Existing image, default sample | 7.0 s with read-only input | **4.0 s** with bundled input |
| Spring Boot startup in the container | 1.85 s cold / 1.92 s cached | 2.57 s cold / 2.66 s cached / 2.31 s existing image |
| Sample audit and scoring | 0.098 s cold / 0.130 s cached | 0.143 s cold / 0.137 s cached / 0.091 s existing image |
| All evaluation and report generation | 0.371 s cold / 0.411 s cached | 0.542 s cold / 0.521 s cached / 0.381 s existing image |

The image size dropped **29.5%** and the measured cold command improved **48.5%**. The cold run missed 180 seconds and both warm runs finished within 180 seconds. The Maven base pull alone took 344.3 seconds, the Ubuntu runtime base pull took 117.8 seconds in parallel, and `jlink` took 7.4 seconds. Download and packaging in the single Maven invocation took 142.2 seconds, with a 136.5 MB resulting cache mount. A separate probe reused the builder image with an empty new Maven cache and spent 534.4 seconds packaging while the cold run was also active. Registry and Maven transfer rates varied between runs.

An explicit `--no-cache-filter build` evaluator image rebuild took 149.8 seconds including export. To verify artifact reuse independently of layer caching, a temporary Dockerfile ran a new Maven package step with `-o` and `RUN --network=none` against the populated mount. Packaging succeeded in 6.5 seconds wall time without image export.

The optimized sample command exited 0 with 50 calls, 100% confirmed and escalation F1, five reviews, zero errors and a verified invariant report. A read-only external corpus ran successfully in 4.0 seconds. A mounted malformed JSON corpus exited 1. Before and after reports for all 950 labeled calls matched exactly after excluding run timestamps, including each split's metrics and the policy revision. The optimized full run reported `VERIFIED` with zero evaluation and benchmark errors. It retained 75.0% confirmation F1 on the held-out split and 81.8% on the adversarial split.

## Regression tests and behavior

| Check | Result |
| --- | --- |
| Java 21 and MySQL | `clean verify` passed 96 tests with zero failures, errors or skips, including the MySQL 8.4.13 Testcontainers integration. |
| Frontend | Nine Vitest tests passed and the production build succeeded. |
| Docker deployment | Compose validation passed. The revised backend build started with the existing frontend image and an isolated MySQL volume. All three services were healthy. Flyway applied V1, and the Nginx origin served API health, dashboard, reports and audit data. |
| Browser | Both unchanged Playwright tests passed against the production Nginx stack in 44.0 seconds. The tests covered STANDARD safe and critical audits, disabled HYBRID, CSV and JSON uploads, history and evidence, reviews, and route refresh. |
| Persistence | Seven audits, the critical CSV finding and the reviewer resolution survived restarts of MySQL and the backend. |
| Opt-in HYBRID | The backend reached the existing host `qwen2.5:1.5b` from Docker. The safe probe went to review with a false POL-001 allegation. The explicit threat retained the Java POL-001 violation after the model response was rejected as invalid. |
| Protected files | SHA-256 comparisons matched all 156 baseline entries, covering application source, tests, datasets, historical reports, the POM and Compose configuration. |

## Reproduce

Run either command independently from the repository root.

```sh
docker compose run --build --rm evaluator
docker compose up --build
```

Use a separate builder and Compose project for a fresh measurement. This PowerShell example starts with empty application build layers and Maven cache. Its wall time excludes builder provisioning. Repeat from the stopwatch line with the same builder for a warm-cache measurement.

```powershell
$project = 'voiceguard-timing-' + [Guid]::NewGuid().ToString('N').Substring(0, 12)
docker buildx create --name $project --driver docker-container --driver-opt default-load=true
docker buildx inspect --bootstrap $project
$env:BUILDX_BUILDER = $project
$env:COMPOSE_PROJECT_NAME = $project
$timer = [System.Diagnostics.Stopwatch]::StartNew()
docker compose run --build --rm evaluator
$evaluatorExit = $LASTEXITCODE
$timer.Stop()
"Elapsed seconds $($timer.Elapsed.TotalSeconds), exit $evaluatorExit"
```

For the existing-image measurement, run `docker compose run --rm evaluator` against the same project. The [README](../README.md) includes the external read-only corpus and extended evaluator commands.

## Optional GHCR release

The local workflow only runs on manual dispatch. Verification uses the exact selected commit and a read-only repository token. It runs the Java and MySQL suites, frontend tests and build, a real network-disabled sample evaluation, and Playwright against the Compose stack. A separate publication job requires `publish=true` and a version. It checks and loads the verified image archive, publishes version and Git SHA tags, then records their common immutable digest. The local check parsed the workflow, validated its action pins and checked all nine shell steps with `bash -n`. Live GitHub execution and a GHCR cold pull are pending. [Local release workflow](../.github/workflows/evaluator-release.yml)

A local Docker save and load retained the tested image ID. The archive was 141.2 MB. It was measured on local storage and remains outside Git.

## Repository preparation

The changes are in `Dockerfile`, `.gitignore`, `.github/workflows/evaluator-release.yml`, `README.md`, `SUBMISSION.md`, `docs/IMPLEMENTATION_PLAN.md`, `docs/AI_ASSISTANCE_LOG.md`, and this report. Checks covered environment files, credential locations, IDE settings, temporary logs and builds, model weights, and local database data. Required datasets, reports and environment templates remain eligible for Git. Submission identity, repository URL, target commit and release publication are pending.
