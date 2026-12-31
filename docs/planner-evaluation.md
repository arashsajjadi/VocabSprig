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
| Beginner | 28 | 28 | 29 | 45 | 45 | 45 |
| Intermediate | 28 | 21 | 27 | 44 | 43 | 44 |
| Advanced | 24 | 5 | 21 | 40 | 39 | **44** |
| Strong academic vocabulary | 28 | 18 | 27 | 44 | 41 | 45 |
| Uneven topic knowledge | 28 | 18 | 26 | 44 | 42 | 44 |
| Recognises well, produces little | 31 | 30 | 31 | 46 | 46 | 48 |
| Forgets quickly | 8 | 7 | 9 | 11 | 11 | 11 |
| Many stubborn words | 22 | 17 | 22 | 33 | 32 | 34 |
| Irregular schedule | 10 | 6 | 10 | 14 | 14 | 15 |
| Overlapping collections | 28 | 23 | 27 | 45 | 43 | 46 |

Words taught although the learner could already produce them:

| Learner | Fixed | Frequency | Spaced | No checks | The app |
|---|---|---|---|---|---|
| Intermediate | 5 | 46 | 3 | 10 | 1 |
| Advanced | 28 | 101 | 19 | 22 | 2 |
| Uneven topic knowledge | 8 | 55 | 4 | 14 | 1 |

- Spaced, FSRS-scheduled reviews produce 1.6 times as many words as reviews on set days.
- The app matches spaced repetition in list order for most learners (paired differences of at most 1.5
  words, not clearly different from zero) and beats it clearly for the advanced learner (+4.3 ± 1.3), because it
  skips what is already known. For a beginner, whose list holds almost nothing known, the checks cost about
  what they save.
- Weak topics of the uneven learner: 12.5 words with the app, 9.3 with list-order spacing, 16.2 with the
  app's choice without checks.
- A word the app credits as retained is produced at the delayed test with probability about 0.75.
- Assessment errors matter little: slips between 2% and 20% change the gain by at most 5%, and a placement
  two levels off by about 1%.

## One month, and the 1,200-word goal

| Minutes a day | Words taught | Newly producible | Credited retained | Study seconds per word |
|---|---|---|---|---|
| 30 | 113 | 67 | 82 | 465 |
| 60 | 224 | 131 | 165 | 475 |
| 90 | 338 | 198 | 243 | 473 |
| 120 | 453 | 269 | 329 | 473 |

(The app's strategy, intermediate learner.) Under this model **1,200 new words in one month is not
realistic**: two hours a day teaches about 450. A new word costs about 450 to 475 seconds over the month,
checks and reviews included. The goal screen therefore assumes 450 seconds until the learner's own history
can be measured (at least 30 words over 7 study days).

## What the simulation changed

Running the app's code against these learners exposed four problems, now fixed with tests:

1. A word missed in a check but not taught, for example because the lesson stopped, was never offered
   again.
2. A block always had at least five words. With little time left, words were studied but not practised;
   the forgetful learner gained 8 words instead of 11. A short lesson or a collection lesson could also grow
   beyond what the learner chose.
3. Topic strength mixed choice questions, practice and just-taught answers and counted every repeat.
4. The goal check assumed 200 seconds per new word.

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
