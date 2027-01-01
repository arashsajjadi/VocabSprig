"""Invariants of the built content database.

    python3 -m unittest discover -s dataset-builder/tests
"""

from __future__ import annotations

import collections
import json
import pathlib
import sqlite3
import sys
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

import build  # noqa: E402
from vsbuild.content import parse_entry, validate_set  # noqa: E402
from vsbuild.exercises import _directions  # noqa: E402
from vsbuild.text import lookup_key  # noqa: E402

SCHEMA = ROOT.parent / "android/app/schemas/com.arashsajjadi.vocabsprig.data.content.ContentDatabase/1.json"


class CrossEntryRules(unittest.TestCase):
    def test_a_repeated_meaning_is_refused_even_after_a_different_one(self):
        def entry(key: str, definition: str):
            sentences = [f"The {{bank}} in story {key} number {n}." for n in range(5)]
            return parse_entry({"key": key, "w": "bank", "pos": "noun", "def": definition, "ex": sentences[:2],
                                "prac": sentences[2], "check": sentences[3:], "topics": ["nature"]}, key)

        entries = [
            entry("bank.noun.1", "a place that keeps and lends money"),
            entry("bank.noun.2", "the raised ground along the side of a river"),
            entry("bank.noun.3", "the raised ground along the side of a river or lake"),
        ]
        self.assertEqual(validate_set(entries), [])
        self.assertEqual([e.problems for e in entries], [[], [], ["same meaning as bank.noun.2"]])


@unittest.skipUnless(build.has_fts4(), "needs an SQLite with FTS4 (use the system python3)")
class BuiltContent(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.directory = tempfile.TemporaryDirectory()
        out = pathlib.Path(cls.directory.name)
        assert build.build(SCHEMA, out / "one", out / "one.json") == 0
        assert build.build(SCHEMA, out / "two", None) == 0
        cls.report = json.loads((out / "one.json").read_text())
        cls.db = sqlite3.connect(out / "one/content/content.db")
        cls.second_digest = (out / "two/content/version.txt").read_text().strip()

    @classmethod
    def tearDownClass(cls):
        cls.db.close()
        cls.directory.cleanup()

    def rows(self, query: str, *args):
        return self.db.execute(query, args).fetchall()

    def test_profile_links_are_packaged(self):
        value = self.rows("SELECT value FROM meta WHERE key = 'profile_links:celpip-general'")[0][0]
        self.assertEqual(["https://www.celpip.ca/score-comparison-chart/"], [x["url"] for x in json.loads(value)])

    def test_only_sources_cleared_for_bundling_reach_the_catalogue(self):
        cleared = {"Apache-2.0", "BSD-2-Clause", "CC-BY-3.0", "CC-BY-4.0", "CC-BY-SA-4.0", "SCOWL permissive licence",
                   "Apache-2.0; meanings chosen from Open English WordNet 2025 (CC BY 4.0)"}
        registry = json.loads((ROOT / "sources/registry.json").read_text())["sources"]
        sources = {s["id"]: s for s in registry}
        for source in registry:
            if source["classification"] == "bundle":
                self.assertIn(source["license"], cleared, source["id"])
        used = set()
        for table, column in (("sense", "sourceId"), ("example", "sourceId"), ("collocation", "sourceId"),
                              ("relation", "sourceId"), ("collection", "sourceId"),
                              ("difficulty_evidence", "sourceId"), ("lexeme", "pronunciationSource")):
            used |= {row[0] for row in self.rows(f"SELECT DISTINCT {column} FROM {table}")} - {None}
        self.assertIn("vocabsprig.original", used)
        self.assertEqual({"bundle"}, {sources[source]["classification"] for source in used}, used)

    def test_build_is_deterministic(self):
        self.assertEqual(self.report["contentDigest"], self.second_digest)

    def test_database_is_sound_and_matches_room(self):
        schema = json.loads(SCHEMA.read_text())["database"]
        self.assertEqual(self.rows("PRAGMA integrity_check")[0][0], "ok")
        self.assertEqual(self.rows("PRAGMA user_version")[0][0], schema["version"])
        identity = self.rows("SELECT identity_hash FROM room_master_table WHERE id = 42")[0][0]
        self.assertEqual(identity, schema["identityHash"])

    def test_only_withheld_entries_are_quarantined(self):
        withheld = json.loads((ROOT / "content/quarantine.json").read_text())
        self.assertEqual({q["key"] for q in self.report["quarantined"]}, set(withheld))

    def test_definitions_start_alike_so_no_choice_stands_out(self):
        capitalised = [d for (d,) in self.rows("SELECT definition FROM sense") if d[0].isupper() and not d[1].isupper()]
        self.assertEqual(capitalised, [])

    def test_every_eligible_sense_has_receptive_productive_and_delayed_items(self):
        for (sense,) in self.rows("SELECT id FROM sense WHERE quality = 'eligible'"):
            types = [t for (t,) in self.rows("SELECT type FROM exercise WHERE senseId = ?", sense)]
            self.assertIn("E02", types, sense)
            self.assertIn("E03", types, sense)
            self.assertEqual(types.count("E27"), 2, sense)

    def test_study_practice_and_delayed_sentences_are_separate(self):
        texts: dict[str, list[str]] = {}
        for sense, roles, sentences in self.rows(
                "SELECT senseId, group_concat(role), group_concat(text, char(10)) FROM example GROUP BY senseId"):
            counts = collections.Counter(roles.split(","))
            # Up to two further review sentences are practice ones too.
            self.assertEqual((2, 2), (counts["study"], counts["evaluation"]), sense)
            self.assertIn(counts["practice"], (1, 2, 3), sense)
            texts[sense] = sentences.split("\n")
        for sense, sentences in texts.items():
            self.assertEqual(len(sentences), len(set(sentences)), sense)

    def test_examples_mark_a_listed_form(self):
        forms: dict[str, set[str]] = {}
        for sense, form in self.rows(
                "SELECT s.id, f.lookup FROM sense s JOIN word_form f ON f.lexemeId = s.lexemeId"):
            forms.setdefault(sense, set()).add(form)
        for sense, text, start, end in self.rows("SELECT senseId, text, answerStart, answerEnd FROM example"):
            self.assertIn(lookup_key(text[start:end]), forms[sense], text)

    def test_choice_items_have_one_marked_option_among_distinct_ones(self):
        for identifier, payload in self.rows("SELECT id, payload FROM exercise"):
            item = json.loads(payload)
            if "options" in item:
                options = [lookup_key(o) for o in item["options"]]
                self.assertEqual(len(options), len(set(options)), identifier)
                self.assertTrue(0 <= item["correct"] < len(options), identifier)

    def test_a_wrong_meaning_does_not_push_the_same_way_as_the_right_one(self):
        """A choice such as "make something less strong" beside "make a harm less severe" has two answers."""
        query = ("SELECT e.id, e.payload FROM exercise e JOIN sense s ON s.id = e.senseId "
                 "JOIN lexeme l ON l.id = s.lexemeId WHERE e.type IN ('E02', 'E12') "
                 "AND l.pos IN ('noun', 'verb', 'adjective')")
        for identifier, payload in self.rows(query):
            item = json.loads(payload)
            right = _directions(item["options"][item["correct"]])
            for i, option in enumerate(item["options"]):
                if i != item["correct"]:
                    self.assertFalse(right & _directions(option), identifier)

    def test_answers_are_not_given_away(self):
        query = "SELECT id, payload, profileId FROM exercise WHERE type IN ('E06', 'E27')"
        for identifier, payload, profile in self.rows(query):
            item = json.loads(payload)
            self.assertRegex(item["text"], "__", identifier)
            for answer in item["accepted"]:
                # An exam gap may test a structure that repeats a small word, as in "as big as".
                if profile is None or len(answer) > 3:
                    self.assertNotIn(lookup_key(answer), lookup_key(item["text"]).split(), identifier)

    def test_articles_do_not_rule_collocation_options_out(self):
        for identifier, payload in self.rows("SELECT id, payload FROM exercise WHERE type = 'E10'"):
            self.assertNotRegex(json.loads(payload)["text"], r"(?i)\ban? _____", identifier)

    def test_search_index_finds_every_sense(self):
        indexed = {s for (s,) in self.rows("SELECT senseId FROM search")}
        self.assertEqual(indexed, {s for (s,) in self.rows("SELECT id FROM sense")})

    def test_no_wrong_choice_means_the_same_as_the_right_one(self):
        """Hand-written collocation choices (E10) offer near-synonyms on purpose: only one of them collocates."""
        synonyms = set(self.db.execute("SELECT fromSense, toSense FROM relation WHERE type = 'synonym'"))
        synonyms |= {(b, a) for a, b in synonyms}
        defined = dict(self.db.execute("SELECT definition, id FROM sense"))
        checked = 0
        for kind, sense, payload in self.db.execute("SELECT type, senseId, payload FROM exercise"):
            payload = json.loads(payload)
            options = payload.get("options") or []
            if kind not in ("E01", "E02", "E06", "E12") or not options:
                continue
            checked += 1
            wrong = [o for i, o in enumerate(options) if i != payload["correct"]]
            if kind == "E06":
                same = {lookup_key(w) for w in [*payload.get("synonyms", []), *payload["accepted"]]}
                self.assertEqual([], [w for w in wrong if lookup_key(w) in same], payload)
            else:
                self.assertEqual([], [w for w in wrong if (sense, defined.get(w)) in synonyms], payload)
        self.assertGreater(checked, 5000)

    def test_a_word_question_offers_four_words_with_one_defensible_answer(self):
        lemma = dict(self.rows("SELECT s.id, l.lemma FROM sense s JOIN lexeme l ON l.id = s.lexemeId"))
        synonyms = collections.defaultdict(set)
        for source, target in self.rows("SELECT fromSense, toSense FROM relation WHERE type = 'synonym'"):
            synonyms[lookup_key(lemma[source])].add(lookup_key(lemma[target]))
        items = self.rows("SELECT senseId, payload FROM exercise WHERE type = 'E28'")
        self.assertGreater(len(items), 0.95 * len(lemma))
        positions = collections.Counter()
        for sense, raw in items:
            payload = json.loads(raw)
            options = [lookup_key(o) for o in payload["options"]]
            answer = options[payload["correct"]]
            self.assertEqual(4, len(set(options)), sense)
            self.assertEqual(lookup_key(lemma[sense]), answer, sense)
            self.assertFalse(synonyms[answer] & set(options), sense)
            positions[payload["correct"]] += 1
        # No fixed place for the answer.
        self.assertGreater(min(positions.values()), 0.2 * len(items))

    def test_the_level_screening_offers_comparable_single_words_held_apart_from_lessons(self):
        senses = {row[0]: row[1:] for row in self.db.execute(
            "SELECT s.id, l.lemma, l.pos, l.kind, s.band, s.register FROM sense s JOIN lexeme l ON l.id = s.lexemeId")}
        shapes = collections.defaultdict(set)
        for lemma, pos, kind, band, register in senses.values():
            shapes[lookup_key(lemma)].add((pos, register, band))
        items = self.rows("SELECT senseId, partition, payload FROM exercise WHERE type = 'E29'")
        self.assertGreater(len(items), 4000)
        for sense, partition, raw in items:
            lemma, pos, kind, band, register = senses[sense]
            self.assertEqual("assessment", partition, sense)
            self.assertEqual(("word", True), (kind, band is not None and band >= 2), sense)
            payload = json.loads(raw)
            self.assertEqual(4, len({lookup_key(o) for o in payload["options"]}), sense)
            self.assertEqual(lemma, payload["options"][payload["correct"]], sense)
            for option in payload["options"]:
                self.assertNotIn(" ", option, sense)
                self.assertTrue(abs(len(option) - len(lemma)) <= 4, f"{sense}: {option}")
                # Some sense of each word has the answer's part of speech, register label and a nearby band.
                self.assertTrue(any(p == pos and r == register and b is not None and abs(b - band) <= 1
                                    for p, r, b in shapes[lookup_key(option)]), f"{sense}: {option}")
        bands = collections.Counter(senses[sense][3] for sense, _, _ in items)
        self.assertEqual({2, 3, 4, 5}, set(bands))

    def test_every_exam_task_has_practice(self):
        found = set()
        for profile, payload in self.db.execute("SELECT profileId, payload FROM exercise WHERE profileId IS NOT NULL"):
            found.add((profile, json.loads(payload).get("task")))
        missing = [(profile, task) for profile, tasks in self.db.execute("SELECT id, tasks FROM profile")
                   for task in json.loads(tasks) if profile != "custom" and (profile, task) not in found]
        self.assertEqual([], missing)

    def test_every_task_picture_is_drawn_and_described(self):
        drawables = ROOT.parent / "android/app/src/main/res/drawable"
        pictures = 0
        for identifier, payload in self.rows("SELECT id, payload FROM exercise"):
            task = json.loads(payload)
            for name in task.get("images", []):
                pictures += 1
                self.assertTrue((drawables / f"{name}.xml").is_file(), f"{identifier}: {name}")
                self.assertTrue(task.get("sceneDescription"), identifier)
        self.assertGreaterEqual(pictures, 15)


if __name__ == "__main__":
    unittest.main()
