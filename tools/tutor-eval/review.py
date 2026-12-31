#!/usr/bin/env python3
"""Blind reference review of an evaluation split.

  review.py export SPLIT OUT.jsonl [--only BUCKET,...]   inputs without references, for a reviewer
  review.py compare SPLIT VERDICTS.jsonl...              where the reviewer disagrees with the references

A reviewer writes one JSON object per line: {"id": ..., "verdict": "ok" | "error" | "unsure" | "answer",
"corrections": [...], "answer": "...", "note": "..."}. For usage items "ok" means the word is used
correctly. Ids match the ones the Kotlin harness gives (cases/README.md).
"""

import json
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
SPLITS = {"full": ("cases", ""), "dev": ("cases/dev", "dev-"), "v2": ("cases/v2", "v2-"), "holdout": ("cases/holdout", "holdout-")}
BUCKETS = ["questions", "valid", "errors", "usage", "contrasts", "collocations", "regional", "paragraphs", "ambiguous"]


def rows(path):
    if not path.is_file():
        return []
    return [line.split(" ~ ") for line in path.read_text().splitlines() if line.strip() and not line.startswith("#")]


def items(split):
    directory, prefix = SPLITS[split]
    facts = json.loads((HERE / "cases/facts.json").read_text())
    for bucket in BUCKETS:
        for index, row in enumerate(rows(HERE / directory / f"{bucket}.txt"), 1):
            item = {"id": f"{prefix}{bucket}-{index:03d}", "bucket": bucket, "row": row}
            if bucket in ("errors", "valid", "regional"):
                item |= {"kind": "sentence", "text": row[0]}
                item["expect"] = ("error", row[1].split("|")) if bucket == "errors" else ("ok", [])
            elif bucket == "paragraphs":
                item |= {"kind": "paragraph", "text": row[0]}
                if len(row) == 2:
                    item["expect"] = ("ok", [])
                else:
                    fixes = row[2].split("|")
                    item["expect"] = ("error", fixes + [row[0].replace(row[1], fix) for fix in fixes])
            elif bucket == "usage":
                word = facts[row[0].lower()]
                item |= {"kind": "usage", "text": row[1], "word": row[0], "sense": word["meaning"]}
                item["expect"] = ("ok" if row[2] == "correct" else "error", [])
            elif bucket == "ambiguous":
                kind = row[1]
                if kind == "ok":
                    item |= {"kind": "sentence", "text": row[0], "expect": ("ok", [])}
                elif kind.startswith("fix:"):
                    item |= {"kind": "sentence", "text": row[0], "expect": ("error", kind[4:].split("|"))}
                else:
                    say = (kind if kind.startswith("say:") else row[2])[4:]
                    never = kind[6:] if kind.startswith("never:") else None
                    item |= {"kind": "message", "text": row[0], "expect": ("ideas", say, never)}
            elif bucket == "questions":
                check = row[1]
                expect = ("first", *check[6:].split("|")) if check.startswith("first:") else ("ideas", check[4:], None)
                item |= {"kind": "question", "text": row[0], "expect": expect}
            elif bucket == "contrasts":
                item |= {"kind": "question", "text": row[0], "expect": ("ideas", ";".join(row[1:4]), None)}
            else:
                item |= {"kind": "question", "text": row[0], "expect": ("ideas", row[1], None)}
            yield item


def normalise(text):
    for old, new in (("’", "'"), ("‘", "'"), ("“", '"'), ("”", '"')):
        text = text.replace(old, new)
    return re.sub(r"\s+", " ", text).strip()


def same(a, b):
    return normalise(a).rstrip(".!?").casefold() == normalise(b).rstrip(".!?").casefold()


def mentions(text, idea):
    haystack, needle = normalise(text).lower(), normalise(idea).lower()
    if needle.startswith("-"):
        return needle in haystack
    end = r"(?![^\W\d_])" if len(needle) <= 3 else ""
    return re.search(r"(?<![^\W\d_])" + re.escape(needle) + end, haystack) is not None


def missing_idea(text, groups):
    if groups == "-":
        return None
    return next((g for g in groups.split(";") if not any(mentions(text, a) for a in g.split("|"))), None)


def first_problem(answer, right, wrong):
    def find(phrase):
        pattern = r"(?<![^\W\d_])(?<![^\W\d_]')" + re.escape(normalise(phrase).lower()) + r"(?![^\W\d_])(?!'[^\W\d_])"
        found = re.search(pattern, normalise(answer).lower())
        return found.start() if found else None
    good, bad = find(right), find(wrong)
    if good is None:
        return f"does not give \"{right}\""
    return f"gives \"{wrong}\" first" if bad is not None and bad < good else None


def disagreement(item, verdict):
    expect = item["expect"]
    if verdict is None:
        return "no verdict"
    said = verdict.get("verdict")
    if expect[0] in ("ok", "error"):
        if said != expect[0]:
            return f"reference says {expect[0]}, reviewer says {said}"
        fixes = verdict.get("corrections") or []
        if expect[0] == "error" and item["kind"] != "usage" and fixes and not any(same(f, r) for f in fixes for r in expect[1]):
            return "reviewer's correction is not among the references"
        return None
    answer = verdict.get("answer") or ""
    if expect[0] == "first":
        return first_problem(answer, expect[1], expect[2])
    missing = missing_idea(answer, expect[1])
    if missing:
        return f"answer lacks an expected idea: {missing}"
    if expect[2] and re.search(expect[2], normalise(answer)):
        return "answer matches the banned pattern"
    return None


def main():
    command, split = sys.argv[1], sys.argv[2]
    if command == "export":
        only = sys.argv[sys.argv.index("--only") + 1].split(",") if "--only" in sys.argv else BUCKETS
        with open(sys.argv[3], "w") as out:
            for item in items(split):
                if item["bucket"] not in only:
                    continue
                shown = {k: item[k] for k in ("id", "kind", "text", "word", "sense") if k in item}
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
            problem = disagreement(item, verdicts.get(item["id"]))
            if problem:
                found += 1
                verdict = verdicts[item["id"]]
                print(json.dumps({"id": item["id"], "problem": problem, "text": item["text"], "reference": item["row"],
                                  "reviewer": {k: verdict.get(k) for k in ("verdict", "corrections", "answer", "note")}},
                                 ensure_ascii=False))
        print(f"{found} disagreements in {total} reviewed items", file=sys.stderr)
    else:
        raise SystemExit(__doc__)


if __name__ == "__main__":
    main()
