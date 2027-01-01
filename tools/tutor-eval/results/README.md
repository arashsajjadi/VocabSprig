# Sentence checker results

Desktop measurements of the app's own checking code and instructions (`tutor.prompts.7`, commit `996fff0`
unless noted), not phone measurements. References were written with AI assistance and no person has validated them; see
[../cases/README.md](../cases/README.md). Only verdicts and corrections are graded, not explanations.

Runtime: LiteRT-LM 0.21.0 (WebGPU) on an RTX 5080, one case at a time, temperature as in the app, with
another model generating text on the same GPU, so the times here are not performance figures.

## Models

| Model | File size | Revision |
|---|---:|---|
| Gemma 4 E4B (default) | 3.49 GB | `b36a4801` |
| Gemma 4 E2B (smaller phones) | 2.48 GB | `c6a1202a` |

## Comparison on the two frozen sets (without second look)

`test` is the 600-case learning-objective set, `v2` the 707-case B1 to C2 set. Intervals are 95% Wilson
intervals. Corrections that matched no reference were judged by a separate AI context that saw only the
sentence and the correction (no model names, no references): 13 of 26 unique corrections were rejected.

| Measure | E4B test | E2B test | E4B v2 | E2B v2 |
|---|---:|---:|---:|---:|
| Passed (useful and right) | 87.5% | 63.2% | 86.8% | 75.0% |
| Passed among definite answers | 92.8% | 75.6% | 89.8% | 80.4% |
| False corrections (aim ≤ 5%) | 1.8% | 0.8% | **6.1%** | 2.7% |
| Missed errors | 7.4% | 23.0% | 12.1% | 30.1% |
| Any harmful feedback | 4.0% | 8.8% | 10.2% | 18.9% |
| Abstained | 5.3% | 15.4% | 0.0% | 3.5% |
| Valid record first time (aim ≥ 99%) | 98.1% | 94.0% | 95.3% | 94.8% |
| Valid record after one retry | 98.8% | 97.1% | 96.7% | 96.6% |
| Word use judged correctly (aim ≥ 90%) | 87.5% | 63.2% | 87.9% | 67.9% |
| Meaning preserved in corrections (aim ≥ 95%) | 99.4% | 97.7% | 98.3% | 98.2% |

## Second look (on for E4B)

Most of E4B's false corrections on `v2` were plain-language edits of correct but wordy sentences, such as
replacing "due to the fact that" with "because". When E4B proposes a correction, the app now asks it one more
question about the learner's sentence alone: is it acceptable as written? If so, the correction is offered as
an optional improvement and the sentence is not marked wrong. Measured on `v2` (commit `7a594bd`; E2B
already met the false-correction aim and was not measured this way):

| E4B on v2 | Without | With second look |
|---|---:|---:|
| Passed (useful and right) | 86.8% | 86.8% |
| False corrections (aim ≤ 5%) | 6.1% | 3.4% (10 of 297) |
| Missed errors | 12.1% | 12.1% |
| Any harmful feedback | 10.2% | 9.1% (62 of 684) |
| Abstained | 0.0% | 1.2% |

The price is a second model call whenever a correction is proposed (median check time about a quarter
longer in these runs).

## Gates

The release aims come from the project's specification. With the default E4B model as shipped:

- **Met:** meaning preservation (98.3% and 99.4%); false corrections (1.8% on `test` without the second
  look, 3.4% on `v2` with it).
- **Not met:** structurally valid records on the first attempt (95.3% to 98.1%, aim 99%); word use judged
  correctly (87.5% to 87.9%, aim 90%).

A record that fails validation is never shown; the learner is told the check could not be done.

E4B stays the default because it passes more cases and gives less harmful feedback than E2B on both sets.
E2B is offered to phones with too little memory for E4B.

## Reproducing

```bash
python3 -I tools/tutor-eval/compete.py --models MODELS_DIR --out DIR --split test
python3 -I tools/tutor-eval/summarize.py DIR
```

Then add `reviews.jsonl` (`{"case", "valid", "preservesMeaning", "note"}` per line) to each run folder and
rebuild its report with `--report-only`.
