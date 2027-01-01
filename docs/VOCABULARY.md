# Vocabulary sources and candidates

How the catalogue's words are found, filtered and measured. Lesson content is described in
[CONTENT.md](CONTENT.md). Exact files and digests are in
[`dataset-builder/sources/registry.json`](../dataset-builder/sources/registry.json).

## Sources

None of these is an official examination list. IELTS, CELPIP, TOEFL, PTE and the Duolingo English Test do
not publish one; relevance to their topics comes from the goal profiles and the academic and general lists.

| Source | Licence | What it represents | What it gives | Known limits |
|---|---|---|---|---|
| Open English WordNet 2025 | CC BY 4.0 | A lexical database grown from Princeton WordNet | Meanings, examples, synonyms, spelling and usage labels | Many rare and technical meanings; some dated examples |
| New General Service List 1.2 | CC BY-SA 4.0 | General English (Cambridge English Corpus sample) | 2,809 headwords ranked | High-frequency general words only |
| New Academic Word List 1.2 | CC BY-SA 4.0 | Academic texts and lectures | 957 headwords ranked | Academic register only |
| Business Service List 1.2 | CC BY-SA 4.0 | Business English | 1,744 headwords ranked | Business register only |
| TOEIC Service List 1.2 | CC BY-SA 4.0 | Workplace test texts (unofficial) | 1,250 headwords ranked | Not endorsed by the test's owner |
| NGSL-Spoken 1.2 | CC BY-SA 4.0 | Unscripted speech | 721 headwords ranked | Small |
| Octanove Vocabulary Profile C1/C2 1.0 | CC BY-SA 4.0 | Advanced learner vocabulary | 2,136 headwords with C1 or C2 | The publisher's levels, not an official CEFR judgement |
| CEFR-J Vocabulary Profile 1.5 | Free use with citation | Japanese school and university learners | A1 to B2 levels | Used only at build time, to leave elementary words out |
| Google Books 1-grams, 2000–2019 | CC BY 3.0 | Published books | Frequency by part of speech | Books only, with scanning errors |
| OpenSubtitles 2018 (FrequencyWords) | CC BY-SA 4.0 | Film and television subtitles | Spoken-style frequency | Dialogue; no part of speech |
| CMUdict | BSD-2-Clause | North American pronunciation | ARPAbet, shown as IPA | North American only |
| VocabSprig curriculum | Apache-2.0 | Written for this app | Full lessons | See [CONTENT.md](CONTENT.md) |

Considered and left out: the English Vocabulary Profile (restricted terms), EFLLex (non-commercial),
the Lancaster lists (no derivatives), Oxford and publisher lists (proprietary), and wordfreq, whose author
states that it is not licensed for use with generative AI. Earlier builds took frequencies from wordfreq;
they were replaced with the two counts above.

## Raw candidates

`python3 -I dataset-builder/candidates.py --out DIR` reads the pinned files and counts each step. A
candidate is one word or phrase with one part of speech. Raw candidates are not learning records.

| Step | Units left |
|---|---:|
| Raw units from WordNet and the lists (185,129 WordNet meanings) | 136,657 |
| Without proper names and acronyms | 118,920 |
| Words only, no digits or symbols | 118,288 |
| Longer than one letter | 118,253 |
| With a meaning free of slurs, obscenity and archaism | 117,272 |
| With usage evidence: a frequency count, a list, or an example for a phrase | 78,530 |
| After merging British and American spellings | 77,521 |

The 77,521 cleaned units carry 121,732 meanings; 6,922 are phrases, 1,700 of them phrasal verbs.

## Choosing words to teach

`dataset-builder/expand/select_words.py` picks candidates for intermediate and advanced learners who are not
already in the curriculum. Elementary words stay out of lessons: CEFR-J A1 and A2, other parts of speech of
such words without a level of their own, the first thousand of the New General Service List, the commonest
spoken words and anything at Zipf 5.3 or more. It chooses 10,221 units in four tiers, academic and advanced
lists first:

| Tier | What | Units |
|---|---|---:|
| A | New Academic Word List and Octanove C1/C2 | 2,672 |
| B | General, business and workplace lists | 3,208 |
| C | Phrasal verbs with an example | 942 |
| D | Other words between Zipf 3.0 and 4.6 with an example | 3,399 |

Choosing is not accepting. Each chosen unit still needs a learner definition and five sentences that pass
every gate before it enters lessons.

## Writing and accepting entries

The entries are written and judged on a desktop at build time; the app runs no writing model. The pipeline
is in `dataset-builder/expand/`.

1. `generate.py`: Qwen3.5 9B chooses the WordNet meaning most useful to the learner, writes a learner
   definition, seven sentences, collocations, related words, a register label and topics, and says whether
   the word is worth teaching at all.
2. `accept.py check`: rules remove an entry that the model judged not worth teaching, with a meaning that
   does not exist, a definition that uses the word, too few usable sentences or no usable collocation, and
   drop single sentences that are too short or long, repeated, rough or missing the word.
3. `verify.py`: Gemma 4 12B, a model of another family, judges the definition, the collocations and every
   sentence without seeing the writer's choices.
4. `accept.py write`: keeps an entry only if the definition and collocations passed and enough sentences
   did, with spare review sentences replacing failed ones. Related words are kept only if WordNet lists them
   for the chosen meaning, and a "formal" or "informal" label only if the second model gave the same one
   (`registers.py`).

Tiers A to C were written (6,822 units); tier D was not. Of these:

| Step | Entries |
|---|---:|
| Written | 6,822 |
| Passed the rules | 6,393 |
| Accepted after the second model | 4,755 (A 1,962, B 2,280, C 513) |

The rules removed 429: 129 not worth teaching, 127 with a meaning that does not exist, 92 with too few
usable sentences, 49 already in the curriculum, 20 without a usable collocation and 12 with an unusable
definition. Of the accepted entries, 1,432 keep at least one related word and 501 keep a register label.

**Quality, measured by sampling, not by a person.** An AI-assisted check of 60 random accepted entries found
2 loose or wrong definitions, essentially no grammar errors in the sentences, and a few odd collocations and
topic labels. It also found wrong related words in about 7 of 60 and some wrong "formal" labels, which led to
the two filters in step 4. The entries are marked in the app as machine-written and checked, not reviewed by
a person. `review_sentences.py` also added 2,806 review sentences, written and checked the same way, to 1,540
of the 1,570 hand-written entries.

## Coverage by goal

How many meanings each goal profile draws on. Goals share most of their words; a profile changes which
come first and which topics count, not only how many there are. The counts come from the content build
report and say nothing about an exam's own vocabulary.

| Goal | Meanings | Goal | Meanings |
|---|---:|---|---:|
| General English, custom | 6,325 | Cambridge C1 Advanced, Advanced vocabulary | 5,049 |
| IELTS General Training | 6,100 | IELTS Academic, PTE Academic | 4,954 |
| Oxford Test of English Advanced | 5,363 | Cambridge C2 Proficiency | 4,587 |
| TOEFL iBT, Duolingo English Test | 5,346 | Cambridge B2 First | 4,249 |
| Professional English | 5,340 | Oxford Test of English | 4,115 |
| CELPIP General, PTE Core | 5,338 | Academic English | 3,954 |
| | | Everyday English | 3,313 |
