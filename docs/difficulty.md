# How hard a word is

VocabSprig gives each word a **frequency band** from 1 (very common) to 5 (rare). It is a rough guide for
choosing what to teach next. It is not a proficiency level, and the app never shows a CEFR level derived from
it.

## Method

- The measure is how often the word and its forms occur in English film and television subtitles
  (OpenSubtitles 2018, from FrequencyWords), on the Zipf scale: log10 of occurrences per billion words.
  Where subtitles have no count, Google Books 2000–2019 is used instead.
- Bands: 1 is 5.0 or more, 2 is 4.3 or more, 3 is 3.6 or more, 4 is 2.9 or more, 5 is lower.
- Multiword expressions, including phrasal verbs, have no band. The planner treats an unknown band as one
  step from the learner's level.
- The band belongs to the spelling, not to one meaning: a rare meaning of a common word gets the common band.

The planner prefers words at or just above the learner's estimated band, and lets at most one word further
above into a set of checks. The starting-point check steps through bands 2 to 5 ([assessment.md](assessment.md)),
and some goals leave out bands that are too easy or too hard for them. A goal or a collection can override
frequency order.

## Why subtitles

Frequencies from subtitles predict how quickly native speakers process words better than older written
counts (Brysbaert & New, 2009). We checked the choice against the CEFR levels that language teachers have
assigned to words, using the CEFR-J 1.5 (A1–B2) and Octanove 1.0 (C1–C2) profiles, on 8,576 single-word
lemmas. A higher Spearman correlation means the frequency order agrees better with the level order.

| Measure | All words | B2 and above |
|---|---|---|
| Books | 0.624 | 0.416 |
| Subtitles | 0.744 | 0.508 |
| Mean of both | 0.719 | 0.497 |

Adding book frequency, the number of dictionary meanings or word length to subtitle frequency raised the
held-out correlation by at most 0.001, so no weighted combination is used.

How the bands fall against the levels:

| Band | Words | Mean level (A1 = 1) | A1 | A2 | B1 | B2 | C1 | C2 |
|---|---|---|---|---|---|---|---|---|
| 1 | 745 | 1.4 | 70% | 22% | 6% | 2% | 0% | 0% |
| 2 | 1,566 | 2.3 | 25% | 33% | 30% | 11% | 0% | 0% |
| 3 | 2,546 | 3.2 | 5% | 16% | 40% | 34% | 5% | 1% |
| 4 | 2,077 | 4.0 | 1% | 5% | 22% | 43% | 19% | 10% |
| 5 | 1,642 | 4.9 | 0% | 1% | 7% | 29% | 24% | 38% |

Each band spans several levels, so a band says little about any single word.

To reproduce these figures, with the source cache from `dataset-builder/candidates.py`:

```sh
python3 dataset-builder/validate_difficulty.py
```

## What a learner finds hard

Frequency explains only part of how hard a word is for second-language learners; other properties of the word
matter too (Hashimoto & Egbert, 2019). The app therefore relies on each learner's own answers as they come in:

- every meaning has its own memory, with a difficulty that the FSRS scheduler adjusts after each review;
- recognising and producing are tracked separately, and producing is the harder of the two (Laufer &
  Goldstein, 2004), so recognising a word never counts as being able to use it;
- words missed repeatedly are offered for extra practice.

These are estimates about one learner. No question in the app has been calibrated on a group of learners, so
there is no item response theory model and no adaptive test score. The starting check walks the bands and
reports a level for choosing words, not an ability measure.

## Not used

- **Age of acquisition** (Kuperman et al., 2012) describes when native speakers learn words, and we found no
  clear licence to redistribute the ratings.
- **Word prevalence** (Brysbaert et al., 2019) measures how many native speakers know a word. It was not
  tested.
- **Contextual diversity**, the number of contexts a word appears in, predicts native-speaker processing
  better than raw frequency (Adelman et al., 2006). FrequencyWords has only total counts, so it cannot be
  computed here.
- **Concreteness and word structure** were not tested.
- **CEFR levels** are used only for the check above. They cover only some words, describe spellings rather
  than meanings, and are expert judgments rather than measured difficulty.

## Limits

- Subtitles are mostly dialogue. Academic and formal words are rarer there than in books, so their bands may
  make them look harder than they are to a learner who reads widely.
- The check measures agreement with CEFR profiles, not with VocabSprig learners, who have not been studied.

## Sources

- Adelman, J. S., Brown, G. D. A., & Quesada, J. F. (2006). Contextual diversity, not word frequency,
  determines word-naming and lexical decision times. *Psychological Science, 17*(9), 814–823.
  [doi:10.1111/j.1467-9280.2006.01787.x](https://doi.org/10.1111/j.1467-9280.2006.01787.x)
- Brysbaert, M., Mandera, P., McCormick, S. F., & Keuleers, E. (2019). Word prevalence norms for 62,000
  English lemmas. *Behavior Research Methods, 51*, 467–479.
  [doi:10.3758/s13428-018-1077-9](https://doi.org/10.3758/s13428-018-1077-9)
- Brysbaert, M., & New, B. (2009). Moving beyond Kučera and Francis. *Behavior Research Methods, 41*(4),
  977–990. [doi:10.3758/BRM.41.4.977](https://doi.org/10.3758/BRM.41.4.977)
- Hashimoto, B. J., & Egbert, J. (2019). More than frequency? Exploring predictors of word difficulty for
  second language learners. *Language Learning, 69*(4), 839–872.
  [doi:10.1111/lang.12353](https://doi.org/10.1111/lang.12353)
- Kuperman, V., Stadthagen-Gonzalez, H., & Brysbaert, M. (2012). Age-of-acquisition ratings for 30,000
  English words. *Behavior Research Methods, 44*, 978–990.
  [doi:10.3758/s13428-012-0210-4](https://doi.org/10.3758/s13428-012-0210-4)
- Laufer, B., & Goldstein, Z. (2004). Testing vocabulary knowledge: Size, strength, and computer
  adaptiveness. *Language Learning, 54*(3), 399–436.
  [doi:10.1111/j.0023-8333.2004.00260.x](https://doi.org/10.1111/j.0023-8333.2004.00260.x)

The frequency data and the profiles are listed with their licences in
[THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md).
