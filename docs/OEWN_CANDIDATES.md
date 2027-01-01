# Open English WordNet 2025: raw candidates

Counted by `python3 dataset-builder/count_oewn.py` from the pinned download (accessed 2026-12-31).
Licence: CC-BY-4.0, derived from Princeton WordNet (WordNet 3.1 licence).

These are **raw candidates**: records before any screening. None of them is eligible for lessons, because
the data has no learner definitions, checked examples, questions or held-out sentences. The app's eligible
words come only from the curriculum, written for the app or accepted by the
[expansion pipeline](VOCABULARY.md#writing-and-accepting-entries), and checked packages.

| Measure | Count |
|---|---:|
| Meanings (one word in one sense) | 185,129 |
| Lexical units (word and part of speech) | 135,909 |
| Written forms (lemmas) | 128,009 |
| Meaning groups (synsets) | 107,519 |
| Multiword lemmas | 52,913 |
| Capitalised lemmas (names, acronyms, taxa) | 17,272 |
| Meanings with an example that uses the word | 41,207 |

| Part of speech | Lexical units | Meanings |
|---|---:|---:|
| adjective | 21,635 | 30,179 |
| adverb | 4,489 | 5,601 |
| noun | 98,179 | 124,202 |
| verb | 11,606 | 25,147 |

Against the hand-written curriculum, before the expansion (same word and part of speech, phrasal verbs
compared as verbs):
1,205 of 1,528 curriculum units appear in the release.
198 of the rest are idioms, prepositions and other classes WordNet does not record.
134,077 units in the release are not in the curriculum.

The release offers far more raw candidates than the curriculum uses. Turning any of them into course words
still needs the whole pipeline: a clear learner definition, a verified example, questions with a single
correct answer and separate later-check sentences.

## Reference package

`dataset-builder/export_oewn_pack.py` turns the release into an optional, separately licensed
`.lexpack` for looking words up. Its entries are marked raw, have no questions and are never used in
lessons. It is not bundled in the app and must not be committed; see [LEXPACK.md](LEXPACK.md).

## Pinned files

Download from the URLs in `dataset-builder/sources/registry.json` into
`~/.cache/vocabsprig/sources/oewn-2025/download/`.

| File | Bytes | SHA-256 |
|---|---:|---|
| `english-wordnet-2025-json.zip` | 9,986,555 | `7d749f6e2c39e6970e4997839dcf6e42fd281f3c2fae0171d2192bae8cfa4b51` |
| `LICENSE.md` | 19,863 | `672cc8b5663e8dc74c4b07a9dcf477193853575b119908fd3dc0aeeb60a9dbbb` |
| `WNDB_License.txt` | 1,740 | `df30ec18fbabcdaf031b79ea026d3e6b959010cffe6dd7be9ac137822175b904` |
