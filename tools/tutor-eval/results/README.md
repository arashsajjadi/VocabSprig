# Evaluation runs

Both runs used the same 1,700 cases and the same model (Gemma 4 E2B, LiteRT-LM 0.21.0) on a desktop GPU.
They are not phone measurements.

| Run | Prompts | First-try valid records (aim ≥99%) | Word use judged right (aim ≥90%) | Acceptable text "corrected" (aim ≤5%) |
|---|---|---|---|---|
| [1](2026-12-31-run1-prompts-2/report.md) | 2 | 95.8% | 83.5% | 5.8% |
| [2](2026-12-31-run2-prompts-3/report.md) | 3 | 95.7% | 82.0% | 5.4% |

Meaning preservation (aim ≥95%) is not established in either run: some corrections match no reference and
need a person to judge them.

- Run 1 was blind: nothing in the app had been tuned against these cases.
- Run 2 followed changes made after reading run 1's failures (naming regional varieties that need no
  correction, and telling the model why a record was rejected before it retries). It is not blind, and the
  differences between the runs are within the confidence intervals.
- Some failures come from the automatic key-word check being narrow (for example, "conclusion" where the
  check looks for "conclude"). The expected words are frozen, so the counts include them.

Three gates are not met and the fourth is unproven, so the model stays **provisional**: qualification is
pending, and it also needs measurements on Android phones.
