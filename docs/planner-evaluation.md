# Planner evaluation

How well does the app choose what to learn? This compares it with plainer ways of choosing words and
reviews, using **simulated learners**. The results describe the model below, not people: no study with real
learners has been run.

## Method

The simulation runs the app's own planner, lesson rules, FSRS-6 scheduler and evidence reducer on the
packaged vocabulary. Only the answers come from the model. Every strategy gets the same learner, the same
words, the same lesson format for new words and the same minutes a day; a day's time is never exceeded.
Each learner studies for 30 days and is tested seven days later without further study. Each figure is a mean
of 10 runs. Code: `android/app/src/test/java/com/arashsajjadi/vocabsprig/learning/simulation/`.

| Strategy | New words | Reviews |
|---|---|---|
| Fixed | List order | On days 1, 3, 7, 14 and 30 |
| Frequency | Most frequent first | On set days |
| Topic | One topic after another | On set days |
| Spaced | List order | FSRS (as the app) |
| Typed check first | The app's choice of theme and level; each word asked as typed recall and taught if missed (version 0.1.0-alpha.1) | FSRS |
| **The app** | The app's choice of theme and level; taught first. Words picked out in the level check, or claimed, are recalled later | FSRS |

The learner model: each word has a difficulty (its frequency band plus noise); a learner knows it
beforehand with a probability that falls with difficulty and rises with ability, separately for recognising
and producing it, per topic. Learned words are forgotten exponentially with a half-life that grows with
successful retrieval, more when the retrieval was harder, little when repeated at once; a miss followed by
the answer counts as a short study; choice questions can be guessed and anything can be marked wrong by a
slip. Learner types differ in ability, learning and forgetting rate, guessing, listening, schedule, time,
interruptions and whether they use "I already know this". This differs in form from FSRS on purpose, so the
scheduler is not judged by its own assumptions. The parameters are chosen, not fitted to data.

## Results at 20 minutes a day

Words the learner could newly **produce** at the delayed test:

| Learner | Fixed | Frequency | Topic | Spaced | Typed check first | The app |
|---|---|---|---|---|---|---|
| Beginner | 30 | 31 | 28 | 50 | 51 | 50 |
| Intermediate | 30 | 20 | 28 | 50 | 50 | 50 |
| Advanced | 26 | 6 | 22 | 47 | 51 | 50 |
| Strong academic vocabulary | 30 | 18 | 28 | 50 | 52 | 52 |
| Uneven topic knowledge | 30 | 18 | 26 | 50 | 52 | 48 |
| Recognises well, produces little | 32 | 31 | 31 | 52 | 54 | 55 |
| Forgets quickly | 7 | 5 | 7 | 11 | 11 | 11 |
| Many stubborn words | 24 | 16 | 21 | 37 | 37 | 36 |
| Irregular schedule | 12 | 5 | 9 | 17 | 16 | 17 |
| Three overlapping collections | 30 | 20 | 28 | 50 | 52 | 51 |
| Reads well, mishears | 30 | 20 | 28 | 45 | 48 | 46 |
| Learns fast, forgets fast | 23 | 15 | 21 | 44 | 45 | 43 |
| Learns slowly, remembers well | 30 | 20 | 28 | 50 | 52 | 51 |
| Guesses rather than skips | 30 | 20 | 28 | 50 | 52 | 51 |
| Away ten days | 16 | 11 | 16 | 29 | 31 | 29 |
| Five minutes a day | 5 | 2 | 6 | 10 | 9 | 10 |
| Knows most of the list | 21 | 1 | 16 | 41 | 50 | 48 |
| Interrupted sessions | 5 | 6 | 5 | 53 | 54 | 54 |
| Never says "I already know this" | 30 | 20 | 28 | 50 | 51 | 49 |

Averaged over these learners:

| Measure | Spaced | Typed check first | The app |
|---|---|---|---|
| Words newly producible | 41.3 | 42.9 | 42.2 |
| Words the app credits as retained | 54.5 | 52.7 | 54.4 |
| Chance a credited word is produced at the test | 78% | 76% | 76% |
| Credited words more likely than not forgotten | 10% | 12% | 13% |
| Words taught that were already known | 5.4 | 1.2 | 3.6 |
| Reviews still due at the end of a day | 1.6 | 1.8 | 1.3 |
| Topics met | 4.6 | 9.7 | 14.1 |

What this says:

- FSRS-scheduled reviews produce about twice as many words as reviews on set days, whatever chooses them.
- **Teaching first costs a little against asking first**: 0.8 fewer words producible a month (± 0.2) and
  2.4 more words taught that were already known (± 0.3). It credits 1.8 more words as retained (± 0.3),
  leaves a smaller backlog and reaches more topics. The app teaches first anyway: a learner cannot type a
  word they have never seen, and the simulation does not model how discouraging it is to be asked to.
- Against spaced repetition in list order the app is about equal in words retained and slightly ahead in
  words producible (+0.9 ± 0.3). It is better for learners who already know much of a list and clearly
  broader in topics, including weak ones (uneven learner: 14 words gained in weak topics, against 9 for
  list order and 6 for asking first).
- The app's credit is somewhat less reliable than list order: 13% of credited words would more likely than
  not be forgotten a week later, against 10%. This is highest for learners with many stubborn words (17%).
  The retention rule is the same in all three; why the share differs has not been established.

## One month at other daily times

Intermediate learner, the app's strategy:

| Minutes a day | Words taught | Newly producible | Credited retained |
|---|---|---|---|
| 30 | 125 | 72 | 87 |
| 60 | 246 | 146 | 179 |
| 90 | 369 | 217 | 265 |
| 120 | 490 | 287 | 351 |

Spaced list order retains somewhat more at these times (94, 184, 279 and 365). Under this model **1,200
new words in one month is not realistic**: two hours a day teaches about 490. A new word costs about 440
seconds over the month, reviews included. Until the learner's own pace can be measured (at least 30 words
over 7 study days) the goal screen assumes 480 seconds, slightly on the careful side.

## Sensitivity to assessment error

| Setting | Already-known words taught | Newly producible | Credited retained |
|---|---|---|---|
| Slips 2% | 3.9 | 48.7 | 66.3 |
| Slips 8% (default) | 3.7 | 50.2 | 64.0 |
| Slips 20% | 4.7 | 46.1 | 53.2 |
| Level check two bands too low | 10.7 | 47.9 | 68.2 |
| Level check two bands too high | 0.1 | 50.8 | 61.7 |

## Limits

No interference between similar words, no effect of motivation or fatigue, no transfer from reading or
listening beyond a small rehearsal effect, fixed seconds per exercise type, and invented parameters. The
comparison is only as good as that model. Real effectiveness can only be shown by measuring learners, for
example with the delayed checks the app already records.

## Run it

```sh
VOCABSPRIG_SIMULATION=/tmp/out VOCABSPRIG_SIMULATION_SEEDS=10 \
  ./android/gradlew -p android :app:testDebugUnitTest --tests '*PlannerSimulationTest' --rerun
```

This writes `planner-simulation.md` (every learner and measure) and a CSV of all runs. Without the variable,
the tests only check that the planner wastes less on known words than a fixed list and copes with
interruptions.
