# Evaluation cases

Every case is a learner input plus what an acceptable answer must do. The Kotlin harness
(`../src/main/kotlin/eval/Cases.kt`) reads them; the file formats are documented at the top of each
file.

| Set | Size | Purpose |
|---|---|---|
| `*.txt` and `threads.json` here | 1,700 cases | the regression baseline (see `../README.md`) |
| `dev/` | small | tuning instructions; the only set prompts may be tuned on |
| `v2/` | 855 cases, 25 threads | comparing models; written for the advanced audience |
| `holdout/` | 296 cases, 8 threads | final check of the chosen model and prompts only |

`v2/` and `holdout/` were added on 31 December 2026. They concentrate on B1 to C2 English: subtle
article, preposition, tense and agreement errors; word choice, collocations and phrasal verbs; advanced
structures that are correct and tempt a false correction; regional variants; whole paragraphs;
ambiguous and awkward-but-correct input; follow-up threads and prompt-injection attempts. Levels are
the authors' estimates, not validated CEFR ratings.

## How the references were checked

AI-assisted, with no human validation. The cases were written with Claude, then a second Claude
context judged the items **without seeing the references** (`../review.py export`), and every
disagreement was settled against dictionaries and grammar references or by changing or removing the
item (`../review.py compare`). Author and reviewer are models of the same family, so they can share
blind spots; no teacher or linguist has checked these cases.

* `v2/`: all 845 items that have a reference answer were reviewed (practice requests and the threads
  were not). Real problems found: nine sentence or usage references where a careful reader could
  disagree (replaced), and about ten key-idea checks that were too narrow (widened). The review also
  found a grading bug that missed answers quoted in the reply; it is fixed in `Checks.kt`.
* `holdout/`: written by a separate context that had read the other sets for their format and to avoid
  repeating them, then reviewed blind by another context that had not seen it: 291 of 292 items agreed,
  the other was replaced and agreed on review (threads not reviewed). The developer has not read its
  text; test failures name holdout cases by ID only. Its author saw two summary lines of an earlier run's
  report during a search.

Three holdout items leave out natural corrections because the app's rewrite limit would refuse them, so
a model answering that way is marked wrong, as the app would treat it.

## Frozen sets

`v2.sha256` and `holdout.sha256` cover every ID, input and expectation; the harness test fails when a
set changes. Both were frozen before any model was run on them. A later change needs a reason, a new
digest in the same commit and a note here.

## Splits

`--split full` (the 1,700), `v2`, `holdout`, `dev`, `smoke` (first five per task, frozen) and
`screen` (from the 1,700: 60 cases of each sentence-judging task and 20 of each other task, evenly
spaced, for comparing many models quickly).
