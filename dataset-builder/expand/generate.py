#!/usr/bin/env python3
"""Write lesson content for selected words with a local model served by Ollama (build time only).

    python3 -I dataset-builder/expand/generate.py --selection SELECTION.jsonl --out GENERATED.jsonl \\
        --model qwen3.5:9b --url http://127.0.0.1:11500 --parallel 4 [--limit N]

For each word the model picks the WordNet sense most useful to an intermediate or advanced learner, writes
a plain definition and seven sentences, and says whether the word is worth teaching at all. Decoding is
constrained to the schema below. Results are appended as they arrive; rerunning skips finished words.
Nothing here is accepted as content: accept.py and verify.py decide that.
"""

from __future__ import annotations

import argparse
import concurrent.futures
import json
import pathlib
import sys
import threading
import time
import urllib.request
import zlib

ROOT = pathlib.Path(__file__).resolve().parents[1]

TOPICS = [t["id"] for t in json.loads((ROOT / "content/topics.json").read_text(encoding="utf-8"))]
TAGS = ["everyday", "work", "public", "academic", "advanced", "formal"]

SCHEMA = {
    "type": "object",
    "additionalProperties": False,
    "required": ["useful", "sense", "definition", "study", "practice", "checks", "review", "forms", "collocations",
                 "synonyms", "register", "topics", "tags"],
    "properties": {
        "useful": {"type": "boolean"},
        "sense": {"type": "integer"},
        "definition": {"type": "string"},
        "study": {"type": "array", "items": {"type": "string"}, "minItems": 2, "maxItems": 2},
        "practice": {"type": "string"},
        "checks": {"type": "array", "items": {"type": "string"}, "minItems": 2, "maxItems": 2},
        "review": {"type": "array", "items": {"type": "string"}, "minItems": 2, "maxItems": 2},
        "forms": {"type": "array", "items": {"type": "string"}, "maxItems": 8},
        "collocations": {"type": "array", "items": {"type": "string"}, "minItems": 2, "maxItems": 3},
        "synonyms": {"type": "array", "items": {"type": "string"}, "maxItems": 3},
        "register": {"type": "string", "enum": ["formal", "neutral", "informal"]},
        "topics": {"type": "array", "items": {"type": "string", "enum": TOPICS}, "minItems": 1, "maxItems": 2},
        "tags": {"type": "array", "items": {"type": "string", "enum": TAGS}, "minItems": 1, "maxItems": 3},
    },
}

SYSTEM = """You write entries for an English vocabulary course for intermediate and advanced learners (CEFR B2 to C2)
who are preparing for IELTS or CELPIP and for study and work in English. Write natural, contemporary,
correct English. Reply with the JSON object only."""

INSTRUCTIONS = """Word: "{lemma}" ({pos})
Dictionary meanings:
{senses}

1. "useful": false if this is rare, dated, very technical, offensive or slang, or a word such learners
   certainly know already; otherwise true.
2. "sense": the number of the one meaning most useful to these learners.
3. "definition": that meaning in plain English, at most 110 characters, without the word or any form of it.
4. "study": two sentences that show typical use. "practice": one sentence, "checks": two, "review": two.
   All seven are complete sentences about different situations, 10 to 18 words long, each with the word
   (any form{phrasal}) exactly once and no other form of it. The app hides the word in the practice, check and
   review sentences later, so the rest of each should make it the natural choice. Always write the word
   itself: never a blank, underscores, brackets or quotation marks.
5. "forms": the inflected forms of the word, such as plural, past or -ing forms.
6. "collocations": two or three common short combinations that include the word.
7. "synonyms": up to three close synonyms (not forms of the word).
8. "register", "topics" (one or two) and "tags"."""


def prompt(row: dict) -> str:
    senses = []
    for number, sense in enumerate(row["senses"], 1):
        line = f"{number}. {sense['definition']}"
        if sense["example"]:
            line += f" (example: {sense['example']})"
        if sense["usage"]:
            line += f" [{', '.join(sense['usage'])}]"
        senses.append(line)
    phrasal = ", keeping the verb and particle together" if row["pos"] == "phrasal verb" else ""
    return INSTRUCTIONS.format(lemma=row["lemma"], pos=row["pos"], senses="\n".join(senses), phrasal=phrasal)


def ask(url: str, model: str, user: str, schema: dict, *, seed: int, temperature: float,
        system: str = SYSTEM, timeout: int = 600) -> dict:
    body = {
        "model": model,
        "messages": [{"role": "system", "content": system}, {"role": "user", "content": user}],
        "format": schema,
        "stream": False,
        "think": False,
        "options": {"temperature": temperature, "seed": seed, "num_ctx": 4096, "num_predict": 1100},
        "keep_alive": "10m",
    }
    request = urllib.request.Request(
        f"{url}/api/chat", data=json.dumps(body).encode(), headers={"Content-Type": "application/json"}
    )
    with urllib.request.urlopen(request, timeout=timeout) as response:
        reply = json.load(response)
    return json.loads(reply["message"]["content"])


def seed_of(key: str) -> int:
    return zlib.crc32(key.encode()) & 0x7FFFFFFF


def finished(path: pathlib.Path) -> set[str]:
    if not path.exists():
        return set()
    return {json.loads(line)["id"] for line in path.read_text(encoding="utf-8").splitlines() if line.strip()}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--selection", type=pathlib.Path, required=True)
    parser.add_argument("--out", type=pathlib.Path, required=True)
    parser.add_argument("--model", required=True)
    parser.add_argument("--url", default="http://127.0.0.1:11434")
    parser.add_argument("--parallel", type=int, default=4)
    parser.add_argument("--limit", type=int, default=0)
    parser.add_argument("--attempt", type=int, default=1, help="a later attempt uses another seed")
    args = parser.parse_args()

    rows = [json.loads(line) for line in args.selection.read_text(encoding="utf-8").splitlines() if line]
    done = finished(args.out)
    todo = [r for r in rows if r["id"] not in done]
    if args.limit:
        todo = todo[: args.limit]
    args.out.parent.mkdir(parents=True, exist_ok=True)
    lock = threading.Lock()
    started, failures, count = time.monotonic(), 0, 0

    def one(row):
        seed = seed_of(row["id"]) + args.attempt - 1
        return ask(args.url, args.model, prompt(row), SCHEMA, seed=seed, temperature=0.6)

    with args.out.open("a", encoding="utf-8") as out, concurrent.futures.ThreadPoolExecutor(args.parallel) as pool:
        futures = {pool.submit(one, row): row for row in todo}
        for future in concurrent.futures.as_completed(futures):
            row = futures[future]
            try:
                written = future.result()
            except Exception as problem:  # noqa: BLE001 - a failed word is retried on the next run
                failures += 1
                print(f"{row['id']}: {type(problem).__name__}: {problem}", flush=True)
                if failures > 20 and failures > count:
                    raise SystemExit("too many failures; is the server running?")
                continue
            with lock:
                out.write(json.dumps({"id": row["id"], "model": args.model, "attempt": args.attempt,
                                      "written": written}, ensure_ascii=False) + "\n")
                out.flush()
                count += 1
            if count % 50 == 0:
                rate = count / (time.monotonic() - started) * 60
                print(f"{count}/{len(todo)} written, {rate:.0f} a minute, {failures} failed", flush=True)
    print(f"done: {count} written, {failures} failed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
