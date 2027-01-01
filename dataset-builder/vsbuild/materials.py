"""Passages, production tasks, exam practice items, collections and minimal pairs."""

from __future__ import annotations

import json
import pathlib
import re

from . import phonetics
from .text import contains_word, lookup_key, nfc

PASSAGE_FIELDS = {"key", "title", "kind", "topic", "text", "questions", "summary", "targets", "profile", "task"}
QUESTION_TYPES = {"main", "detail", "implied", "infer_word"}
TASK_FIELDS = {
    "key", "type", "profile", "task", "title", "prompt", "points", "targets", "reference", "topic",
    "prepSeconds", "speakSeconds", "minutes", "turns", "opening", "scene", "sceneDescription", "audio",
    "images", "chart",
}
CHART_FIELDS = {"kind", "title", "unit", "labels", "values"}
CHART_KINDS = {"pie", "bar", "line", "process"}
IMAGE_NAME = re.compile(r"scene_[a-z_]+")
TASK_TYPES = {"E23", "E24", "E25", "E26"}
EXAM_FIELDS = {
    "key", "profile", "task", "type", "prompt", "text", "options", "answer", "accepted", "audio", "word", "why",
    "targets",
}
EXAM_TYPES = {"E01", "E05", "E06", "E10", "E11", "E15"}
GAP = re.compile(r"_{2,}")


def read_jsonl(directory: pathlib.Path) -> list[tuple[str, dict]]:
    rows = []
    for path in sorted(directory.glob("*.jsonl")):
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            if line.strip() and not line.startswith("//"):
                rows.append((f"{path.name}:{number}", json.loads(line)))
    return rows


def check_exam_task(where: str, raw: dict, tasks: dict[str, list[str]]) -> list[str]:
    """An exam item or passage names a profile and one of its tasks, or neither."""
    profile, task = raw.get("profile"), raw.get("task")
    if profile is None and task is None:
        return []
    if profile not in tasks:
        return [f"{where}: unknown profile {profile}"]
    return [] if task in tasks[profile] else [f"{where}: {profile} has no task {task!r}"]


def check_item(where: str, raw: dict, tasks: dict[str, list[str]], sense_keys: set[str]) -> list[str]:
    problems = check_exam_task(where, raw, tasks)
    kind = raw.get("type")
    if set(raw) - EXAM_FIELDS:
        problems.append(f"{where}: unknown fields {sorted(set(raw) - EXAM_FIELDS)}")
    if kind not in EXAM_TYPES:
        return problems + [f"{where}: type must be one of {sorted(EXAM_TYPES)}"]
    if not raw.get("profile"):
        problems.append(f"{where}: needs a profile and task")
    if kind == "E01":
        if not raw.get("word", "").isalpha():
            problems.append(f"{where}: needs one word")
    elif kind == "E11":
        if len(raw.get("audio", "").split()) < 4:
            problems.append(f"{where}: needs a sentence to hear")
    elif not (raw.get("prompt") and raw.get("why")):
        problems.append(f"{where}: needs a prompt and a reason")
    if kind in ("E05", "E06", "E10") and len(GAP.findall(raw.get("text", ""))) != 1:
        problems.append(f"{where}: the text needs exactly one gap")
    if kind in ("E05", "E06") and not raw.get("accepted"):
        problems.append(f"{where}: needs accepted answers")
    if kind in ("E10", "E15"):
        options = raw.get("options", [])
        if len(options) != 4 or len({lookup_key(o) for o in options}) != 4:
            problems.append(f"{where}: needs four distinct options")
        if not 0 <= raw.get("answer", -1) < len(options):
            problems.append(f"{where}: answer index out of range")
    if kind == "E15" and not raw.get("audio"):
        problems.append(f"{where}: needs something to hear")
    problems += [f"{where}: unknown target {key}" for key in raw.get("targets", []) if key not in sense_keys]
    return problems


def check_passage(where: str, raw: dict, topic_ids: set[str], sense_keys: set[str],
                  surfaces: dict[str, set[str]] | None = None) -> list[str]:
    problems = []
    text = raw.get("text", "")

    def appears(key: str) -> bool:
        return surfaces is None or any(contains_word(text, form) for form in surfaces.get(key, set()))
    if set(raw) - PASSAGE_FIELDS:
        problems.append(f"{where}: unknown fields {sorted(set(raw) - PASSAGE_FIELDS)}")
    if raw.get("kind") not in ("reading", "listening"):
        problems.append(f"{where}: kind must be reading or listening")
    if raw.get("topic") not in topic_ids:
        problems.append(f"{where}: unknown topic {raw.get('topic')}")
    if not 200 <= len(raw.get("text", "")) <= 2000:
        problems.append(f"{where}: passage length out of range")
    if not raw.get("questions") or not raw.get("summary"):
        problems.append(f"{where}: needs questions and summary points")
    for index, question in enumerate(raw.get("questions", [])):
        options = question.get("options", [])
        if question.get("type") not in QUESTION_TYPES:
            problems.append(f"{where} q{index}: unknown type")
        if len(options) != 4 or len({lookup_key(o) for o in options}) != 4:
            problems.append(f"{where} q{index}: needs four distinct options")
        if not 0 <= question.get("answer", -1) < len(options):
            problems.append(f"{where} q{index}: answer index out of range")
        if not question.get("why"):
            problems.append(f"{where} q{index}: needs a justification")
        if question.get("type") == "infer_word" and question.get("word") not in sense_keys:
            problems.append(f"{where} q{index}: inferred word {question.get('word')} is not a curriculum key")
    for key in raw.get("targets", []):
        if key not in sense_keys:
            problems.append(f"{where}: unknown target {key}")
        elif not appears(key):
            problems.append(f"{where}: target {key} does not appear in the text")
    for index, question in enumerate(raw.get("questions", [])):
        word = question.get("word")
        if question.get("type") == "infer_word" and word in sense_keys and not appears(word):
            problems.append(f"{where} q{index}: {word} does not appear in the text")
    return problems


def check_task(where: str, raw: dict, topic_ids: set[str], profile_ids: set[str], sense_keys: set[str]) -> list[str]:
    problems = []
    if set(raw) - TASK_FIELDS:
        problems.append(f"{where}: unknown fields {sorted(set(raw) - TASK_FIELDS)}")
    if raw.get("type") not in TASK_TYPES:
        problems.append(f"{where}: type must be one of {sorted(TASK_TYPES)}")
    if raw.get("profile") is not None and raw["profile"] not in profile_ids:
        problems.append(f"{where}: unknown profile {raw['profile']}")
    if raw.get("topic") not in topic_ids:
        problems.append(f"{where}: unknown topic {raw.get('topic')}")
    for name in ("title", "prompt", "points"):
        if not raw.get(name):
            problems.append(f"{where}: missing {name}")
    if raw.get("type") == "E24":
        if not (raw.get("opening") and raw.get("turns")):
            problems.append(f"{where}: dialogue needs an opening line and a turn limit")
        elif len(partner_lines(raw.get("reference", ""))) < raw["turns"] - 1:
            problems.append(f"{where}: the model dialogue needs a partner line before each later reply")
    for key in raw.get("targets", []):
        if key not in sense_keys:
            problems.append(f"{where}: unknown target {key}")
    for name in raw.get("images", []):
        if not IMAGE_NAME.fullmatch(name):
            problems.append(f"{where}: image names look like scene_market, not {name!r}")
    if raw.get("images") and not raw.get("sceneDescription"):
        problems.append(f"{where}: a picture needs a description in words")
    if "chart" in raw:
        problems += check_chart(where, raw["chart"])
    return problems


def check_chart(where: str, chart: dict) -> list[str]:
    kind, labels, values = chart.get("kind"), chart.get("labels", []), chart.get("values", [])
    if set(chart) - CHART_FIELDS or kind not in CHART_KINDS or not chart.get("title") or len(labels) < 2:
        return [f"{where}: a chart needs a kind from {sorted(CHART_KINDS)}, a title and at least two labels"]
    if kind == "process":
        return [f"{where}: a process has steps, not values"] if values else []
    if len(values) != len(labels) or any(value < 0 for value in values):
        return [f"{where}: a chart needs one value of zero or more for each label"]
    if kind == "pie" and abs(sum(values) - 100) > 0.5:
        return [f"{where}: pie shares must add up to 100"]
    return []


def partner_lines(reference: str) -> list[tuple[str, str]]:
    """(speaker, line) for every line of a model dialogue that is not the learner's ("You:")."""
    lines = []
    for line in reference.split("\n"):
        speaker, colon, text = line.partition(":")
        if colon and text.strip() and speaker.strip() != "You":
            lines.append((speaker.strip(), text.strip()))
    return lines


def task_payload(raw: dict, targets: list[str]) -> dict:
    payload = {
        "prompt": nfc(raw["prompt"]), "title": nfc(raw["title"]), "points": raw["points"],
        "task": raw.get("task"), "targets": targets,
    }
    for name in ("reference", "audio", "prepSeconds", "speakSeconds", "minutes", "turns", "opening", "scene",
                 "sceneDescription", "images", "chart"):
        if raw.get(name) is not None:
            payload[name] = raw[name]
    if raw["type"] == "E24":
        # Offline the partner follows the model dialogue, one line before each later reply.
        lines = partner_lines(raw.get("reference", ""))[: raw["turns"] - 1]
        payload["followUps"] = [text for _, text in lines]
        if lines:
            payload["partner"] = lines[0][0]
    return payload


def minimal_pairs(pairs: list[list[str]], pronunciations: dict[str, list[str]]) -> tuple[list[dict], list[str]]:
    """Keep only pairs that really differ by one phoneme in CMUdict."""
    kept, rejected = [], []
    for left, right in pairs:
        a, b = pronunciations.get(left), pronunciations.get(right)
        difference = phonetics.one_phoneme_apart(a[0], b[0]) if a and b else None
        if difference is None:
            rejected.append(f"{left}/{right}")
        else:
            kept.append({"words": [left, right], "phonemes": list(difference)})
    return kept, rejected
