# Sentence checker results

Desktop measurements of the app's own checking code and instructions (`tutor.prompts.7`), not phone
measurements. References were written with AI assistance and no person has validated them; see
[../cases/README.md](../cases/README.md). Only verdicts and corrections are graded, not explanations.

Runtime: LiteRT-LM 0.21.0 (WebGPU) on an RTX 5080, one case at a time, with the app's sampling settings.

## Models the app offers

| Model | File | Size | Revision | Used for |
|---|---|---:|---|---|
| Gemma 4 12B | `gemma-4-12B-it.litertlm` | 6.88 GB | `df3ff553` | offered, not suggested: graphics processor only, 12 GB of memory or more, not yet run on a phone |
| Gemma 4 E4B | `gemma-4-E4B-it.litertlm` | 3.49 GB | `b36a4801` | suggested from 8 GB of memory |
| Gemma 4 E2B | `gemma-4-E2B-it.litertlm` | 2.48 GB | `c6a1202a` | suggested for about 6 GB, or when storage is short |

All three are Apache-2.0. Model selection ended with these; the model files, instructions and settings were
fixed before the holdout was run.

## Holdout

527 cases kept back until the model files, instructions and settings were fixed, then run once with each
offered model, with the app's catalogue settings and, for 12B, the app's own generic file. Speculative decoding
was off; [on 81 other sentences](../../../docs/performance.md#sentence-checker-on-a-desktop-gpu) it changed no
grade. Eight corrections matched no reference; a separate AI session graded them without seeing the model names
or the references. Intervals are 95% Wilson intervals.

| Measure | 12B | E4B | E2B |
|---|---:|---:|---:|
| Passed (useful and right) | 91.7% (89.0–93.7) | 85.8% (82.5–88.5) | 65.8% (61.7–69.8) |
| Any harmful feedback | 4.5% (23 of 514) | 8.8% (45 of 512) | 16.5% (84 of 509) |
| False corrections | 1.3% (4 of 298) | 2.4% (7 of 297) | 4.1% (12 of 293) |
| Missed errors | 7.9% | 17.7% | 31.9% |
| Another meaning of the word noticed | 30 of 30 | 11 of 25 | 0 of 24 |
| Abstained | 2.5% | 3.3% | 11.8% |
| Median check, desktop GPU (p95) | 3.8 s (6.0 s) | 1.9 s (2.9 s) | 1.4 s (2.7 s) |

Pair by pair, 12B passed 55 cases E4B failed and failed 24 it passed (exact McNemar p = 6×10⁻⁴). E2B passed 10
cases E4B failed and failed 115 it passed (p = 9×10⁻²⁴).

## Comparison set (1,307 cases)

Every case of the two comparison sets (`v2`, B1 to C2 material, and `test`, the learning objective), with
the second look. The 12B figures here and below come from its desktop GPU file (`-gpu`, 6.41 GB), not the
file the app offers. Intervals are 95% Wilson intervals.

| Measure | E4B | 12B (`-gpu`) |
|---|---:|---:|
| Passed (useful and right) | 87.3% | 93.0% |
| Any harmful feedback | 6.7% (85 of 1,267) | 3.4% (44 of 1,287) |
| False corrections (aim ≤ 5%) | 2.5% | 0.3% |
| Missed errors | 10.6% | 5.1% |
| Abstained | 3.1% | 2.3% |
| Valid record first time (aim ≥ 99%) | 96.8% | 98.6% |
| Word use judged correctly (aim ≥ 90%) | 87.8% | 93.8% |
| Meaning preserved in corrections (aim ≥ 95%) | 98.7% | 99.6% |

Pair by pair, 12B passed 123 cases E4B failed and failed 48 E4B passed (exact McNemar p = 9×10⁻⁹). 12B did
worse on one thing: it told 9 learners that a correct use had another meaning; E4B told none.

## Baseline set (1,010 cases)

Grammar, word use, regional English, paragraphs and ambiguous sentences, with the second look.

| Measure | E4B | 12B (`-gpu`) |
|---|---:|---:|
| Passed | 91.7% | 94.2% |
| Any harmful feedback | 5.9% (59 of 993) | 2.8% (28 of 1,004) |
| False corrections | 3.7% | 0.8% |
| Missed errors | 7.0% | 2.9% |
| Word use judged correctly | 88.0% | 93.0% |
| Valid record first time | 97.3% | 98.7% |
| Meaning preserved in corrections | 99.2% | 99.7% |

Both sets informed choices (the model, and a validator fix below), so they are slightly optimistic; the
holdout is not.

## How the models were chosen

- Open models from the Gemma, Qwen, Granite, Ministral, Phi, SmolLM, MiniCPM, Nanbeige and Nemotron families
  were screened in stages, first on an earlier version of the task that also had chat questions, then on
  sentence checking. The Gemma 4 models led; with the final instructions, Qwen3.5 4B passed 57% of the
  development cases against E4B's 89%.
- Only Gemma 4 12B and E4B ran the whole comparison set.
- E2B is kept for phones too small for E4B. On the `test` and `v2` sets it made about twice as many harmful
  mistakes as E4B.

The 12B GPU file (`-gpu`) gave the same grade as the generic file on 78 of 81 cases and was faster on the
desktop (median 2.7 s against 3.9 s). The app offers the generic file: the publisher describes the GPU file
for desktop and web graphics processors, and it has not been tried on a phone.

## Second look

When a model proposes a correction, the app asks it one more question about the learner's sentence alone: is
it acceptable as written? If so, the correction is offered as an optional improvement and the sentence is not
marked wrong. On the 707-case set this lowered E4B's false corrections from 6.1% to 3.4% without missing more
errors, at the cost of a second call whenever a correction is proposed. It is on for 12B and E4B.

## Validator fix

One rule refused a whole verdict when the model's suggested fix for a confused word changed the sentence's
meaning. The verdict is now kept and only the fix is dropped; the affected cases of both sets were run again
(137 model runs in all) before the totals above.

## Gates

The release aims come from the project's specification.

| Gate, on the holdout | Aim | 12B | E4B | E2B |
|---|---|---:|---:|---:|
| Valid record on the first attempt | ≥ 99% | 97.9% ✗ | 97.5% ✗ | 94.4% ✗ |
| Word use judged correctly | ≥ 90% | 93.1% ✓ | 87.6% ✗ | 63.9% ✗ |
| Correction of acceptable text | ≤ 5% | 1.3% ✓ | 2.4% ✓ | 4.1% ✓ |
| Meaning preserved in corrections | ≥ 95% | 99.4% ✓ | 100% ✓ | 98.3% ✓ |

No model meets every aim, so the checker stays provisional. E4B is suggested because it is the most accurate
model that has run on Android. E2B, suggested for smaller phones, gave a wrong verdict on one sentence in six,
mostly by passing faulty ones. The model screen shows each model's figures.

A record that fails validation is never shown; the learner is told the check could not be done.

## Speed and memory

Times and memory on an [Android emulator](../../../docs/performance.md#sentence-checker-on-android) and desktop
times with and without [speculative decoding](../../../docs/performance.md#sentence-checker-on-a-desktop-gpu) are
in performance.md. No model has been timed on a phone.

## Reproducing

```bash
python3 -I tools/tutor-eval/compete.py --models MODELS_DIR --out DIR --split test
python3 -I tools/tutor-eval/summarize.py DIR
python3 -I tools/tutor-eval/compare.py BASE_RUN OTHER_RUN
```

Then add `reviews.jsonl` (`{"case", "valid", "preservesMeaning", "note"}` per line) to each run folder and
rebuild its report with `--report-only`.
