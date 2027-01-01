# Content record

The vocabulary, lessons and tasks in the app are built from `dataset-builder/content/` by
`dataset-builder/build.py`. Every build writes its counts to `android/app/build/reports/content/`.

## What ships (content version 2026.12.1)

| Item | Count |
|---|---|
| Word meanings (senses) eligible for study | 6,325 |
| Words and phrases | 6,283 |
| Exercise items | 121,893 |
| Reading and listening passages | 78 |
| Writing and speaking tasks | 174 |
| Exam practice items (gaps, transformations, replies, dictation) | 84 |
| Minimal-pair items | 62 |
| Topics / goal profiles | 24 / 18 |

Frequency evidence comes from Google Books (CC BY 3.0) and OpenSubtitles (CC BY-SA 4.0) counts and
pronunciations from CMUdict (BSD-2); 959 senses have no frequency band (mostly phrases) and 157 have no
dictionary pronunciation. See
[THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md).

## How it was made

1,570 meanings, all passages and all tasks were written for this project with AI assistance, not copied from
dictionaries, coursebooks or test materials. The pictures of description tasks are original drawings made by
[code written for this project](../tools/art/scenes.py); their charts are drawn from the task's own figures. The other 4,755 meanings were written by a local language model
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
python3 dataset-builder/assign_ids.py         # stable ids for new items
python3 -m unittest discover -s dataset-builder/tests
```
