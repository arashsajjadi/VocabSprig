#!/usr/bin/env python3
"""Ask a second model how a dictionary would label each entry marked formal or informal (build time only).

    python3 -I dataset-builder/expand/registers.py --checked checked.jsonl --out registers.jsonl \\
        --model gemma4:12b --url http://127.0.0.1:11500 --parallel 4

accept.py write keeps a label only when this gives the same one. Rerunning skips judged words.
"""

from __future__ import annotations

import argparse
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from expand.accept import load  # noqa: E402
from expand.generate import ask, finished, seed_of  # noqa: E402
from expand.review_sentences import run  # noqa: E402

SYSTEM = "You are a careful English lexicographer. Reply with the JSON object only."
TEMPLATE = """Word: "{word}" ({pos})
Meaning: {gloss}

How would a learner's dictionary label this meaning?
"formal": used mainly in formal writing or official speech.
"informal": used mainly in casual speech.
"neutral": no label; natural in everyday and in formal English."""
SCHEMA = {
    "type": "object", "additionalProperties": False, "required": ["label"],
    "properties": {"label": {"type": "string", "enum": ["formal", "neutral", "informal"]}},
}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--checked", type=pathlib.Path, required=True)
    parser.add_argument("--out", type=pathlib.Path, required=True)
    parser.add_argument("--model", required=True)
    parser.add_argument("--url", default="http://127.0.0.1:11434")
    parser.add_argument("--parallel", type=int, default=4)
    args = parser.parse_args()
    done = finished(args.out)
    todo = [i for i in load(args.checked) if i["entry"].get("reg") and i["id"] not in done]

    def one(item):
        entry = item["entry"]
        prompt = TEMPLATE.format(word=entry["w"], pos=entry["pos"], gloss=item["gloss"])
        reply = ask(args.url, args.model, prompt, SCHEMA, seed=seed_of(item["id"]), temperature=0.0, system=SYSTEM)
        return {"id": item["id"], "model": args.model, "label": reply["label"]}

    run(todo, args.out, one, args.parallel)
    return 0


if __name__ == "__main__":
    sys.exit(main())
