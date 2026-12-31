#!/usr/bin/env python3
"""Blind reference review of an evaluation split.

  review.py export SPLIT OUT.jsonl [--only BUCKET,...]   inputs without references, for a reviewer
  review.py compare SPLIT VERDICTS.jsonl...              where the reviewer disagrees with the references

A reviewer writes one JSON object per line: {"id": ..., "verdict": "ok" | "error" | "pos" | "sense" |
"unsure" | "missing", "corrections": [...], "used_as": "...", "note": "..."}. "pos" means correct English
that uses the word as another word class than asked (give "used_as"); "sense" means correct English with
another meaning of the word; "missing" means the word is not there. Ids match the ones the Kotlin harness
gives (cases/README.md).
"""

import json
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
# Sentence files, the learning-objective file and the id prefix of each split.
SPLITS = {
    "full": ("cases", None, ""),
    "dev": ("cases/dev", "cases/objective/dev.txt", "dev-"),
    "v2": ("cases/v2", None, "v2-"),
    "test": (None, "cases/objective/test.txt", "test-"),
    "holdout": ("cases/holdout", "cases/holdout-objective/holdout.txt", "holdout-"),
}
BUCKETS = ["valid", "errors", "usage", "regional", "paragraphs", "ambiguous", "objective"]


def rows(path):
    if path is None or not path.is_file():
        return []
    return [line.split(" ~ ") for line in path.read_text().splitlines() if line.strip() and not line.startswith("#")]


def objective_item(row):
    word = re.fullmatch(r"([^\[]+?)\s*(?:\[[^\]]*\])?", row[0].strip()).group(1)
    pos, meaning, sentence, expectation = (field.strip() for field in row[1:5])
    item = {"kind": "objective", "text": sentence, "word": word, "pos": pos, "sense": meaning}
    if expectation.startswith("fix+pos:"):
        used, fixes = expectation[len("fix+pos:"):].split(":", 1)
        item["expect"] = ("error", fixes.split("|"), used)
    elif expectation.startswith("fix:"):
        item["expect"] = ("error", expectation[4:].split("|"), None)
    elif expectation.startswith("pos:"):
        item["expect"] = ("pos", [], expectation[4:])
    else:
        item["expect"] = ({"unclear": "unsure"}.get(expectation, expectation), [], None)
    return item


def items(split):
    directory, objective, prefix = SPLITS[split]
    facts = json.loads((HERE / "cases/facts.json").read_text())
    for bucket in BUCKETS:
        if bucket == "objective":
            path = HERE / objective if objective else None
        else:
            path = HERE / directory / f"{bucket}.txt" if directory else None
        for index, row in enumerate(rows(path), 1):
            item = {"id": f"{prefix}{bucket}-{index:03d}", "bucket": bucket, "row": row}
            if bucket in ("errors", "valid", "regional"):
                item |= {"kind": "sentence", "text": row[0]}
                item["expect"] = ("error", row[1].split("|"), None) if bucket == "errors" else ("ok", [], None)
            elif bucket == "paragraphs":
                item |= {"kind": "paragraph", "text": row[0]}
                if len(row) == 2:
                    item["expect"] = ("ok", [], None)
                else:
                    fixes = row[2].split("|")
                    item["expect"] = ("error", fixes + [row[0].replace(row[1], fix) for fix in fixes], None)
            elif bucket == "usage":
                word = facts[row[0].lower()]
                item |= {"kind": "usage", "text": row[1], "word": row[0], "sense": word["meaning"]}
                item["expect"] = ("ok" if row[2] == "correct" else "error", [], None)
            elif bucket == "ambiguous":
                item |= {"kind": "sentence", "text": row[0]}
                item["expect"] = ("ok", [], None) if row[1] == "ok" else ("error", row[1][4:].split("|"), None)
            else:
                item |= objective_item(row)
            yield item


def normalise(text):
    for old, new in (("’", "'"), ("‘", "'"), ("“", '"'), ("”", '"')):
        text = text.replace(old, new)
    return re.sub(r"\s+", " ", text).strip()


def same(a, b):
    return normalise(a).rstrip(".!?").casefold() == normalise(b).rstrip(".!?").casefold()


def disagreement(item, verdict):
    expected, fixes, used_as = item["expect"]
    said = verdict.get("verdict")
    if said != expected:
        return f"reference says {expected}, reviewer says {said}"
    if expected == "pos" and verdict.get("used_as") != used_as:
        return f"reference says it is used as {used_as}, reviewer says {verdict.get('used_as')}"
    given = verdict.get("corrections") or []
    if expected == "error" and item["kind"] != "usage" and given and not any(same(f, r) for f in given for r in fixes):
        return "reviewer's correction is not among the references"
    return None


def main():
    command, split = sys.argv[1], sys.argv[2]
    if command == "export":
        only = sys.argv[sys.argv.index("--only") + 1].split(",") if "--only" in sys.argv else BUCKETS
        with open(sys.argv[3], "w") as out:
            for item in items(split):
                if item["bucket"] not in only:
                    continue
                shown = {k: item[k] for k in ("id", "kind", "text", "word", "pos", "sense") if k in item}
                out.write(json.dumps(shown, ensure_ascii=False) + "\n")
    elif command == "compare":
        verdicts = {}
        for path in sys.argv[3:]:
            for line in Path(path).read_text().splitlines():
                if line.strip():
                    verdict = json.loads(line)
                    verdicts[verdict["id"]] = verdict
        total = found = 0
        for item in items(split):
            if item["id"] not in verdicts:
                continue
            total += 1
            problem = disagreement(item, verdicts[item["id"]])
            if problem:
                found += 1
                verdict = verdicts[item["id"]]
                print(json.dumps({"id": item["id"], "problem": problem, "text": item["text"], "reference": item["row"],
                                  "reviewer": {k: verdict.get(k) for k in ("verdict", "corrections", "used_as", "note")}},
                                 ensure_ascii=False))
        print(f"{found} disagreements in {total} reviewed items", file=sys.stderr)
    else:
        raise SystemExit(__doc__)


if __name__ == "__main__":
    main()
