#!/usr/bin/env python3
"""Check authored content and list every quality-gate problem.

    python3 dataset-builder/check_content.py [files...]

With file arguments, only problems in those files are listed; duplicates are still checked against
everything in content/. Exit status 1 if anything is listed.
"""

from __future__ import annotations

import collections
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))

from vsbuild import content, materials  # noqa: E402


def main(arguments: list[str]) -> int:
    wanted = {pathlib.Path(a).name for a in arguments}
    topics = {t["id"] for t in json.loads((ROOT / "content/topics.json").read_text())}
    profiles = {p["id"] for p in json.loads((ROOT / "content/profiles.json").read_text())}
    entries, errors = content.read_entries(ROOT / "content/entries")
    for entry in entries:
        content.validate(entry, topics)
    errors += content.validate_set(entries)
    keys = {e.key for e in entries}
    surfaces = {e.key: e.surfaces for e in entries}
    for where, raw in materials.read_jsonl(ROOT / "content/passages"):
        errors += materials.check_passage(where, raw, topics, keys, surfaces)
    for where, raw in materials.read_jsonl(ROOT / "content/tasks"):
        errors += materials.check_task(where, raw, topics, profiles, keys)

    def selected(where: str) -> bool:
        return not wanted or where.split(":")[0] in wanted

    # Cross-file messages such as duplicate keys name the files anywhere in the text.
    problems = [e for e in errors if not wanted or any(f"{name}:" in e for name in wanted)]
    problems += [f"{e.origin} {e.key}: {'; '.join(e.problems)}" for e in entries if e.problems and selected(e.origin)]
    for line in problems:
        print(line)
    mine = [e for e in entries if selected(e.origin)]
    pos = collections.Counter(e.pos for e in mine)
    print(f"{len(mine)} entries, {sum(1 for e in mine if not e.problems)} passing; by part of speech: {dict(pos)}")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
