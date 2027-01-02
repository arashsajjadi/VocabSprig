# Content record

The vocabulary, lessons and tasks in the app are built from `dataset-builder/content/` by
`dataset-builder/build.py`. Every build writes its counts to `android/app/build/reports/content/`.

## What ships (content version 2026.12.1)

| Item | Count |
|---|---|
| Word meanings (senses) eligible for study | 6,325 |
| Words and phrases | 6,283 |
| Exercise items, of 29 types | 133,351 |
| of which asked only by the starting-point check | 5,224 |
| Reading and listening passages | 78 |
| Writing and speaking tasks | 174 |
| Exam practice items (gaps, transformations, replies, dictation) | 84 |
| Minimal-pair items | 62 |
| Topics / goal profiles | 24 / 18 |

Frequency evidence comes from Google Books (CC BY 3.0) and OpenSubtitles (CC BY-SA 4.0) counts and
pronunciations from CMUdict (BSD-2); 960 senses have no frequency band (mostly phrases) and 158 have no
dictionary pronunciation. See
[THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md).

## How it was made

1,571 meanings, all passages and all tasks were written for this project with AI assistance, not copied from
dictionaries, coursebooks or test materials. One further meaning is withheld as misleading (see
[the audit](#audit)). The pictures of description tasks are original drawings made by
[code written for this project](../tools/art/scenes.py); their charts are drawn from the task's own figures. The other 4,754 meanings were written by a local language model
for meanings in Open English WordNet and accepted by a second model and rules; see
[VOCABULARY.md](VOCABULARY.md#writing-and-accepting-entries). Originality has not been checked with a
plagiarism tool.

## Automated checks

An entry that breaks a rule is quarantined and never reaches the app. The rules include: known parts of
speech, registers, tags and topics; a definition of sensible length that does not contain the answer; two
study sentences, one practice sentence and two held-back check sentences, each containing a listed form and
not repeating the word elsewhere; no near-duplicate or reused sentences; at least one collocation;
distractors that are not synonyms or forms of the answer; unique meanings; and, for passages and tasks,
target words that really appear and answer keys that are consistent. Wrong options are never duplicates of
the right definition or forms.

## Audit

`dataset-builder/audit_content.py` checks every exercise in a built database for defects a learner would
meet: a definition missing, using its word or over 160 characters; repeated or missing correct options; a
marked meaning that is not the word's; an answer visible beside its blank or in its question; a synonym
offered as a wrong word; an invented non-word that is real; sentence parts that cannot be arranged; a
correction that changes nothing; one sentence testing two words; and words that share a definition without
accepting each other when typed recall asks for it.

Run on 1 January 2027 over all 6,325 meanings and 133,351 items, these checks find nothing. What they had
found, and what changed:

| Found | Action |
|---|---|
| A quarter of meaning choices had the right definition styled unlike the others (capital first letter) | every definition now starts in lower case |
| 12 pairs of words shared a definition; typing the other word of some pairs was marked wrong | each now accepts the other and asks for the target; British and American spellings of one word accept each other |
| "bomber" was defined as a rare regional sandwich | withheld (`content/quarantine.json`) |
| Meaning choices offered near-synonyms, such as "make something less strong" beside "mitigate" | wrong meanings now pass the same closeness check as wrong words, and never push the same way (less, more, stop) as the right one |
| Gap and word choices offered rare or unlike words ("proprietary" as a noun), a clue in themselves | wrong options are drawn from the entries written for the app first, at a similar level |

Machine checks cannot judge whether a definition, example or distractor is right. That judgement comes
from the sampling below and from learners' reports, not from a person's review.

## Checked for 0.1.0-alpha.3

The build has 6,325 meanings and 133,351 exercises of 29 types. The new type is the starting-point check's
question, 5,224 of them, made by rules from the existing entries (see [assessment.md](assessment.md#items)).
`audit_content.py` found no defects in any type. No item was reviewed by a person.

## Checked for 0.1.0-alpha.2

The counts reported before this release (6,325 meanings, 121,893 exercises of 27 types, 4,755 machine-written)
were checked against the build: 6,325 meanings, 128,127 exercises of 28 types (the new type asks for a word with
four choices) and 4,754 machine-written meanings, since one accepted entry is withheld.

| What was checked | How | Coverage |
|---|---|---|
| The defects listed above, in every type | `audit_content.py`, automated | every meaning and item |
| Items as a learner meets them: the first lesson and later lessons and reviews | read on an emulator, AI-assisted | a few dozen items, mostly the first words taught |
| Quality of machine-written entries | AI-assisted sample, from the earlier release | 60 of 4,754 |

No item was reviewed by a person.

## Review status

- **Human review: none** (0 of 6,325 meanings).
- **Psychometric calibration: none.** Difficulty bands follow subtitle frequency; see
  [difficulty.md](difficulty.md).

## Known limitations

- Synonym lists are loose; some multiple-choice items may have a defensible second answer (they affect only
  practice, and every question can be reported).
- Canadian civic, traffic, tenancy and science facts come from general knowledge and were not checked
  against official sources; several vary by province.
- Usage and regional notes were not checked against a dictionary.
- Passages had no second reader, and invented names were not searched for.
- Task timings and length limits are the app's own settings, not official exam rules; only some model
  answers were proofread.
- Picture tasks use simple flat illustrations, not photographs; each scene can also be read in words.
- Repeat, dictation and lecture tasks are spoken by the phone's voice; without one, the text is shown.
- Polysemy levels are our own judgement.

## Rebuild and check

```bash
python3 dataset-builder/check_content.py      # every rule, per entry
python3 dataset-builder/audit_content.py android/app/build/generated/assets/buildDebugContent/content/content.db
python3 dataset-builder/assign_ids.py         # stable ids for new items
python3 -m unittest discover -s dataset-builder/tests
```
