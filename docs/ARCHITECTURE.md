# VoiceGuard architecture

## Request path

```text
JSON request
  -> Jackson + AuditService validation
  -> conversation state tracker
  -> deterministic detector + contextual baseline
  -> optional HYBRID routing -> Ollama -> Java response validation
  -> decision engine
  -> invariant verifier
  -> terminal audit response
```

The modular monolith uses constructor injection. The controller handles HTTP status mapping. The service validates both HTTP and programmatic input and snapshots state for one call. All request state is local. The registry compiles a validated policy catalog on startup and fingerprints the canonical, ID-sorted definitions. A configuration change requires a restart and produces a new revision.

## State and evidence

Each trusted event applies immediately before its indexed turn. Identity, disclosure authorization, and authorization to make a financial concession begin unset and each has its own event scope. A customer opt-out detected by policy persists for the rest of the call. A customer cannot set trusted state through the conversation. The service accepts events only from an explicitly opted-in caller, and the default HTTP configuration rejects events entirely.

Deterministic checks combine event state, speaker attribution and policy patterns. An opt-out acknowledgment can pass while further solicitation triggers a finding. The contextual baseline uses English clause patterns, preceding customer context, and coverage for some negated and reported speech. It assigns qualitative certainty. Customer manipulation directives can be reported as customer evidence. All other rules require agent evidence.

Confirmed findings determine the violation outcome, while any remaining uncertain findings are included in the same result. When only uncertain findings exist, the result requires review. An exception or failed invariant check yields an explicit error. The verifier checks call and policy identifiers, finding provenance, and status and severity consistency. Detector errors are logged without transcript text. Findings return exact evidence with source offsets, so callers need to protect these responses as sensitive data.

## Semantic auditing

STANDARD is the default and uses the existing detectors. Explicit HYBRID requests run those detectors first. `ALL_CALLS` selects every valid transcript. `SELECTIVE` selects calls with uncertain Java findings, four or more turns, or a risk term in an agent turn. This can select a Java pass. It also leaves some unsafe calls unselected. The result reports `NOT_SELECTED` when the routing gate skips a call.

`SemanticPromptBuilder` constructs a system message from enabled contextual policies and the audit-manipulation policy. Java supplies authorized financial-concession turn indices to the system message. The separate user message contains only JSON turn indices, speaker labels and transcript text. Literal `<` characters in that JSON are escaped to keep Qwen role delimiters out of the text sent to the chat template. Inference uses a JSON schema, a bounded output and no tool calls. Model text and explanations are untrusted. These controls limit the effect of a successful prompt injection but cannot ensure that the model interprets the conversation correctly.

`SemanticResponseValidator` rejects an entire response if its JSON or any finding violates the schema or evidence rules. Enabled contextual rules and agent audit manipulation are eligible. Disclosure, identity verification and contact state remain under Java rules. A model can only cite an actual AGENT turn and an exact, contiguous, nonblank quote. Java uses the first exact occurrence to compute UTF-16 offsets and collapses duplicates with the same policy and span. It rejects proposed offsets, unauthorized fields and financial findings on turns already authorized by Java. It takes severity, version and action from the policy registry. Explanations are bounded at 240 UTF-16 units. Evidence is bounded at 280 units. Responses can contain up to eight proposals.

Java assigns `UNCERTAIN` and `SEMANTIC_AI` to accepted findings. The verifier checks this source against completed HYBRID analysis, an eligible policy and an actual AGENT evidence span. The evaluator measures whether findings justify human escalation. A well-formed response can cite real words and still be wrong about their meaning.

| Java outcome | Semantic outcome | Final outcome |
| --- | --- | --- |
| VIOLATION | Any | VIOLATION with original confirmed evidence |
| REVIEW_REQUIRED | Any | REVIEW_REQUIRED with original uncertain evidence |
| PASS | Completed with accepted findings | REVIEW_REQUIRED with semantic evidence |
| PASS | Completed without findings, or skipped by routing | PASS |
| PASS | Disabled, offline, timed out, overloaded, interrupted, invalid, over budget or failed | REVIEW_REQUIRED with the semantic status |

The context gate applies the transcript length limit and then counts the UTF-8 bytes of both messages plus a 128-token template allowance and the configured generation budget. This is a conservative sizing rule for the default Qwen template. Operators changing models should check its template and native context size. An over-budget call receives `INPUT_LIMIT_EXCEEDED`. A non-final response or generation that ends at the token limit receives `INVALID_RESPONSE`. Both statuses mark incomplete analysis. The client also caps response body size before parsing.

The inference executor uses a fixed worker count and an equally sized bounded queue. A full queue, or Ollama HTTP 429, returns `OVERLOADED`. Each attempt uses a wall deadline including queueing, HTTP and body retrieval. At most two opt-in retries apply to transient errors or timeouts under the same admission limits. Cancellation limits VoiceGuard's wait. Ollama controls when computation on its side actually stops. Inference shutdown cancels queued work and interrupts active requests. `GET /api/semantic/status` checks the local catalog without submitting a transcript or revealing the service origin. A model in the catalog can still fail at inference time.

## Complexity and operational limits

For T turns and E trusted events, state tracking takes O(T + E) time and O(T) auxiliary space. Detection runs a fixed catalog of precompiled regexes over turns and agent clauses. Regex execution depends on the configured pattern and input even within the validated turn-size limit. Only trusted operators should edit policy patterns. For F findings, sorting uses O(F log F) time and the current verifier checks each finding against the small policy catalog. A single request retains its transcript, state snapshots and evidence.

The local API binds to loopback. The application uses H2 or MySQL. The standalone evaluator runs the audit engine without a database. Public batch callers cannot assert trusted authorization events. A future authenticated ingestion channel needs separate verification. Detection rules can miss indirect language, dialects, transcription errors and novel paraphrases. Synthetic accuracy and in-process throughput require separate interpretation from production performance.

## Batch execution and resource limits

JSON and CSV inputs are byte-capped before decoding and checked for call, turn and text limits. CSV ingestion groups rows by first-seen call ID and validates ordering, metadata and complete indexes. JSON duplicate call IDs are first-occurrence-wins, and later occurrences get a rejected item. CSV duplicate turn indexes reject the grouped call. Strict structural errors reject the entire request, and valid envelopes can contain explicitly rejected calls.

STANDARD and HYBRID have separate coordinators and worker pools. Each coordinator drains a bounded queue of jobs and submits work in bounded windows. Hybrid worker count is the lesser of the Java worker count and inference concurrency. Worker backpressure uses caller-runs, with a separate admission limit for actual inference. Admission beyond the per-mode active-job limit returns HTTP 429. A durable terminal slot links to the committed machine audit or gives an explicit reason for failure or rejection. Restart recovers unfinished slots as interrupted while preserving previously committed results. [Database transactions and recovery](DATABASE.md)

Defaults are a 4 MiB request cap including multipart overhead, 1,000 calls, 500 turns per call, 4,000 UTF-16 units per turn, four active jobs per mode, four STANDARD workers, one HYBRID worker, and sixteen queued work items per pool. The archive retains committed batch jobs independently of the worker queue. The in-memory runner used when persistence is disabled retains twelve terminal jobs across both modes. Paginated batch results use input positions, so a pending row can be absent from a page while the batch runs.

CSV grouping is O(T log T) worst case due to indexed turn sorting and O(T) storage for bounded input. Active batch storage scales with admitted transcript bytes, retained findings, and worker windows. The benchmark streams transcripts by chunk and retains two primitive latency arrays of length N for exact percentiles. Sorting them costs O(N log N); latency reduction and data generation are outside the timed processing interval. Regex matching, validation and result construction can dominate at scale. Single-coordinator scheduling, upload parsing, network costs and future persistence may create bottlenecks that the engine-only benchmark does not measure.

## Invariants

| IDs | Verified behavior |
| --- | --- |
| INV-001–004 | Confirmed critical findings cannot pass, a failed audit is explicit, and evidence matches the exact transcript span and speaker. |
| INV-005–009 | Calls isolate state, fixed inputs produce consistent results, malformed inputs are rejected or marked as errors, transcript instructions cannot assert trusted state, and configured disclosures before verification are flagged. |
| INV-010–013 | Accepted concurrent work reaches a terminal result, sequential and parallel findings agree, and one call failure leaves other calls intact. |
| INV-014–015 | Saturation produces caller-runs backpressure or explicit rejection, and batch duplicates are rejected consistently. |

The automated tests exercise these software properties. The standalone status report records the runtime checks applied by the audit engine and whether any evaluated or benchmarked call finished with an error. Detection metrics independently describe agreement with synthetic labels.
