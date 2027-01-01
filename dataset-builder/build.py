#!/usr/bin/env python3
"""Build the packaged content database from the repository's authored sources and frozen evidence.

    python3 dataset-builder/build.py --config dataset-builder/configs/core.json

Deterministic: the same inputs give the same logical database (see the content digest in the report).
Standard library only. Exit status is non-zero on hard format errors or unregistered entries.
"""

from __future__ import annotations

import argparse
import collections
import json
import os
import pathlib
import random
import sqlite3
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))

from vsbuild import content, database, exercises, materials, phonetics, speech_lexicon  # noqa: E402
from vsbuild.registry import Registry, content_hash  # noqa: E402
from vsbuild.spellings import Spellings  # noqa: E402
from vsbuild.text import lookup_key, tokens  # noqa: E402

BANDS = ((5.0, 1), (4.3, 2), (3.6, 3), (2.9, 4), (0.0, 5))
CONTENT_VERSION = "2026.12.1"
FREQUENCY_EVIDENCE = {
    "subtitles": {"population": "English film and TV subtitles (OpenSubtitles 2018)", "modality": "spoken",
                  "sourceId": "frequencywords-2018"},
    "books": {"population": "English books 2000-2019", "modality": "written", "sourceId": "google-books-ngrams"},
}


def load_json(path: pathlib.Path):
    return json.loads(path.read_text(encoding="utf-8"))


def read_tsv(path: pathlib.Path) -> dict[str, list[str]]:
    table: dict[str, list[str]] = {}
    if path.exists():
        for line in path.read_text(encoding="utf-8").splitlines():
            if line and not line.startswith("#"):
                key, *values = line.split("\t")
                table[key] = values
    return table


def source_of(entry: content.Entry) -> str:
    """Machine-written entries (expand/accept.py) keep their own provenance."""
    return "vocabsprig.generated" if entry.origin.startswith("90-extended-") else "vocabsprig.original"


def band_of(zipf: float | None) -> int | None:
    if zipf is None:
        return None
    return next(band for threshold, band in BANDS if zipf >= threshold)


def pronunciation(lemma: str, pos: str, table: dict[str, list[str]]) -> str | None:
    words = tokens(lookup_key(lemma).replace("-", " "))
    found = []
    for word in words:
        options = table.get(word)
        if not options:
            return None
        found.append(phonetics.choose(options, pos) if len(words) == 1 else options[0])
    return " | ".join(found)


class Content:
    """Everything read from the repository, after the quality gates."""

    def __init__(self):
        content_dir, evidence = ROOT / "content", ROOT / "evidence"
        self.topics = load_json(content_dir / "topics.json")
        self.profiles = load_json(content_dir / "profiles.json")
        self.sources = load_json(ROOT / "sources" / "registry.json")["sources"]
        self.collections = load_json(content_dir / "collections.json")
        self.pairs = load_json(content_dir / "minimal_pairs.json")
        self.pronunciations = read_tsv(evidence / "pronunciations.tsv")
        # Subtitle frequency tracks human CEFR levels better than book frequency or their mean
        # (validate_difficulty.py); books stand in where subtitles have no count.
        self.frequency = {
            k: (float(v[2]), "subtitles") if len(v) > 2 and v[2] else (float(v[1]), "books")
            for k, v in read_tsv(evidence / "frequency.tsv").items()
        }
        self.spellings = Spellings.read(evidence / "spelling.tsv")
        self.pseudowords = [
            line for line in (evidence / "pseudowords.txt").read_text(encoding="utf-8").splitlines()
            if line and not line.startswith("#")
        ]
        self.entries, self.errors = content.read_entries(content_dir / "entries")
        self.errors += content.add_review(self.entries, content_dir / "review/sentences.jsonl")
        topic_ids = {t["id"] for t in self.topics}
        for entry in self.entries:
            content.validate(entry, topic_ids)
        self.errors += content.validate_set(self.entries)
        # Entries found misleading by the audit are withheld with their reason, like any other defective entry.
        withheld = json.loads((content_dir / "quarantine.json").read_text(encoding="utf-8"))
        unknown = set(withheld) - {e.key for e in self.entries}
        self.errors += [f"quarantine.json: unknown entry {key}" for key in sorted(unknown)]
        for entry in self.entries:
            if entry.key in withheld:
                entry.problems.append(f"withheld: {withheld[entry.key]}")
        screen = content_dir / "screen_quarantine.json"
        self.screen_withheld = json.loads(screen.read_text(encoding="utf-8")) if screen.exists() else {}
        self.errors += [f"screen_quarantine.json: unknown entry {key}"
                        for key in sorted(set(self.screen_withheld) - {e.key for e in self.entries})]
        # Identifiers follow the authored text, so the digests are taken before it is normalised.
        self.digests = {e.key: entry_hash(e) for e in self.entries}
        for entry in self.entries:
            entry.definition = lower_first(entry.definition)
        keys = {e.key for e in self.entries}
        surfaces = {e.key: e.surfaces for e in self.entries}
        profile_ids = {p["id"] for p in self.profiles}
        profile_tasks = {p["id"]: p["tasks"] for p in self.profiles}
        self.passages = materials.read_jsonl(content_dir / "passages")
        self.tasks = materials.read_jsonl(content_dir / "tasks")
        self.exam = materials.read_jsonl(content_dir / "exam")
        for where, raw in self.passages:
            self.errors += materials.check_passage(where, raw, topic_ids, keys, surfaces)
            self.errors += materials.check_exam_task(where, raw, profile_tasks)
        for where, raw in self.exam:
            self.errors += materials.check_item(where, raw, profile_tasks, keys)
            if raw.get("word") in self.pseudowords:
                self.errors.append(f"{where}: {raw['word']} is listed as a non-word")
        for where, raw in self.tasks:
            self.errors += materials.check_task(where, raw, topic_ids, profile_ids, keys)
        for profile in self.profiles:
            if any(not (x.get("title") and str(x.get("url", "")).startswith("https://")) for x in profile.get("links", [])):
                self.errors.append(f"profiles.json: {profile['id']} has a link without a title and an https address")
        for collection in self.collections:
            self.errors += [f"{collection['id']}: unknown item {k}" for k in collection["items"] if k not in keys]

    @property
    def clean_entries(self) -> list[content.Entry]:
        return [e for e in self.entries if not e.problems]


def lower_first(definition: str) -> str:
    """Definitions start in lower case, so that no choice stands out by its style; acronyms keep theirs."""
    if len(definition) > 1 and definition[0].isupper() and not definition[1].isupper():
        return definition[0].lower() + definition[1:]
    return definition


def profile_relevance(profile: dict, entry: content.Entry, band: int | None) -> int | None:
    if not set(entry.tags) & set(profile["tags"]):
        return None
    if band is not None and not profile.get("minBand", 1) <= band <= profile.get("maxBand", 5):
        return None
    wanted = set(profile["topics"])
    score = 1
    if entry.topics[0] in wanted:
        score += 2
    if set(entry.topics[1:]) & wanted:
        score += 1
    return score


def build(schema: pathlib.Path, assets: pathlib.Path, report_path: pathlib.Path | None) -> int:
    data = Content()
    if data.errors:
        for error in data.errors:
            print(f"error: {error}", file=sys.stderr)
        return 1
    registry = Registry(ROOT / "registry" / "ids.tsv")
    def level(entry: content.Entry) -> int | None:
        return None if " " in entry.lemma else band_of(data.frequency.get(lookup_key(entry.lemma), (None, None))[0])

    distractors = exercises.Distractors(data.clean_entries, level, lambda e: source_of(e) == "vocabsprig.original")

    rows: dict[str, list[dict]] = {name: [] for name in (
        "source", "topic", "profile", "lexeme", "word_form", "sense", "example", "collocation", "relation",
        "sense_topic", "profile_item", "search", "difficulty_evidence", "exercise", "passage", "collection",
        "collection_item",
    )}
    for source in data.sources:
        rows["source"].append({k: source[k] for k in (
            "id", "title", "revision", "url", "accessed", "license", "classification", "permittedUses", "changes")})
    for topic in data.topics:
        rows["topic"].append({"id": topic["id"], "title": topic["title"], "ordinal": topic["ordinal"]})

    sense_ids: dict[str, str] = {}
    lexemes: dict[tuple[str, str], str] = {}
    lexeme_rows: dict[tuple[str, str], dict] = {}
    seen_forms: dict[tuple[str, str], set[str]] = {}
    eligible: list[tuple[content.Entry, str, int | None]] = []
    quarantined: list[dict] = []
    missing_pronunciation, missing_band = [], []
    exercise_rows: list[dict] = []
    order = {}

    for entry in data.entries:
        if entry.problems:
            quarantined.append({"key": entry.key, "where": entry.origin, "problems": entry.problems})
            continue
        sense = registry.require("sense", entry.key, data.digests[entry.key])
        lexeme_key = f"{lookup_key(entry.lemma)}|{entry.pos}"
        lexeme = registry.require("lexeme", lexeme_key, content_hash(lexeme_key))
        sense_ids[entry.key] = sense.id
        generated = exercises.generate(entry, sense.id, distractors, data.spellings)
        if entry.key in data.screen_withheld:
            # Still taught; only its screening item was judged to have more than one defensible answer.
            generated = [g for g in generated if g["type"] != "E29"]
        types = {g["type"] for g in generated}
        if not {"E02", "E03", "E27"} <= types:
            quarantined.append({"key": entry.key, "where": entry.origin,
                                "problems": ["not enough unambiguous alternatives for a receptive item"]})
            del sense_ids[entry.key]
            continue

        arpabet = pronunciation(entry.lemma, entry.pos, data.pronunciations)
        zipf, corpus = data.frequency.get(lookup_key(entry.lemma), (None, None)) if " " not in entry.lemma else (None, None)
        band = band_of(zipf)
        if arpabet is None:
            missing_pronunciation.append(entry.key)
        if band is None:
            missing_band.append(entry.key)
        sort_key = len(order)
        order[entry.key] = sort_key

        key = (lookup_key(entry.lemma), entry.pos)
        if key not in lexemes:
            lexemes[key] = lexeme.id
            lexeme_rows[key] = {
                "id": lexeme.id, "lemma": entry.lemma, "lookup": key[0], "pos": entry.pos,
                "kind": entry.kind, "dialect": entry.dialect, "variants": [], "forms": [], "arpabet": arpabet,
                "ipa": phonetics.to_ipa(arpabet) if arpabet else None,
                "pronunciationSource": "cmudict" if arpabet else None,
            }
            rows["lexeme"].append(lexeme_rows[key])
            seen_forms[key] = set()
        # Senses of one word share its lexeme, so their spellings are merged.
        for field, values in (("variants", entry.variants), ("forms", entry.forms)):
            known = lexeme_rows[key][field]
            known.extend(v for v in values if v not in known)
        for form in [entry.lemma, *entry.forms, *entry.variants]:
            if lookup_key(form) not in seen_forms[key]:
                seen_forms[key].add(lookup_key(form))
                rows["word_form"].append({"lexemeId": lexeme.id, "lookup": lookup_key(form), "form": form})

        rows["sense"].append({
            "id": sense.id, "lexemeId": lexemes[(lookup_key(entry.lemma), entry.pos)], "revision": sense.revision,
            "definition": entry.definition, "usageNote": entry.note, "register": entry.register,
            "frame": entry.frame, "cefr": None, "band": band, "quality": "eligible", "calibrated": 0,
            "sourceId": source_of(entry), "sortKey": sort_key,
        })
        number = sense.id.rsplit(".", 1)[1]
        sentences = [("study", s) for s in entry.study] + [("practice", entry.practice)] + [
            ("evaluation", s) for s in entry.checks] + [("practice", s) for s in entry.review]
        for index, (role, sentence) in enumerate(sentences, 1):
            rows["example"].append({
                "id": f"vs.x.{number}.{index}", "senseId": sense.id, "role": role, "text": sentence.text,
                "answerStart": sentence.start, "answerEnd": sentence.end, "sourceId": source_of(entry),
            })
        for index, phrase in enumerate(entry.collocations, 1):
            rows["collocation"].append({
                "id": f"vs.co.{number}.{index}", "senseId": sense.id,
                "text": phrase.replace("{", "").replace("}", ""), "sourceId": source_of(entry),
            })
        for position, topic in enumerate(entry.topics):
            rows["sense_topic"].append({"senseId": sense.id, "topicId": topic, "isPrimary": int(position == 0)})
        rows["search"].append({
            "term": entry.lemma, "variants": " ".join([*entry.forms, *entry.variants]),
            "definition": entry.definition,
            "collocations": " ".join(c.replace("{", "").replace("}", "") for c in entry.collocations),
            "senseId": sense.id,
        })
        if zipf is not None:
            rows["difficulty_evidence"].append({
                "id": f"vs.d.{number}.zipf", "entityId": sense.id, "scope": "lemma", "measure": "frequency",
                "unit": "zipf", "value": round(zipf, 2), **FREQUENCY_EVIDENCE[corpus],
                "note": "Lemma frequency behind the difficulty band; not a sense or test level.",
            })
        for item in generated:
            exercise_rows.append(exercise_row(item, sense.revision, sense.id))
        eligible.append((entry, sense.id, band))

    lemma_index = {lookup_key(e.lemma): sid for e, sid, _ in eligible}
    senses_of: dict[tuple[str, str], list[str]] = {}
    for e, sid, _ in eligible:
        senses_of.setdefault((lookup_key(e.lemma), e.pos), []).append(sid)
    for entry, sense_id, _ in eligible:
        for synonym in entry.synonyms:
            # A spelling says nothing about which meaning is meant, so link only an unambiguous one.
            matches = senses_of.get((lookup_key(synonym), entry.pos), [])
            other = matches[0] if len(matches) == 1 else None
            if other and other != sense_id:
                rows["relation"].append(
                    {"fromSense": sense_id, "toSense": other, "type": "synonym", "sourceId": source_of(entry)})

    profile_counts = {}
    for index, profile in enumerate(data.profiles):
        rows["profile"].append({
            "id": profile["id"], "title": profile["title"], "provider": profile["provider"],
            "variant": profile["variant"], "version": profile["version"], "checkedDate": profile["checked"],
            "sourceUrl": profile["url"], "dialect": profile["dialect"], "family": profile["family"],
            "description": profile["description"], "limitations": profile["limitations"],
            "tasks": json.dumps(profile["tasks"]), "sortKey": index,
        })
        items = [(sid, profile_relevance(profile, e, band)) for e, sid, band in eligible]
        items = [(sid, score) for sid, score in items if score is not None]
        rows["profile_item"] += [{"profileId": profile["id"], "senseId": s, "relevance": r} for s, r in items]
        profile_counts[profile["id"]] = len(items)

    for collection in data.collections:
        rows["collection"].append({
            "id": collection["id"], "title": collection["title"], "description": collection["description"],
            "sourceId": "vocabsprig.original", "version": "1",
        })
        members = [sense_ids[k] for k in collection["items"] if k in sense_ids]
        rows["collection_item"] += [
            {"collectionId": collection["id"], "position": i, "senseId": s, "chapter": None}
            for i, s in enumerate(members)
        ]

    exercise_rows += passage_rows(data, registry, sense_ids, rows["passage"])
    exercise_rows += task_rows(data, registry, sense_ids)
    exercise_rows += exam_rows(data, registry, sense_ids)
    exercise_rows += recognition_rows(data, eligible)
    pair_items, rejected_pairs = materials.minimal_pairs(data.pairs, data.pronunciations)
    exercise_rows += pair_rows(pair_items, lemma_index)
    rows["exercise"] = exercise_rows

    out = assets / "content" / "content.db"
    for row in rows["lexeme"]:
        row["variants"], row["forms"] = json.dumps(row["variants"]), json.dumps(row["forms"])

    db, _ = database.create(out, schema)
    for table, table_rows in rows.items():
        database.insert(db, table, table_rows)
    database.insert(db, "meta", [{"key": "content_version", "value": CONTENT_VERSION},
                                 {"key": "sense_count", "value": str(len(eligible))}])
    # Further pages a provider publishes; kept here so that adding one needs no schema change.
    database.insert(db, "meta", [{"key": f"profile_links:{p['id']}", "value": json.dumps(p["links"])}
                                 for p in data.profiles if p.get("links")])
    digest = database.digest(db)
    database.insert(db, "meta", [{"key": "content_digest", "value": digest}])
    database.finish(db)
    (out.parent / "version.txt").write_text(digest + "\n", encoding="utf-8")
    spoken = {
        word: values[0]
        for table in ("evidence/cmudict-voice.tsv", "evidence/speech.tsv")  # Lesson words win.
        for word, values in read_tsv(ROOT / table).items()
    }
    voice = assets / "speech" / "lexicon.txt"
    voice.parent.mkdir(parents=True, exist_ok=True)
    words = [(row["lemma"], row["pos"], row["arpabet"]) for row in rows["lexeme"]]
    heteronyms = speech_lexicon.heteronyms(spoken, words)
    spoken.update((token, arpabet) for _, _, token, arpabet in heteronyms)
    voice.write_text(speech_lexicon.lexicon(spoken), encoding="utf-8")
    (voice.parent / "heteronyms.tsv").write_text(
        "".join(f"{lemma}\t{pos}\t{token}\n" for lemma, pos, token, _ in heteronyms), encoding="utf-8")

    screened = {row["senseId"] for row in exercise_rows if row["type"] == "E29"}
    by_type: dict[str, int] = {}
    for row in exercise_rows:
        by_type[row["type"]] = by_type.get(row["type"], 0) + 1
    topic_counts: dict[str, int] = {t["id"]: 0 for t in data.topics}
    band_counts: dict[str, int] = {}
    for entry, _, band in eligible:
        topic_counts[entry.topics[0]] += 1
        band_counts[str(band or "none")] = band_counts.get(str(band or "none"), 0) + 1
    report = {
        "contentVersion": CONTENT_VERSION,
        "contentDigest": digest,
        "entriesRead": len(data.entries),
        "eligibleSenses": len(eligible),
        "lexicalUnits": len(lexemes),
        "surfaceForms": len(rows["word_form"]),
        "quarantined": quarantined,
        "exercisesByType": dict(sorted(by_type.items())),
        "approvedExercises": len(exercise_rows),
        "primaryTopicCoverage": topic_counts,
        "bandCoverage": dict(sorted(band_counts.items())),
        "profileCoverage": profile_counts,
        "diagnosticItems": {"receptive": by_type.get("E02", 0), "productive": by_type.get("E03", 0),
                            "calibrated": 0},
        "screeningItemsByBand": dict(sorted(collections.Counter(
            str(band) for _, sid, band in eligible if sid in screened).items())),
        "screeningItemsWithheld": len(data.screen_withheld),
        "passages": len(data.passages),
        "productionTasks": len(data.tasks),
        "examItems": len(data.exam),
        "minimalPairs": len(pair_items),
        "rejectedMinimalPairs": rejected_pairs,
        "missingPronunciation": len(missing_pronunciation),
        "missingBand": len(missing_band),
        "databaseBytes": out.stat().st_size,
        "humanReviewed": 0,
    }
    if report_path:
        report_path.parent.mkdir(parents=True, exist_ok=True)
        report_path.write_text(json.dumps(report, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"content.db: {len(eligible)} eligible senses, {len(exercise_rows)} exercises, "
          f"{len(quarantined)} quarantined, digest {digest[:12]}")
    return 0


def entry_hash(entry: content.Entry) -> str:
    return content_hash({
        "lemma": entry.lemma, "pos": entry.pos, "definition": entry.definition,
        "study": [s.text for s in entry.study], "practice": entry.practice.text,
        "checks": [s.text for s in entry.checks], "collocations": entry.collocations,
        "forms": entry.forms, "chunks": entry.chunks, "err": entry.error_pair,
        **({"rev": [s.text for s in entry.review]} if entry.review else {}),
    })


def exercise_row(item: dict, revision: int, sense_id: str | None, *, passage: str | None = None,
                 profile: str | None = None) -> dict:
    return {
        "id": item["id"], "revision": revision, "type": item["type"], "partition": item["partition"],
        "contentFamily": item["family"], "senseId": sense_id,
        "senseIds": json.dumps(item["payload"].get("targets", [])), "passageId": passage, "profileId": profile,
        "channel": item["channel"], "modality": item["modality"],
        "payload": json.dumps(item["payload"], ensure_ascii=False, sort_keys=True),
        "payloadVersion": exercises.PAYLOAD_VERSION, "quality": "checked", "calibrated": 0,
    }


def item(identifier: str, kind: str, family: str, payload: dict, *, channel: str | None = None,
         modality: str = "text", partition: str = "practice") -> dict:
    return {"id": identifier, "type": kind, "channel": channel, "partition": partition, "family": family,
            "modality": modality, "payload": payload}


def passage_rows(data: Content, registry: Registry, sense_ids: dict[str, str], passages: list[dict]) -> list[dict]:
    out = []
    for _, raw in data.passages:
        record = registry.require("passage", raw["key"], content_hash(raw))
        number = record.id.rsplit(".", 1)[1]
        listening = raw["kind"] == "listening"
        targets = [sense_ids[k] for k in raw.get("targets", []) if k in sense_ids]
        passages.append({"id": record.id, "title": raw["title"], "text": raw["text"], "kind": raw["kind"],
                         "partition": "practice", "topicId": raw["topic"]})
        for index, question in enumerate(raw["questions"], 1):
            infer = question["type"] == "infer_word"
            sense = sense_ids.get(question.get("word")) if infer else None
            # Authors often list the answer first, so the order is shuffled, the same way on every build.
            order = list(range(len(question["options"])))
            random.Random(f"{raw['key']}|{index}").shuffle(order)
            payload = {"prompt": question["q"], "options": [question["options"][i] for i in order],
                       "correct": order.index(question["answer"]),
                       "explanation": question["why"], "targets": [sense] if sense else targets,
                       "questionType": question["type"], "skill": "listening" if listening else "reading"}
            kind = "E16" if infer else "E15"
            if raw.get("task"):
                payload["task"] = raw["task"]
            out.append(exercise_row(
                item(f"vs.q.p{number}.{index}", kind, f"{record.id}.q{index}", payload,
                     channel="receptive" if infer and sense else None, modality="audio" if listening else "text"),
                record.revision, sense, passage=record.id, profile=raw.get("profile")))
        summary = {"prompt": "Summarise the main points in your own words.", "points": raw["summary"],
                   "targets": targets}
        out.append(exercise_row(
            item(f"vs.q.p{number}.s", "E14", f"{record.id}.summary", summary,
                 modality="audio" if listening else "text"),
            record.revision, None, passage=record.id, profile=raw.get("profile")))
    return out


def exam_rows(data: Content, registry: Registry, sense_ids: dict[str, str]) -> list[dict]:
    """Practice items for exam task types. They belong to no word, so ordinary lessons never pick them."""
    out = []
    for _, raw in data.exam:
        record = registry.require("task", raw["key"], content_hash(raw))
        kind = raw["type"]
        rng = random.Random(raw["key"])
        targets = [sense_ids[k] for k in raw.get("targets", []) if k in sense_ids]
        payload = {"task": raw["task"], "targets": targets}
        if kind == "E01":
            options = [raw["word"], *rng.sample(data.pseudowords, 3)]
            payload["prompt"] = "Which one is a real English word?"
        else:
            options = list(raw.get("options", []))
            payload["prompt"] = raw.get("prompt", "Listen and type the sentence.")
        if options:
            correct = options[raw.get("answer", 0)]
            rng.shuffle(options)
            payload["options"] = options
            payload["correct"] = options.index(correct)
        for field in ("text", "audio", "accepted"):
            if field in raw:
                payload[field] = raw[field]
        if kind == "E11":
            payload["accepted"] = [raw["audio"]]
        payload["explanation"] = raw.get("why", raw.get("audio"))
        out.append(exercise_row(
            item(f"vs.q.{record.id.rsplit('.', 1)[1]}.item", kind, record.id, payload,
                 modality="audio" if "audio" in raw else "text"),
            record.revision, None, profile=raw["profile"]))
    return out


def task_rows(data: Content, registry: Registry, sense_ids: dict[str, str]) -> list[dict]:
    out = []
    for _, raw in data.tasks:
        record = registry.require("task", raw["key"], content_hash(raw))
        targets = [sense_ids[k] for k in raw.get("targets", []) if k in sense_ids]
        payload = materials.task_payload(raw, targets)
        out.append(exercise_row(
            item(f"vs.q.{record.id.rsplit('.', 1)[1]}.task", raw["type"], record.id, payload,
                 modality="speech" if raw.get("speakSeconds") else "text"),
            record.revision, targets[0] if targets else None, profile=raw.get("profile")))
    return out


def recognition_rows(data: Content, eligible: list) -> list[dict]:
    """E01: one real word among three vetted non-words."""
    out = []
    pool = data.pseudowords
    if len(pool) < 3:
        return out
    for index, (entry, sense_id, _) in enumerate(eligible):
        if " " in entry.lemma:
            continue
        rng = exercises._rng(sense_id, "e01")
        options = [entry.lemma, *rng.sample(pool, 3)]
        rng.shuffle(options)
        payload = {"prompt": "Which one is a real English word?", "options": options,
                   "correct": options.index(entry.lemma), "explanation": f"{entry.lemma}: {entry.definition}",
                   "targets": [sense_id]}
        out.append(exercise_row(
            item(f"vs.q.{sense_id.rsplit('.', 1)[1]}.e01", "E01", f"{sense_id}.word", payload, channel="receptive"),
            1, sense_id))
    return out


def pair_rows(pairs: list[dict], lemma_index: dict[str, str]) -> list[dict]:
    out = []
    for pair in pairs:
        first, second = pair["words"]
        sense = lemma_index.get(first) or lemma_index.get(second)
        rng = exercises._rng(first, second)
        spoken = rng.choice([first, second])
        payload = {"prompt": "Which word do you hear?", "audio": spoken, "options": [first, second],
                   "correct": [first, second].index(spoken),
                   "explanation": f"They differ in one sound: /{pair['phonemes'][0]}/ and /{pair['phonemes'][1]}/.",
                   "targets": [sense] if sense else [], "skill": "pronunciation"}
        out.append(exercise_row(
            item(f"vs.q.pair.{first}-{second}", "E20", f"pair.{first}-{second}", payload, modality="audio"),
            1, sense))
    return out


def has_fts4() -> bool:
    try:
        sqlite3.connect(":memory:").execute("CREATE VIRTUAL TABLE probe USING fts4(a)")
        return True
    except sqlite3.OperationalError:
        return False


def use_capable_interpreter() -> None:
    """Some Python builds (conda, for one) ship SQLite without FTS4. Switch to one that has it."""
    if has_fts4():
        return
    for candidate in (os.environ.get("VOCABSPRIG_PYTHON"), "/usr/bin/python3", "/usr/local/bin/python3"):
        if candidate and os.path.exists(candidate) and not os.environ.get("VOCABSPRIG_REEXEC"):
            probe = "import sqlite3; sqlite3.connect(':memory:').execute('CREATE VIRTUAL TABLE t USING fts4(a)')"
            if subprocess.run([candidate, "-I", "-c", probe], capture_output=True).returncode == 0:
                os.environ["VOCABSPRIG_REEXEC"] = "1"
                os.execv(candidate, [candidate, *sys.argv])
    raise SystemExit("This Python's SQLite lacks FTS4. Set VOCABSPRIG_PYTHON to an interpreter that has it.")


def main() -> int:
    use_capable_interpreter()
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--config", type=pathlib.Path, help="JSON with schema, assets and report paths")
    parser.add_argument("--schema", type=pathlib.Path)
    parser.add_argument("--assets", type=pathlib.Path)
    parser.add_argument("--report", type=pathlib.Path)
    args = parser.parse_args()
    paths = {"schema": args.schema, "assets": args.assets, "report": args.report}
    if args.config:
        config = load_json(args.config)
        unknown = set(config) - set(paths)
        if unknown:
            parser.error(f"unknown config keys {sorted(unknown)}")
        for name, value in config.items():
            paths[name] = paths[name] or (args.config.parent / value).resolve()
    if not paths["schema"] or not paths["assets"]:
        parser.error("give --config, or --schema and --assets")
    return build(paths["schema"], paths["assets"], paths["report"])


if __name__ == "__main__":
    sys.exit(main())
