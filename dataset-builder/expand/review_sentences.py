#!/usr/bin/env python3
"""Two further gap sentences for every hand-written entry, so later reviews meet the word in new contexts.

    python3 -I dataset-builder/expand/review_sentences.py generate --out G.jsonl --model qwen3.5:9b --url URL
    python3 -I dataset-builder/expand/review_sentences.py verify --generated G.jsonl --out V.jsonl --model gemma4:12b --url URL
    python3 -I dataset-builder/expand/review_sentences.py write --generated G.jsonl --verdicts V.jsonl

"generate" keeps only sentences that pass the word, length and repetition checks; "verify" asks a model of
another family; "write" keeps the accepted sentences in content/review/sentences.jsonl. Authored entries are
never edited. Rerunning a step skips finished entries.
"""

from __future__ import annotations

import argparse
import concurrent.futures
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from expand.accept import BLOCKED, load, mark, word_pattern  # noqa: E402
from expand.generate import ask, finished, seed_of  # noqa: E402
from vsbuild import content  # noqa: E402
from vsbuild.text import jaccard  # noqa: E402

TARGET = ROOT / "content/review/sentences.jsonl"
SENTENCES = {
    "type": "object",
    "additionalProperties": False,
    "required": ["sentences"],
    "properties": {"sentences": {"type": "array", "items": {"type": "string"}, "minItems": 2, "maxItems": 2}},
}
VERDICT = {
    "type": "object",
    "additionalProperties": False,
    "required": ["sentences_ok", "problem"],
    "properties": {
        "sentences_ok": {"type": "array", "items": {"type": "boolean"}, "minItems": 2, "maxItems": 2},
        "problem": {"type": "string"},
    },
}
WRITE = """Word: "{word}" ({pos})
Meaning: {definition}
Sentences the learner has already seen:
{seen}

Write two new sentences about different situations from these, 10 to 18 words each. Each is complete and
uses "{word}" (any form) exactly once, with this meaning, and no other form of it. The app hides the word
later, so the rest of the sentence should make it the natural choice. Write the word itself: never a blank,
underscores, brackets or quotation marks."""
JUDGE = """Word: "{word}" ({pos})
Meaning: {definition}
Sentences:
{sentences}

sentences_ok: for each sentence in order, true only if it is correct, natural English that a careful native
speaker would write, and it uses "{word}" with exactly this meaning.
problem: the most serious fault in a few words, or an empty string."""
EDITOR = """You are a strict English editor checking sentences for advanced learners before they are
published. A learner will trust every word. Reply with the JSON object only."""


def entries() -> dict:
    found, errors = content.read_entries(ROOT / "content/entries")
    if errors:
        raise SystemExit("\n".join(errors))
    # Generated entries come with their own review sentences.
    return {e.key: e for e in found if not e.origin.startswith("90-extended-") and not e.review}


def numbered(sentences: list[str]) -> str:
    return "\n".join(f"{n}. {s}" for n, s in enumerate(sentences, 1))


def accepted(entry, sentences: list[str]) -> list[str]:
    """The sentences that use the word exactly once, fit the length and repeat nothing, with the word marked."""
    pattern = word_pattern([entry.lemma, *entry.forms, *entry.variants])
    seen = [s.text for s in [*entry.study, entry.practice, *entry.checks]]
    kept = []
    for sentence in sentences:
        sentence = " ".join(sentence.split())
        try:
            marked = mark(sentence, pattern)
        except ValueError:
            continue
        if not 7 <= len(sentence.split()) <= 24 or not sentence.endswith((".", "?", "!")):
            continue
        if any(c in sentence for c in "\"“”_") or BLOCKED.search(sentence):
            continue
        if any(jaccard(sentence, other) > 0.6 for other in seen):
            continue
        seen.append(sentence)
        kept.append(marked)
    return kept


def run(todo: list, out: pathlib.Path, one, parallel: int) -> None:
    out.parent.mkdir(parents=True, exist_ok=True)
    count = failures = 0
    with out.open("a", encoding="utf-8") as sink, concurrent.futures.ThreadPoolExecutor(parallel) as pool:
        for future in concurrent.futures.as_completed([pool.submit(one, item) for item in todo]):
            try:
                record = future.result()
            except Exception as problem:  # noqa: BLE001 - retried on the next run
                failures += 1
                print(f"{type(problem).__name__}: {problem}", flush=True)
                if failures > 20 and failures > count:
                    raise SystemExit("too many failures; is the server running?")
                continue
            sink.write(json.dumps(record, ensure_ascii=False) + "\n")
            sink.flush()
            count += 1
            if count % 100 == 0:
                print(f"{count}/{len(todo)}, {failures} failed", flush=True)
    print(f"done: {count}, {failures} failed")


def generate(args) -> None:
    done = finished(args.out)
    todo = [e for key, e in entries().items() if key not in done]

    def one(entry):
        seen = [s.text for s in [*entry.study, entry.practice, *entry.checks]]
        prompt = WRITE.format(word=entry.lemma, pos=entry.pos, definition=entry.definition, seen=numbered(seen))
        reply = ask(args.url, args.model, prompt, SENTENCES, seed=seed_of(entry.key), temperature=0.6)
        return {"id": entry.key, "model": args.model, "rev": accepted(entry, reply["sentences"])}

    run(todo[: args.limit or None], args.out, one, args.parallel)


def verify(args) -> None:
    curriculum = entries()
    done = finished(args.out)
    todo = [g for g in load(args.generated) if g["rev"] and g["id"] not in done and g["id"] in curriculum]

    def one(item):
        entry = curriculum[item["id"]]
        sentences = [s.replace("{", "").replace("}", "") for s in item["rev"]]
        prompt = JUDGE.format(word=entry.lemma, pos=entry.pos, definition=entry.definition, sentences=numbered(sentences))
        schema = json.loads(json.dumps(VERDICT))
        schema["properties"]["sentences_ok"] |= {"minItems": len(sentences), "maxItems": len(sentences)}
        verdict = ask(args.url, args.model, prompt, schema, seed=seed_of(item["id"]), temperature=0.0, system=EDITOR)
        return {"id": item["id"], "model": args.model, "verdict": verdict}

    run(todo[: args.limit or None], args.out, one, args.parallel)


def write(args) -> None:
    curriculum = entries()
    generated = {g["id"]: g for g in load(args.generated)}
    lines, total = [], 0
    for verdict in load(args.verdicts):
        item = generated.get(verdict["id"])
        if item is None or verdict["id"] not in curriculum:
            continue
        kept = [s for s, ok in zip(item["rev"], verdict["verdict"]["sentences_ok"]) if ok]
        if kept:
            lines.append(json.dumps({"key": item["id"], "rev": kept}, ensure_ascii=False, separators=(",", ":")))
            total += len(kept)
    writer, judge = next(iter(generated.values()))["model"], load(args.verdicts)[0]["model"]
    header = f"// Written by {writer} and accepted by {judge}. Machine-checked; not reviewed by a person.\n"
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    TARGET.write_text(header + "\n".join(sorted(lines)) + "\n", encoding="utf-8")
    print(f"{total} sentences for {len(lines)} of {len(curriculum)} entries")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("step", choices=["generate", "verify", "write"])
    parser.add_argument("--out", type=pathlib.Path)
    parser.add_argument("--generated", type=pathlib.Path)
    parser.add_argument("--verdicts", type=pathlib.Path)
    parser.add_argument("--model")
    parser.add_argument("--url", default="http://127.0.0.1:11434")
    parser.add_argument("--parallel", type=int, default=4)
    parser.add_argument("--limit", type=int, default=0)
    args = parser.parse_args()
    {"generate": generate, "verify": verify, "write": write}[args.step](args)
    return 0


if __name__ == "__main__":
    sys.exit(main())
