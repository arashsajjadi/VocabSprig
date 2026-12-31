# Learning sources

VocabSprig accepts two kinds of added content: native `.lexpack` packages and plain word lists. Both are
treated as untrusted data. Nothing is added until the whole input has been checked and the learner
confirms, and a failed or cancelled step leaves the library as it was.

## Packages (`.lexpack`)

A package is a ZIP file with data only:

| Member | Content |
|---|---|
| `manifest.json` | identity, counts and the size and SHA-256 of every other member |
| `entries.jsonl` | one record per word meaning |
| `exercises.jsonl` | questions for those meanings (may be empty) |
| `collections.json` | named, ordered lists of meanings (may be empty) |
| `sources.json` | where the content came from and under which licence |
| `LICENSES/` | licence texts (`.txt`, `.md` or no extension) |
| `media/` | optional images and audio (`png`, `jpg`, `webp`, `wav`, `ogg`, `mp3`) |

The JSON Schemas are in `dataset-builder/schemas/`. They describe the format for authors. The app's parser
decides what is accepted: it refuses unknown fields, repeated keys, markup and hidden control characters.

### Manifest

`format` is `vocabsprig.lexpack` and `schema` is `1`. Required: `package_id` (a UUID, fixed for the life
of the package), `revision`, `title`, `locale` (English), `app_schema` (`min` and `max` that include 1),
`counts` (`entries`, `exercises`), `rights_record` (the `id` of one of the sources) and `members` (`path`,
`bytes`, `sha256` for every other file). `required_features` must be empty or absent, because this version
knows none. `optional_features` is ignored.

### Records

An entry needs `sense_id`, `lexeme_id`, `revision`, `lemma`, `kind`, `pos`, `definition`, `provenance` and
`quality`. Examples have a role: `study` sentences are shown, `practice` sentences are asked and
`evaluation` sentences are kept for later checks. A sentence may not be both.

An exercise needs `id`, `revision`, `sense_ids`, `type`, `purpose` (`practice`, `assessment` or
`verification`), `prompt` and `quality`. Each question must have one clear answer and must not show it.

A meaning can be tested only when its entry and questions are `checked` or `eligible` and it has both a
meaning-in-context question and a recall question (definition recall or gap). Anything else is installed
for looking up only.

An entry whose `sense_id` is a curriculum ID, with the same word and word class, is linked to the
curriculum word instead of being copied. The same ID with a different word is refused.

### Limits

The defaults are in `FormatPolicy`: 256 MiB packed, 1 GiB unpacked, 4,096 members, 1 MiB per JSONL record,
16 MiB per other data or licence file, 250,000 entries and 500,000 exercises. Installing needs free space
for about four times the unpacked size. Split larger content into several packages.

### Refusals

| Code | Reason |
|---|---|
| `not_a_package`, `corrupt_archive`, `unsupported_archive` | not a readable ZIP, damaged, or using encryption or another unsupported feature |
| `archive_too_large`, `expanded_too_large`, `too_many_members`, `record_too_large` | over a limit |
| `absolute_path`, `path_traversal`, `symlink` | a member name or type that could escape the package |
| `duplicate_member`, `confusable_member` | names that repeat or look alike |
| `nested_archive`, `script`, `unexpected_member`, `missing_member` | wrong content |
| `invalid_utf8`, `invalid_json`, `duplicate_key`, `invalid_field`, `unsafe_text` | unreadable or unsafe data |
| `unsupported_version`, `unknown_feature` | needs a newer app |
| `digest_mismatch`, `size_mismatch`, `count_mismatch`, `duplicate_id`, `broken_reference` | inconsistent |
| `rights_refused` | a source is `reference only` or `exclude`, or a licence text is missing |
| `invalid_exercise`, `held_out_leak` | a question without one clear answer, or a later-check sentence reused |
| `catalogue_conflict`, `revision_conflict` | clashes with curriculum words or an installed revision |
| `no_space` | not enough free storage |

Record problems are reported together (up to 50) so that an author can fix them in one pass.

### Official and personal packages

A package is official only when its ID, revision and manifest SHA-256 are listed in
`android/app/src/main/assets/trust/official_packs.json`. A checksum shows that a file is undamaged, not who
made it, so every other package is labelled personal. The list is empty today.

Source classifications a package may use: `bundle`, `separate licensed supplement` and
`user supplied locally`. Every source except user-supplied ones needs `license_file` under `LICENSES/`.

### Installing, updating and removing

Installing is one database transaction. A new revision of the same `package_id` replaces the old one, and
the same revision with different content is refused. Words that have learning history stay after an
update or removal, outside any list, so their reviews keep working. Licence names and attributions of
installed packages are shown under Library, My sources.

## Word lists

CSV or plain text in UTF-8 (a byte-order mark is fine), up to 2 MiB and 10,000 rows.

- CSV: a header row may name `word`, `pos`, `meaning`, `source`, `chapter` and `order` (common synonyms
  work). Without a header the columns are word, part of speech (optional), meaning.
- Text: one word or phrase per line, with an optional meaning after a tab, a spaced dash or `=`, or after a
  comma when most lines have one. Lines starting with `#` are skipped. Numbering and `(v.)` style word
  classes are read.

The preview shows matched, repeated, several-meaning, unreadable and new rows. These counts add up to the
rows of the file. The learner picks meanings for ambiguous rows (or leaves them to decide later), can fix
or leave out rows, and only then confirms. Unmatched words become private entries that are not tested until
the learner adds a meaning and marks it as checked. A later memory check needs a second sentence that was
never practised.

Each list is kept in original or adaptive order. Removing a list keeps study history; the learner can also
delete their own entries that are in no other list.

## Large lists on a computer

```sh
python3 dataset-builder/prepare_list.py my_list.csv --out ~/my-list
```

This matches every row against the curriculum and writes `report.csv` (one status per row),
`collections.json` in the original order, `pack.json` and commented drafts for new words. Ambiguous words
are listed with their candidate IDs and left for you to choose. Complete the drafts, then build the package
with `export_lexpack.py`. Keep your own lists outside the repository.

## Making packages

From authored entries (the format of `dataset-builder/content/entries`):

```sh
python3 dataset-builder/export_lexpack.py SOURCE_DIR --out pack.lexpack
```

`SOURCE_DIR` holds `pack.json` (`package_id`, `revision`, `title`, `locale`, `rights_record`, `sources`,
`licenses`), `entries/*.jsonl` and optionally `collections.json`. Entries that fail a quality gate are left
out and reported. `dataset-builder/tests/fixtures/pack_source` is an example.

The reference package from Open English WordNet (CC BY 4.0, counted in
[OEWN_CANDIDATES.md](OEWN_CANDIDATES.md)) is for looking words up only:

```sh
python3 dataset-builder/export_oewn_pack.py --out ~/oewn-reference.lexpack
```

It refuses to write inside the repository, is never bundled with the app and must not be committed. The
full release is about 185,000 meanings (8 MB packed, 70 MB unpacked); `--skip-capitalised` leaves out
names, acronyms and taxa, and `--limit N` makes a small trial package.

After changing the format or the validator, rebuild the test fixtures:

```sh
python3 dataset-builder/tests/make_lexpack_fixtures.py
```
