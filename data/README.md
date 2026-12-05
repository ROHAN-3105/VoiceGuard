# Synthetic VoiceGuard data

Each `*-calls.json` file is an array of existing CallTranscript objects. Times are synthetic UTC timestamps, account details are synthetic placeholders, and identifiers belong to the corpus. The same-named `*-labels.json` file contains a separate array keyed by `callId`. Each label has `expectedStatus`, `expectedPolicyIds`, and `expectedSeverity`. A `REVIEW_REQUIRED` label records an uncertain outcome. The online audit engine receives transcripts without labels.

| Split | Calls | Pass | Violation | Review required |
| --- | ---: | ---: | ---: | ---: |
| Sample | 50 | 10 | 35 | 5 |
| Development | 200 | 60 | 120 | 20 |
| Held-out evaluation | 500 | 160 | 300 | 40 |
| Adversarial | 200 | 50 | 130 | 20 |
| Phase 5 challenge | 24 | 12 | 12 | 0 |

The six original smoke-test calls remain at the front of the sample split. The additional corpora use independently authored scenario families with fixed expected labels. There are 11 sample families, 20 development families, 25 held-out families, and 20 adversarial families. Variants change the opening exchange, context, synthetic agent and timestamp. Results share scenario patterns within a split, so records are correlated. The held-out set contains distinct authored families and phrasing, and its outputs were used for measurement. The data cover all eight policies across the splits and include multi-turn opt-outs, uncertain concessions, approved events, customer threats, legitimate legal references, and Unicode, punctuation and length variations. Synthetic scores do not establish production accuracy.

The Phase 5 challenge was authored and labeled before live evaluation, using new scenario families with paired safe controls. It covers indirect third-party intimidation, elliptical financial commitments, unsupported financial claims, discriminatory language and agent audit manipulation. It intentionally emphasizes semantic opportunities. Use the development set for changes to prompting and routing.

`invalid/` contains rejected input fixtures and stays outside labelled accuracy runs. `sample-upload.csv` demonstrates escaped quotes, commas, Unicode and a multiline field. CSV uploads require this exact header order.

```csv
callId,agentId,timestamp,turnIndex,speaker,text
```

Rows are grouped by call ID in first-seen order. Within a call, the indexes must be contiguous starting at zero, and agent IDs and timestamps must be consistent. CSV has no trusted-event columns. Batch and upload APIs reject JSON calls with trusted events. The standalone evaluator trusts structured events in an operator-selected local synthetic corpus.

Large stress workloads come from the Java `StressWorkload` generator. The seed and unsafe percentage control the generated sequence of scenario families. Its transcripts are created on demand in bounded chunks and are separate from these labelled files.
