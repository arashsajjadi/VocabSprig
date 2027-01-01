# What the app measures, and what it does not

VocabSprig keeps three questions apart, in its code, its records and its reports. An answer to one of them is
never used to claim another.

| Question | How it is answered | What it changes |
|---|---|---|
| Where should I start? | A short, optional recognition check | The frequency band new words start from. Nothing else. |
| What have I retained? | Delayed checks and the weekly check, apart from practice, repeats and hints | Reports and review dates |
| Has my vocabulary grown? | Not measured. No validated benchmark is included. | Nothing. Progress shows counts of observed answers only. |

## The starting-point check

### Construct and population

It measures one narrow thing: whether a learner can pick the written English word that fits a written English
definition, out of four. That is receptive recognition of the link between form and meaning. It does not
measure recall, use, listening, speed, vocabulary size or a proficiency level. It is meant for adults learning
English at an intermediate or advanced level, such as people preparing for an English test.

It is an **internal, uncalibrated screener**. Its result is a place to start lessons, not a score.

### Items

The dataset builder writes one item per suitable meaning (exercise type E29), held apart from every lesson
exercise.

| Rule | Reason |
|---|---|
| Single words only: nouns, verbs, adjectives and adverbs | Phrases, idioms and phrasal verbs have no frequency evidence. |
| Frequency bands 2 to 5 ([difficulty.md](difficulty.md)) | The meanings kept for the most frequent words are mostly their less usual ones, so band 1 says nothing about their difficulty. |
| Four words with the same part of speech and register label, within one band and four letters of the answer | Grammar, register, length and frequency give no clue. |
| No synonym or closely defined word of the answer, no two options starting with the same five letters, and no option whose stem the definition uses | One defensible answer, and no clue from spelling. |
| At most one option on the answer's main topic, and then without shared definition words | Topic gives no clue. |
| Quarantined entries (`content/screen_quarantine.json`, if present) have no item | Ambiguous items are withdrawn, and the words are still taught. |

The build reports the number of items in each band. The current build has 5,224: 515, 1,617, 1,779 and
1,313 in bands 2 to 5. `dataset-builder/tests` and `audit_content.py` check the rules above.

### Which words are asked

The check draws from the whole catalogue, whatever the goal or chosen exam, and leaves out:

- every meaning of a word the learner has answered, studied, looked up or marked;
- words in the learner's own and imported lists;
- words already shown as a choice earlier in the same check.

Within the wanted band a word is picked at random, from a topic not yet asked while one is left. If no unmet
word remains, the check ends early and says so.

### Rules

- It starts in band 3, goes up after two correct answers in a row and down after a miss.
- It asks 12 to 24 questions and stops at ten minutes of answering time. There is no time limit per question,
  and time away from the app is not counted.
- No right or wrong is shown during the check.
- **I don't know** is a miss. **Skip** is missing data.
- A correct answer marked **I guessed** is missing data: it counts neither way. Marking is optional and never
  asked for. Guessing is never inferred from speed, and no points are deducted.
- The starting band is the highest with at least two correct answers that are at least half of its answers,
  and otherwise band 2. A band is judged only when at least half of the questions asked from it counted:
  answering only the words one knows says nothing about the rest.
- With fewer than six scored answers, or no band to judge (for example all skips, an early stop or one lucky
  pick) nothing changes.
- A word picked correctly is only provisionally recognised. On a later day it is asked in a sentence without
  choices, with its first letter shown. If that is right, it is asked once more without the letter, on another
  day, before the word can be left out of lessons.

The record keeps presented, scored, correct, "I don't know", guessed, skipped and assisted counts, and the
version of these rules (scoring version 2).

The band only orders new words, after the chosen topic and the goal: it puts the nearest bands first, and
easier words are still taught later. Nothing is scheduled, marked as known or mastered by the check.

A word answered wrongly or with “I don't know” is recorded as not yet known. If the goal or a chosen list
includes it, lessons teach it before other new words, so the first lesson can differ from the one shown
before the check, even when no band is suggested.

### How the rules behave

Made-up learners run through the real engine and content, 60 seeds each
(`PlacementSimulationTest`). Each knows a word of band *b* with probability 1 / (1 + e^(2.5 (b − a))), where
*a* is the band named, so they know half of the words of that band. This shows what the rules do with
assumed behaviour. It says nothing about how real learners behave, or about validity.

| Made-up learner | No suggestion | Band 2 | Band 3 | Band 4 | Band 5 | Questions | Counted |
|---|---|---|---|---|---|---|---|
| knows half of band 2, says “I don't know” | 0% | 100% | 0% | 0% | 0% | 12 | 12 |
| knows half of band 2, eliminates two and picks | 0% | 41% | 25% | 23% | 10% | 12 | 12 |
| knows half of band 2, eliminates and marks the guess | 0% | 91% | 8% | 0% | 0% | 12 | 8 |
| knows half of band 2, skips the rest | 100% | 0% | 0% | 0% | 0% | 23 | 1 |
| knows half of band 3, says “I don't know” | 0% | 51% | 48% | 0% | 0% | 12 | 12 |
| knows half of band 3, eliminates two and picks | 0% | 3% | 41% | 45% | 10% | 12 | 12 |
| knows half of band 3, eliminates and marks the guess | 0% | 26% | 73% | 0% | 0% | 12 | 9 |
| knows half of band 3, skips the rest | 100% | 0% | 0% | 0% | 0% | 23 | 3 |
| knows half of band 4, says “I don't know” | 0% | 0% | 48% | 51% | 0% | 12 | 12 |
| knows half of band 4, eliminates two and picks | 0% | 0% | 13% | 36% | 50% | 12 | 12 |
| knows half of band 4, eliminates and marks the guess | 0% | 0% | 21% | 76% | 1% | 12 | 10 |
| knows half of band 4, skips the rest | 61% | 0% | 13% | 25% | 0% | 20 | 5 |
| knows half of band 5, says “I don't know” | 0% | 0% | 1% | 40% | 58% | 12 | 12 |
| knows half of band 5, eliminates two and picks | 0% | 0% | 0% | 13% | 86% | 12 | 12 |
| knows half of band 5, eliminates and marks the guess | 0% | 0% | 0% | 21% | 78% | 12 | 11 |
| knows half of band 5, skips the rest | 0% | 0% | 0% | 26% | 73% | 12 | 8 |
| knows nothing, picks at random | 0% | 96% | 3% | 0% | 0% | 12 | 12 |
| knows nothing, skips everything | 100% | 0% | 0% | 0% | 0% | 23 | 0 |
| stops after five questions | 100% | 0% | 0% | 0% | 0% | 4 | 4 |

Fewest topics in a check that counted at least 6 answers: 6.

What this shows:

- Someone who says "I don't know" is almost always placed at their band or the one below. A band where they
  know exactly half is a boundary, so runs split between the two.
- Someone who rules out two choices and picks, without marking it, is often placed too high: in half or more
  of the runs for bands 2 to 4, sometimes by two or three bands. The optional mark removes most of that.
  Requiring three right answers in a band instead of two was considered; it places fewer of these too high,
  but more honest answerers one band low, and an early start costs less than it helps, so two remain.
- Someone who skips what they don't know is never placed above their band. Where they skip most questions,
  nothing is suggested.
- Picking at random places almost everyone in the easiest band. Skipping everything or stopping early
  suggests nothing.

No run scheduled a review or marked a word as known or mastered.

### What the questions look like now

The same 120 made-up checks (three goals, 40 seeds each) were run on 0.1.0-alpha.2 and on the current code,
answered by a learner who knows about half of the band 3 words and otherwise says “I don't know”. Shares are
of questions asked.

| Measure | alpha.2, first five | Now, first five | alpha.2, whole check | Now, whole check |
|---|---|---|---|---|
| Phrase or multiword answer | 16% | 0% | 14% | 0% |
| No frequency band | 16% | 0% | 14% | 0% |
| Band 1 | 4% | 0% | 6% | 0% |
| Band 2 | 42% | 46% | 45% | 48% |
| Band 3 | 34% | 50% | 29% | 46% |
| Band 4 | 4% | 4% | 6% | 6% |
| Noun | 43% | 54% | 43% | 52% |
| Verb | 29% | 34% | 31% | 29% |
| Adjective | 11% | 10% | 11% | 17% |
| Adverb | 2% | 2% | 3% | 2% |
| No register label | 89% | 92% | 87% | 91% |

A choice word appeared twice within one check in 76% of the alpha.2 checks and in none now. A second check on
the same profile asked none of the words answered in the first (0 of 489). Most meanings carry no register
label, so register is left unknown and nothing is inferred from it. Whether each question has only one
defensible answer can't be counted this way; it needs a human reviewer.

## Retention

Lessons teach before they ask. What is retained is shown by answers given later without help:

- delayed checks, grouped by how long the word had not been studied;
- the weekly check, a stratified random sample of words known before or retained, on sentences not seen;
- the review schedule (FSRS-6).

Recognition, recall with the first letters shown, unaided recall and sentences written by the learner are
counted separately, each as a number out of a number. A word known before teaching is kept apart from a word
learned here. Rates from different difficulty bands are not compared as if they were the same test.

## Limitations

- No item has been calibrated with learners. A frequency band is a rough guide, not a difficulty.
- The frequency of a spelling says little about a particular meaning of it.
- Four-choice recognition lets guessing raise results, and the optional mark catches only some of it.
- Definitions and items were written by models and checked by a second model and by rules. No qualified human
  reviewer has checked them. Model review does not establish validity.
- Band limits, the two-correct rule, the half-answered rule and the six-answer minimum are design choices.
- Nothing links a result to CEFR, CELPIP or any other test.

## Published instruments

Existing tests were considered before keeping an internal screener. None is included in the app.

| Instrument or study | What it shows | Why it is not used as the check |
|---|---|---|
| Updated Vocabulary Levels Test: Webb, Sasao & Ballance (2017), [doi:10.1075/itl.168.1.02web](https://doi.org/10.1075/itl.168.1.02web) | Receptive knowledge at the 1,000 to 5,000 word-family levels, 30 items a level, matching format, two forms | No licence to redistribute was found. A changed format would not keep its validation. |
| Vocabulary Size Test (Paul Nation and colleagues) | Receptive size across frequency levels, multiple choice | Redistribution rights were not confirmed. |
| Stoeckel, McLean & Nation (2021), [doi:10.1017/S027226312000025X](https://doi.org/10.1017/S027226312000025X) | Size and levels tests can overestimate, through guessing on meaning-recognition formats and the word-family assumption, and small samples are imprecise | The reason results here are called a starting point and nothing more. |
| Hui, Godfroid & Elgort (2025), *Applied Linguistics*, [doi:10.1093/applin/amaf037](https://doi.org/10.1093/applin/amaf037) | Timed and untimed word-knowledge measures were very highly correlated in their sample of 145 adults | The check is untimed per question and makes no claim about fluency. |

A translated, shortened, reversed or otherwise changed test does not inherit the original's validation.

## What validating the screener would take

Nothing below has been done.

1. A qualified reviewer checks a sample of items in every band for ambiguity, clues and register.
2. Consenting learners take the check and, separately, a published levels test under its authors' terms. The
   app sends no data, so results would be shared by the learners themselves.
3. Item facility and discrimination are examined, weak items are quarantined, and the agreement between the
   suggested band and the published test is reported with its uncertainty.
4. Any change to items or rules raises the scoring version and is checked again.
