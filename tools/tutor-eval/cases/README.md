# Evaluation cases

Every case is a learner sentence or paragraph plus what the app should tell the learner. The Kotlin
harness (`../src/main/kotlin/eval/Cases.kt`) reads them; the file formats are documented at the top of
each file.

| Set | Cases | Purpose |
|---|---|---|
| `*.txt` here | 1,010 | the regression baseline: grammar, word use, regional English, paragraphs, ambiguity |
| `dev/`, `objective/dev.txt` | 229 | tuning instructions; the only cases prompts may be tuned on |
| `v2/` | 707 | comparing models; B1 to C2 material for the advanced audience |
| `objective/test.txt` | 600 | comparing models on the learning objective |
| `holdout/`, `holdout-objective/` | 527 | the final check of the chosen model and instructions only |

The objective sets ask for a word with a given part of speech and meaning, and include correct use, the
word as another class or with another meaning, errors, both together, unclear sentences, sentences without
the word and attempts to instruct the checker. Levels and categories are the authors' estimates, not
validated CEFR ratings.

## History

The sets were written for this project on 31 December 2026; no BEA GEC, ERRANT or BLiMP data is used.
Later that day the model's role changed from a chat tutor to a sentence evaluator. The question, contrast,
collocation-question, practice-request and thread cases tested behaviour the app no longer has and were
removed, as were the ambiguous rows that expected a chat answer. The sentence cases are otherwise
unchanged. The objective sets were added for the new role, and the frozen digests renewed for these
reasons, before any model was run on them.

## How the references were checked

AI-assisted, with no human validation. The cases were written with Claude, and other Claude contexts
judged them **without seeing the references** (`../review.py export`); every disagreement was settled
against dictionaries and grammar references or by changing or removing the item (`../review.py compare`).
Author and reviewers are models of the same family, so they can share blind spots; no teacher or linguist
has checked these cases.

* `v2/`: every item with a reference answer was reviewed (845 at the time, chat cases included). Nine
  sentence or usage references where a careful reader could disagree were replaced.
* `holdout/`: written by a separate context that had read the other sets for their format and to avoid
  repeating them, then reviewed blind: 291 of 292 items agreed, the other was replaced. Its author saw two
  summary lines of an earlier run's report during a search.
* Objective sets: three separate reviewers judged every case blind. Nineteen disputable cases were then
  rewritten and checked only by their author.

The developer has not read the holdout text; test failures name holdout cases by ID only. Where the app
itself would refuse a natural correction (a rewrite, or one that drops the practised word), the reference
leaves it out, so a model answering that way is marked wrong, as the app would treat it.

## Frozen sets

`v2.sha256`, `test.sha256` and `holdout.sha256` cover every ID, input and expectation; the harness test
fails when a set changes. A later change needs a reason, a new digest in the same commit and a note here.

## Splits

`--split full` (the baseline), `v2`, `test`, `holdout`, `dev`, `smoke` (the first five cases of each
baseline file, frozen by `smoke.sha256`) and `screen` (from the baseline: 60 cases each of errors, valid
and usage and 30 of each other file, evenly spaced, for comparing many models quickly).
