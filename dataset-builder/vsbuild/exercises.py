"""Deterministic exercise generation from checked entries.

Payload version 1: every exercise is one JSON object with the optional fields read by the app
(exercises/ExercisePayload.kt). Choices are screened so only one option is correct for the given sense.
"""

from __future__ import annotations

import random
import re

from .content import Entry, Sentence, collocation_gap
from .spellings import Spellings
from .text import blank, contains_word, lookup_key, spelling_key, tokens

PAYLOAD_VERSION = 1
CHOICES = 4


def _rng(*parts: str) -> random.Random:
    return random.Random("|".join(parts))


VERBAL = {"verb", "phrasal verb", "idiom"}
# A past-or-participle form after one of these reads as a participle.
_AUXILIARIES = {
    "have", "has", "had", "having", "i've", "we've", "you've", "they've", "be", "am", "is", "are", "was", "were",
    "been", "being", "get", "gets", "got", "gotten", "getting", "it's", "he's", "she's", "that's",
}


def _head(lemma: list[str], words: list[str]) -> int:
    """Which word inflects: the first that differs from the lemma, else the first."""
    if len(words) == len(lemma):
        for index, (word, base) in enumerate(zip(words, lemma)):
            if word != base:
                return index
    return 0


def _slots(entry: Entry) -> dict[str, set[str]]:
    """The grammatical slots each listed form of a verb or verb phrase fills (listed as 3rd person, past,
    participle if different, -ing; spelling variants repeat the pattern)."""
    lemma = lookup_key(entry.lemma).split()
    slots: dict[str, set[str]] = {}
    past: list[tuple[str, str]] = []
    for form in entry.forms:
        key = lookup_key(form)
        words = key.split()
        head = words[_head(lemma, words)]
        if head.endswith("ing"):
            slots.setdefault(key, set()).add("ing")
        elif head.endswith("s"):
            slots.setdefault(key, set()).add("s")
        else:
            past.append((head, key))
    # British and American spellings of one form share its slot.
    heads = list(dict.fromkeys(spelling_key(head) for head, _ in past))
    for head, key in past:
        if len(heads) == 1:
            slots.setdefault(key, set()).update({"past", "participle"})
        else:
            slots.setdefault(key, set()).add("past" if spelling_key(head) == heads[0] else "participle")
    return slots


def _inflection(entry: Entry, surface: str, before: str = "") -> str:
    key, lemma = lookup_key(surface), lookup_key(entry.lemma)
    if key == lemma or key in {lookup_key(v) for v in entry.variants}:
        return "base"
    if entry.pos in VERBAL:
        slots = _slots(entry).get(key, set())
        if len(slots) == 1:
            return next(iter(slots))
        if slots:
            return "participle" if set(tokens(before)[-3:]) & _AUXILIARIES else "past"
    words = key.split()
    head = words[_head(lemma.split(), words)]
    for suffix in ("ing", "est", "er", "ed", "s"):
        if head.endswith(suffix):
            return suffix
    return "other"


def _form_with(entry: Entry, inflection: str) -> str | None:
    if inflection == "base":
        return entry.lemma
    if entry.pos in VERBAL:
        slots = _slots(entry)
        return next((f for f in entry.forms if inflection in slots.get(lookup_key(f), set())), None)
    return next((f for f in entry.forms if _inflection(entry, f) == inflection), None)


def _article_fits(before: str, option: str) -> bool:
    last = tokens(before)[-1:] if before else []
    if last == ["a"]:
        return option[:1].lower() not in "aeiou"
    if last == ["an"]:
        return option[:1].lower() in "aeiou"
    return True


# Kinds whose definitions read alike, used only when the catalogue has too few of the same kind, as a small
# imported pack does.
_NEIGHBOURS = {
    "idiom": ("expression", "phrase", "frame"), "expression": ("idiom", "phrase", "frame"),
    "phrase": ("expression", "idiom", "frame"), "frame": ("expression", "phrase", "idiom"),
    "verb": ("phrasal verb",), "phrasal verb": ("verb",),
    "preposition": ("conjunction",), "conjunction": ("preposition",),
}


class Distractors:
    """Plausible but clearly wrong alternatives: same part of speech, another theme, no synonyms."""

    ENOUGH = 60  # Candidates from other themes to choose from; drawn at random, so any size of set stays fast.

    def __init__(self, entries: list[Entry]):
        self.by_pos: dict[str, list[Entry]] = {}
        for entry in entries:
            self.by_pos.setdefault(entry.pos, []).append(entry)
        self.words_of: dict[int, set[str]] = {}

    def _words(self, entry: Entry) -> set[str]:
        found = self.words_of.get(id(entry))
        if found is None:
            found = self.words_of[id(entry)] = {lookup_key(s) for s in entry.synonyms} | entry.surfaces
        return found

    def related(self, a: Entry, b: Entry) -> bool:
        if lookup_key(a.lemma) == lookup_key(b.lemma):
            return True
        if self._words(a) & self._words(b):
            return True
        return any(contains_word(b.definition, s) for s in a.surfaces) or any(
            contains_word(a.definition, s) for s in b.surfaces
        )

    def candidates(self, entry: Entry, rng: random.Random, pos: str | None = None) -> list[Entry]:
        pool = self.by_pos.get(pos or entry.pos, [])
        other_theme: list[Entry] = []
        same_theme: list[Entry] = []
        drawn: set[int] = set()
        while len(other_theme) < self.ENOUGH and len(drawn) < len(pool):
            index = rng.randrange(len(pool))
            if index in drawn:
                continue
            drawn.add(index)
            other = pool[index]
            if other is entry or self.related(entry, other):
                continue
            (same_theme if other.topics[0] == entry.topics[0] else other_theme).append(other)
        # Different primary theme first, so the context rules them out.
        return other_theme + same_theme

    def definitions(self, entry: Entry, rng: random.Random) -> list[str]:
        chosen: list[str] = []
        for pos in (entry.pos, *_NEIGHBOURS.get(entry.pos, ())):
            for other in self.candidates(entry, rng, pos):
                if len(chosen) == CHOICES - 1:
                    return chosen
                if other.definition not in chosen and not any(contains_word(other.definition, s) for s in entry.surfaces):
                    chosen.append(other.definition)
        return chosen

    def words(self, entry: Entry, sentence: Sentence, rng: random.Random) -> list[str]:
        inflection = _inflection(entry, sentence.target, sentence.text[: sentence.start])
        chosen: list[str] = []
        for other in self.candidates(entry, rng):
            form = _form_with(other, inflection)
            if form is None or (" " in form) != (" " in sentence.target):
                continue
            if not _article_fits(sentence.text[:sentence.start], form):
                continue
            if sentence.target[:1].isupper():
                form = form[:1].upper() + form[1:]
            # Two senses of one word would otherwise offer it twice.
            if lookup_key(form) in {lookup_key(sentence.target), *map(lookup_key, chosen)}:
                continue
            chosen.append(form)
            if len(chosen) == CHOICES - 1:
                break
        return chosen


def _choice(rng: random.Random, correct: str, wrong: list[str]) -> tuple[list[str], int]:
    options = [correct, *wrong]
    rng.shuffle(options)
    return options, options.index(correct)


def _spellings(entry: Entry, answer: str) -> list[str]:
    """Every listed spelling of the same form as the answer (analyse/analyze, travelled/traveled)."""
    key = spelling_key(answer)
    return sorted({answer, *(f for f in [entry.lemma, *entry.forms, *entry.variants] if spelling_key(f) == key)},
                  key=lambda f: (f != answer, f))


def _hint(answer: str) -> str:
    return " ".join(word[0] + "_" * (len(word) - 1) for word in answer.split())


def generate(entry: Entry, sense_id: str, distractors: Distractors, spellings: Spellings) -> list[dict]:
    """All sense-specific exercises for one eligible entry. Typed answers accept either regional spelling."""
    out: list[dict] = []
    base = entry.lemma
    accepted = spellings.every([base, *sorted(set(entry.variants) - {base})])

    def add(kind: str, variant: str, channel: str | None, family: str, payload: dict, *,
            partition: str = "practice", modality: str = "text", skill: str | None = None) -> None:
        if skill:
            payload["skill"] = skill
        payload.setdefault("targets", [sense_id])
        out.append({
            "id": f"vs.q.{sense_id.rsplit('.', 1)[1]}.{kind.lower()}{variant}",
            "type": kind,
            "channel": channel,
            "partition": partition,
            "family": f"{sense_id}.{family}",
            "modality": modality,
            "payload": payload,
        })

    def recall(payload: dict) -> dict:
        """Adds the other words for the meaning, so typing one of them asks again instead of counting as a miss."""
        answers = {lookup_key(a) for a in payload["accepted"]}
        others = [s for s in spellings.every(entry.synonyms) if lookup_key(s) not in answers]
        if others:
            payload["synonyms"] = others
        return payload

    def cloze(sentence: Sentence) -> dict:
        answer = sentence.target
        return recall({
            "text": blank(sentence.text, sentence.start, sentence.end),
            "accepted": spellings.every(_spellings(entry, answer)),
            "hint": _hint(answer),
            "explanation": sentence.text,
        })

    study, other_study = entry.study[0], entry.study[1]

    # Meaning in context (receptive).
    rng = _rng(sense_id, "e02")
    wrong = distractors.definitions(entry, rng)
    if len(wrong) == CHOICES - 1:
        options, correct = _choice(rng, entry.definition, wrong)
        add("E02", "", "receptive", "ex1", {
            "prompt": f"What does “{study.target}” mean here?", "text": study.text,
            "options": options, "correct": correct, "explanation": entry.definition,
        })
        add("E12", "", "receptive", "audio-word", {
            "prompt": "Listen. Which meaning fits the word you hear?", "audio": base,
            "options": options, "correct": correct, "explanation": f"{base}: {entry.definition}",
        }, modality="audio", skill="listening")

    # Independent recall from the definition (productive).
    add("E03", "", "productive", "def", recall({
        "prompt": "Type the word or phrase that means:", "text": entry.definition,
        "accepted": accepted, "hint": _hint(base), "explanation": f"{base}: {study.text}",
    }))

    add("E04", "", "receptive", "match", {
        "prompt": "Match each word with its meaning.", "term": base, "definition": entry.definition,
    })

    # Cloze with and without options, and partial letters.
    rng = _rng(sense_id, "e06")
    payload = cloze(entry.practice)
    payload["prompt"] = "Complete the sentence."
    words = distractors.words(entry, entry.practice, rng)
    if len(words) == CHOICES - 1:
        payload["options"], payload["correct"] = _choice(rng, entry.practice.target, words)
    add("E06", "", "productive", "prac", payload)

    # Later reviews meet the word in new sentences rather than the practice one again.
    for index, sentence in enumerate(entry.review, 1):
        payload = cloze(sentence)
        payload["prompt"] = "Complete the sentence."
        add("E06", f"-r{index}", "productive", f"review{index}", payload)

    for index, sentence in enumerate(entry.checks):
        payload = cloze(sentence)
        payload["prompt"] = f"Complete the sentence. It means: {entry.definition}"
        add("E27", f"-{index + 1}", "productive", f"check{index + 1}", payload,
            partition="verification" if index == 0 else "assessment")

    # A held-out receptive check for audits, on the same family as the second recall check so that
    # only one of the two is ever fresh.
    held_out = entry.checks[1]
    rng = _rng(sense_id, "e02-audit")
    wrong = distractors.definitions(entry, rng)
    if len(wrong) == CHOICES - 1:
        options, correct = _choice(rng, entry.definition, wrong)
        add("E02", "-a", "receptive", "check2", {
            "prompt": f"What does “{held_out.target}” mean here?", "text": held_out.text,
            "options": options, "correct": correct, "explanation": entry.definition,
        }, partition="assessment")

    if entry.chunks:
        add("E07", "", None, "chunks", {
            "prompt": "Arrange the parts to make a sentence.", "parts": entry.chunks,
            "orders": entry.orders or [list(range(len(entry.chunks)))],
            "explanation": " ".join(entry.chunks),
        }, skill="usage")

    if entry.error_pair:
        wrong_text, right_text = entry.error_pair
        show_correct = _rng(sense_id, "e08").random() < 0.25
        add("E08", "", None, "error", {
            "prompt": "Correct the sentence. If it is already correct, choose No change.",
            "text": right_text if show_correct else wrong_text,
            # A correction can be about British or American usage, so its error is never an accepted spelling.
            "accepted": [a for a in spellings.accepted(right_text) if lookup_key(a) != lookup_key(wrong_text)],
            "unchanged": show_correct, "explanation": right_text,
        }, skill="usage")

    gap = collocation_gap(entry)
    if gap and entry.collocation_distractors:
        phrase = entry.collocations[0]
        plain = phrase.replace("{", "").replace("}", "")
        start = phrase.index("{") if "{" in phrase else plain.lower().index(gap.lower())
        # "a" or "an" before the gap would rule options in or out by their first sound.
        before = re.sub(r"(?i)\b(a)n? $", r"\1(n) ", plain[:start])
        shown = before + plain[start:]
        options, correct = _choice(_rng(sense_id, "e10"), gap, entry.collocation_distractors)
        # The meaning rules out other real phrases ("get cold hands" is English, but not the same idea).
        meaning = "" if contains_word(entry.definition, gap) else f" It goes with this meaning: {entry.definition}"
        add("E10", "", None, "collocation", {
            "prompt": f"Complete the collocation.{meaning}", "text": blank(shown, len(before), len(before) + len(gap)),
            "options": options, "correct": correct, "accepted": [gap], "explanation": plain,
        }, skill="collocation")

    add("E11", "", None, "ex2", {
        "prompt": "Listen and type the sentence.", "audio": other_study.text,
        "accepted": spellings.accepted(other_study.text), "explanation": other_study.text,
    }, modality="audio", skill="spelling")

    add("E13", "", None, "prac", {
        "prompt": "Listen and complete the sentence.", "audio": entry.practice.text,
        "text": blank(entry.practice.text, entry.practice.start, entry.practice.end),
        "accepted": spellings.accepted(entry.practice.target), "explanation": entry.practice.text,
    }, modality="audio", skill="listening")

    if entry.word_formation:
        item = entry.word_formation
        add("E05", "", None, "wf", {
            "prompt": f"Use the correct form of “{base}”.", "text": blank(item.text, item.start, item.end),
            "accepted": spellings.accepted(item.target), "explanation": item.text,
        }, skill="word_formation")

    add("E09", "", None, "paraphrase", {
        "prompt": "Say this another way without changing the meaning.", "text": other_study.text,
        "reference": f"“{other_study.target}” here means: {entry.definition}",
        "points": ["Keep the same meaning.", "Use a different structure or different words."],
    })

    add("E17", "", None, "ex1-speech", {
        "prompt": "Read this sentence aloud.", "text": study.text, "audio": study.text,
    }, modality="speech", skill="pronunciation")
    add("E18", "", None, "ex2-speech", {
        "prompt": "Listen, then repeat.", "audio": other_study.text, "text": other_study.text,
    }, modality="speech", skill="pronunciation")
    add("E19", "", None, "col-speech", {
        "prompt": "Shadow the speaker, then compare.",
        "audio": entry.collocations[0].replace("{", "").replace("}", "") if entry.collocations else base,
    }, modality="speech", skill="pronunciation")

    theme = entry.topics[0].replace("_", " ")
    add("E21", "", None, "own", {
        "prompt": f"Write one sentence about {theme} using “{base}”.",
        "points": [f"Uses “{base}” with this meaning: {entry.definition}", "One clear, complete sentence."],
        "reference": study.text,
    })
    add("E22", "", None, "own-speech", {
        "prompt": f"Say one sentence about {theme} using “{base}”.",
        "points": [f"Uses “{base}” with this meaning.", "One complete sentence."],
        "reference": study.text, "speakSeconds": 20,
    }, modality="speech")
    return out
