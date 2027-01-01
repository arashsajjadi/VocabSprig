#!/usr/bin/env python3
"""Have a second model, from another family, judge every checked entry (build time only).

    python3 -I dataset-builder/expand/verify.py --checked checked.jsonl --out verdicts.jsonl \
        --model gemma4:12b --url http://127.0.0.1:11500 --parallel 4

The judge sees the dictionary meaning, the learner definition, the sentences and the collocations, not the
writer's choices. accept.py keeps an entry only if the definition and collocations pass and enough sentences
do. Rerunning skips judged words.
"""

from __future__ import annotations

import argparse
import concurrent.futures
import json
import pathlib
import sys
import threading
import time

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from expand.generate import ask, finished, seed_of  # noqa: E402

def schema(sentences: int) -> dict:
    return {
        "type": "object",
        "additionalProperties": False,
        "required": ["definition_ok", "sentences_ok", "collocations_ok", "problem"],
        "properties": {
            "definition_ok": {"type": "boolean"},
            "sentences_ok": {"type": "array", "items": {"type": "boolean"}, "minItems": sentences, "maxItems": sentences},
            "collocations_ok": {"type": "boolean"},
            "problem": {"type": "string"},
        },
    }


SYSTEM = """You are a strict English editor checking a vocabulary entry for advanced learners before it is
published. A learner will trust every word of it. Reply with the JSON object only."""

TEMPLATE = """Word: "{word}" ({pos})
Intended meaning (from a dictionary): {gloss}
Learner definition: {definition}
Sentences:
{sentences}
Collocations: {collocations}

definition_ok: the learner definition states the intended meaning correctly and clearly.
sentences_ok: for each sentence in order, true only if it is correct, natural English that a careful native
speaker would write, and it uses "{word}" with exactly the intended meaning.
collocations_ok: every collocation is natural English that uses the word with this meaning.
problem: the most serious fault in a few words, or an empty string."""


def plain(text: str) -> str:
    return text.replace("{", "").replace("}", "")


def sentences_of(entry: dict) -> list[str]:
    return [*entry["ex"], entry["prac"], *entry["check"], *entry["rev"]]


def prompt(item: dict) -> str:
    entry = item["entry"]
    sentences = sentences_of(entry)
    return TEMPLATE.format(
        word=entry["w"], pos=entry["pos"], gloss=item["gloss"], definition=entry["def"],
        sentences="\n".join(f"{n}. {plain(s)}" for n, s in enumerate(sentences, 1)),
        collocations="; ".join(plain(c) for c in entry["col"]),
    )


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--checked", type=pathlib.Path, required=True)
    parser.add_argument("--out", type=pathlib.Path, required=True)
    parser.add_argument("--model", required=True)
    parser.add_argument("--url", default="http://127.0.0.1:11434")
    parser.add_argument("--parallel", type=int, default=4)
    parser.add_argument("--limit", type=int, default=0)
    args = parser.parse_args()

    items = [json.loads(line) for line in args.checked.read_text(encoding="utf-8").splitlines() if line]
    done = finished(args.out)
    todo = [i for i in items if i["id"] not in done]
    if args.limit:
        todo = todo[: args.limit]
    lock = threading.Lock()
    started, failures, count = time.monotonic(), 0, 0

    def one(item):
        return ask(args.url, args.model, prompt(item), schema(len(sentences_of(item["entry"]))),
                   seed=seed_of(item["id"]), temperature=0.0, system=SYSTEM)

    with args.out.open("a", encoding="utf-8") as out, concurrent.futures.ThreadPoolExecutor(args.parallel) as pool:
        futures = {pool.submit(one, item): item for item in todo}
        for future in concurrent.futures.as_completed(futures):
            item = futures[future]
            try:
                verdict = future.result()
            except Exception as problem:  # noqa: BLE001 - retried on the next run
                failures += 1
                print(f"{item['id']}: {type(problem).__name__}: {problem}", flush=True)
                if failures > 20 and failures > count:
                    raise SystemExit("too many failures; is the server running?")
                continue
            with lock:
                out.write(json.dumps({"id": item["id"], "model": args.model, "verdict": verdict},
                                     ensure_ascii=False) + "\n")
                out.flush()
                count += 1
            if count % 100 == 0:
                rate = count / (time.monotonic() - started) * 60
                print(f"{count}/{len(todo)} judged, {rate:.0f} a minute, {failures} failed", flush=True)
    print(f"done: {count} judged, {failures} failed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
