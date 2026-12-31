# Planner evaluation

How well does the app choose what to learn? This compares its planner with plainer ways of choosing words
and reviews, using **simulated learners**. The results describe the model below, not people: no study with
real learners has been run.

## Method

The simulation runs the app's own planner, lesson rules, FSRS-6 scheduler and evidence reducer on the
packaged vocabulary. Only the answers come from the model. Every strategy gets the same learner, the same
words, the same lesson format for new words and the same minutes a day; a day's time is never exceeded.
Each learner studies for 30 days and is tested seven days later without further study. Code:
`android/app/src/test/java/com/arashsajjadi/vocabsprig/learning/simulation/`.

| Strategy | New words | Reviews |
|---|---|---|
| Fixed order | List order | On days 1, 3, 7, 14 and 30 |
| Most frequent first | By frequency band | On set days |
| Topic by topic | One topic after another | On set days |
| Spaced repetition | List order | FSRS (as the app) |
| Choice without checks | The app's theme and level choice | FSRS |
| **The app** | Theme and level choice, each word checked first and taught only if unknown | FSRS |

The learner model: each word has a difficulty (its frequency band plus noise); a learner knows it
beforehand with a probability that falls with difficulty and rises with ability, separately for recognising
and producing it, per topic. Learned words are forgotten exponentially with a half-life that grows with
successful retrieval, more when the retrieval was harder, little when repeated at once; a miss followed by
the answer counts as a short study; choice questions can be guessed (25%) and anything can be marked wrong
by a slip (8%). Some words are unusually hard for a learner. This differs in form from FSRS on purpose, so
the scheduler is not judged by its own assumptions. The parameters are chosen, not fitted to data.

Reported: the expected number of words the learner could newly **produce** at the delayed test, teaching
spent on words already known, gains in weak topics, and how often a word the app credits as *retained* is
really produced.

## Results (30 runs per learner and strategy, 20 minutes a day)

Words newly producible at the delayed test:

| Learner | Fixed | Frequency | Topic | Spaced | No checks | The app |
|---|---|---|---|---|---|---|
| Beginner | 28 | 29 | 29 | 44 | 45 | 44 |
| Intermediate | 28 | 24 | 28 | 44 | 43 | 45 |
| Advanced | 25 | 11 | 23 | 41 | 40 | **44** |
| Strong academic vocabulary | 28 | 22 | 28 | 44 | 42 | 45 |
| Uneven topic knowledge | 28 | 21 | 27 | 44 | 44 | 45 |
| Recognises well, produces little | 30 | 32 | 31 | 46 | 47 | 47 |
| Forgets quickly | 8 | 7 | 8 | 10 | 10 | 10 |
| Many stubborn words | 22 | 19 | 22 | 33 | 31 | 34 |
| Irregular schedule | 10 | 8 | 10 | 14 | 14 | 15 |
| Overlapping collections | 27 | 25 | 28 | 45 | 44 | 45 |

Words taught although the learner could already produce them:

| Learner | Fixed | Frequency | Spaced | No checks | The app |
|---|---|---|---|---|---|
| Intermediate | 4 | 30 | 2 | 10 | 1 |
| Advanced | 23 | 79 | 14 | 20 | 2 |
| Uneven topic knowledge | 7 | 39 | 4 | 8 | 1 |

- Spaced, FSRS-scheduled reviews produce about 1.5 times as many words as reviews on set days.
- Against spaced repetition in list order the app is within one word for most learners, not clearly
  different from zero. It is ahead for the advanced learner (+2.7 ± 1.3), because it skips what is already
  known, and slightly for the learner with many stubborn words (+1.9 ± 1.5). For a beginner, whose list
  holds almost nothing known, the checks cost about what they save.
- Weak topics of the uneven learner: 9.3 words with the app, 9.3 with list-order spacing, 17.8 with the
  app's choice without checks. The app's level checks cost more here than they save, and its figure varies
  widely between runs (± 2.6, against ± 0.3 for list order).
- A word the app credits as retained is produced at the delayed test with probability about 0.77 (0.64 with
  an irregular schedule).
- Assessment errors matter little: slips between 2% and 20% change the gain by at most 4%, and a placement
  two levels off by about 1%.

## One month, and the 1,200-word goal

| Minutes a day | Words taught | Newly producible | Credited retained | Study seconds per word |
|---|---|---|---|---|
| 30 | 110 | 64 | 78 | 481 |
| 60 | 221 | 131 | 160 | 481 |
| 90 | 335 | 198 | 241 | 478 |
| 120 | 451 | 269 | 331 | 474 |

(The app's strategy, intermediate learner.) Under this model **1,200 new words in one month is not
realistic**: two hours a day teaches about 450. A new word costs about 475 to 480 seconds over the month,
checks and reviews included. The goal screen therefore assumes 480 seconds until the learner's own history
can be measured (at least 30 words over 7 study days).

## What the simulation changed

Running the app's code against these learners exposed four problems, now fixed with tests:

1. A word missed in a check but not taught, for example because the lesson stopped, was never offered
   again.
2. A block always had at least five words. With little time left, words were studied but not practised;
   the forgetful learner gained 8 words instead of 11. A short lesson or a collection lesson could also grow
   beyond what the learner chose.
3. Topic strength mixed choice questions, practice and just-taught answers and counted every repeat. It now
   counts unaided recall once per word and day, compared with other answers of the same kind and difficulty.
4. The goal check assumed 200 seconds per new word.

Every lesson ends with a piece of the learner's own writing or speech, falling back to one sentence when a
longer task does not fit. The model gives this no learning value, so at 30 minutes a day it costs about
five words a month.

The topic rule was chosen among variants partly by these results, so the weak-topic figures are not an
independent test of it.

## Limits

No interference between similar words, no effect of motivation or fatigue, no transfer from reading or
listening beyond a small rehearsal effect, fixed seconds per exercise type, and invented parameters. The
comparison is only as good as that model. Real effectiveness can only be shown by measuring learners, for
example with the delayed checks the app already records.

## Run it

```sh
VOCABSPRIG_SIMULATION=/tmp/out VOCABSPRIG_SIMULATION_SEEDS=30 \
  ./android/gradlew -p android :app:testDebugUnitTest --tests '*PlannerSimulationTest' --rerun
```

This writes `planner-simulation.md` (every learner and measure) and a CSV of all runs. Without the variable,
the test only checks that the planner wastes less on known words than a fixed list.
