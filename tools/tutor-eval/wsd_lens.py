#!/usr/bin/env python3
"""Whether Glite LENS, a sense-embedding model, would catch words used in another meaning.

    python3 -I tools/tutor-eval/wsd_lens.py --checkpoint best_model.ckpt --tokenizer DIR --out OUT.json

An experiment only: the LENS weights are CC BY-NC 4.0, so the app cannot ship them. Needs torch and
transformers. The checkpoint is read with weights_only=True; this script re-implements the published input
format instead of running the authors' code. Candidate meanings are Open English WordNet 2025 senses of the
word with the asked class; the asked meaning is the one whose gloss is nearest to the case's description.
A case is flagged when another sense outscores the asked one by more than a margin, which is chosen on the
dev split to flag at most 5% of right uses, then applied to test and v2.
"""

from __future__ import annotations

import argparse
import json
import pathlib
import re
import sys
import time

import torch
from transformers import AutoConfig, AutoModel, AutoTokenizer

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent.parent / "dataset-builder"))
from candidates import CACHE, verified  # noqa: E402
from vsbuild import oewn  # noqa: E402

POS_LABEL = {"noun": "noun", "verb": "verb", "adjective": "adj", "adverb": "adv", "phrasal verb": "verb"}


def objective(path: pathlib.Path, prefix: str) -> list[dict]:
    rows, index = [], 0
    for line in path.read_text().splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        index += 1
        fields = [f.strip() for f in line.split(" ~ ")]
        head = re.fullmatch(r"([^\[]+?)\s*(?:\[([^\]]*)])?", fields[0])
        word, pos, meaning, sentence, expect = head[1], *fields[1:5]
        forms = [f.strip() for f in re.split("[,|]", head[2] or "") if f.strip()]
        kind = {"sense": "other_meaning", "ok": "right_use"}.get(expect)
        if expect.startswith("fix:"):
            kind = "right_use"  # A grammar slip, with the asked meaning.
        if kind:
            rows.append({"case": f"{prefix}objective-{index:03d}", "word": word, "forms": forms, "pos": pos,
                         "meaning": meaning, "sentence": sentence, "kind": kind})
    return rows


def usage(directory: pathlib.Path, prefix: str) -> list[dict]:
    facts = json.loads((HERE / "cases/facts.json").read_text())
    rows, index = [], 0
    for line in (directory / "usage.txt").read_text().splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        index += 1
        word, sentence, label = (f.strip() for f in line.split(" ~ "))
        fact = facts[word.lower()]
        if label == "correct":
            rows.append({"case": f"{prefix}usage-{index:03d}", "word": fact["lemma"], "forms": fact.get("forms", []),
                         "pos": fact["pos"], "meaning": fact["meaning"], "sentence": sentence, "kind": "right_use"})
    return rows


def inflections(word: str) -> set[str]:
    forms = {word, word + "s", word + "es", word + "ed", word + "d", word + "ing"}
    if word.endswith("e"):
        forms |= {word[:-1] + "ing"}
    if word.endswith("y"):
        forms |= {word[:-1] + "ies", word[:-1] + "ied"}
    if len(word) > 2:
        forms |= {word + word[-1] + "ed", word + word[-1] + "ing"}
    return forms


def span(row: dict) -> tuple[int, int] | None:
    first, *rest = row["word"].split()
    candidates = sorted(set(row["forms"]) | inflections(first) | {row["word"]}, key=len, reverse=True)
    match = None
    for form in candidates:
        match = re.search(rf"(?<![\w'-]){re.escape(form)}(?![\w-])", row["sentence"], re.I)
        if match:
            break
    if not match:
        return None
    end = match.end()
    for particle in rest:  # A separated phrasal verb: pool from the verb to its particle.
        found = re.compile(rf"\b{re.escape(particle)}\b", re.I).search(row["sentence"], end)
        if found:
            end = found.end()
    return match.start(), end


def gloss(lemma: str, pos: str, definition: str, synonyms: list[str], examples: list[str]) -> str:
    return " | ".join([
        f"headword={lemma}", f"pos={pos}", f"definition={definition}",
        f"synonyms={{{', '.join(synonyms)}}}", f"examples={{{'; '.join(examples)}}}",
    ])


def inventory() -> dict[tuple[str, str], list[dict]]:
    meanings = oewn.load(verified("oewn", oewn.ARCHIVE, CACHE / "oewn-2025/download"))
    members: dict[str, list[str]] = {}
    for m in meanings:
        members.setdefault(m.synset, []).append(m.lemma)
    senses: dict[tuple[str, str], list[dict]] = {}
    for m in meanings:
        synonyms = [w for w in members[m.synset] if w.lower() != m.lemma.lower()]
        senses.setdefault((m.lemma.lower(), m.pos), []).append(
            {"synset": m.synset, "definition": m.definition, "synonyms": synonyms, "examples": list(m.examples)})
    return senses


class Lens:
    def __init__(self, checkpoint: pathlib.Path, tokenizer: pathlib.Path, device: str):
        self.tokenizer = AutoTokenizer.from_pretrained(str(tokenizer))
        config = AutoConfig.from_pretrained(str(tokenizer))
        state = torch.load(checkpoint, map_location="cpu", weights_only=True)["model_state_dict"]
        self.encoders = {}
        for tower in ("context_encoder", "gloss_encoder"):
            model = AutoModel.from_config(config)
            prefix = tower + "."
            missing, unexpected = model.load_state_dict(
                {k[len(prefix):]: v for k, v in state.items() if k.startswith(prefix)}, strict=False)
            if unexpected or any("head" not in k and "pooler" not in k for k in missing):
                raise SystemExit(f"weights do not match: missing {missing[:3]}, unexpected {unexpected[:3]}")
            self.encoders[tower] = model.to(device).eval()
        self.device = device

    @torch.inference_mode()
    def glosses(self, texts: list[str]) -> torch.Tensor:
        vectors = []
        for start in range(0, len(texts), 64):
            batch = self.tokenizer(texts[start:start + 64], padding=True, truncation=True, max_length=512,
                                   return_tensors="pt").to(self.device)
            vectors.append(self.encoders["gloss_encoder"](**batch).last_hidden_state[:, 0].float())
        return torch.cat(vectors)

    @torch.inference_mode()
    def context(self, sentence: str, start: int, end: int) -> torch.Tensor:
        encoded = self.tokenizer(sentence, add_special_tokens=False, return_offsets_mapping=True)
        offsets = encoded["offset_mapping"][:322]
        ids = [self.tokenizer.cls_token_id, *encoded["input_ids"][:322], self.tokenizer.sep_token_id]
        mask = [0.0] + [1.0 if s < end and e > start else 0.0 for s, e in offsets] + [0.0]
        input_ids = torch.tensor([ids], device=self.device)
        hidden = self.encoders["context_encoder"](input_ids=input_ids).last_hidden_state[0].float()
        weights = torch.tensor(mask, device=self.device).unsqueeze(-1)
        return (hidden * weights).sum(0) / weights.sum().clamp(min=1)


def judge(lens: Lens, senses: dict, rows: list[dict]) -> list[dict]:
    results = []
    for row in rows:
        pos = row["pos"]
        candidates = senses.get((row["word"].lower(), "verb" if pos == "phrasal verb" else pos), [])
        found = span(row)
        if not candidates or not found:
            results.append(row | {"scored": False, "margin": None, "why": "no senses" if found else "word not found"})
            continue
        label = POS_LABEL[pos]
        texts = [gloss(row["word"], label, c["definition"], c["synonyms"], c["examples"]) for c in candidates]
        vectors = lens.glosses(texts + [gloss(row["word"], label, row["meaning"], [], [])])
        asked = torch.nn.functional.cosine_similarity(vectors[:-1], vectors[-1:]).argmax().item()
        scores = vectors[:-1] @ lens.context(row["sentence"], *found)
        others = [s for i, s in enumerate(scores.tolist()) if i != asked]
        margin = max(others) - scores[asked].item() if others else float("-inf")
        results.append(row | {"scored": True, "margin": margin, "senses": len(candidates),
                              "asked": candidates[asked]["definition"],
                              "predicted": candidates[int(scores.argmax())]["definition"]})
    return results


def rate(results: list[dict], kind: str, threshold: float) -> str:
    rows = [r for r in results if r["kind"] == kind]
    flagged = sum(r["scored"] and r["margin"] > threshold for r in rows)
    return f"{flagged}/{len(rows)} ({100 * flagged / max(1, len(rows)):.1f}%)"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--checkpoint", type=pathlib.Path, required=True)
    parser.add_argument("--tokenizer", type=pathlib.Path, required=True)
    parser.add_argument("--out", type=pathlib.Path, required=True)
    parser.add_argument("--device", default="cuda" if torch.cuda.is_available() else "cpu")
    args = parser.parse_args()

    senses = inventory()
    lens = Lens(args.checkpoint, args.tokenizer, args.device)
    splits = {
        "dev": objective(HERE / "cases/objective/dev.txt", "dev-") + usage(HERE / "cases/dev", "dev-"),
        "test": objective(HERE / "cases/objective/test.txt", "test-"),
        "v2": usage(HERE / "cases/v2", "v2-"),
    }
    results = {name: judge(lens, senses, rows) for name, rows in splits.items()}

    # The lowest margin that flags at most 5% of the right uses on dev.
    right = sorted((r["margin"] for r in results["dev"] if r["kind"] == "right_use" and r["scored"]), reverse=True)
    allowed = int(0.05 * sum(r["kind"] == "right_use" for r in results["dev"]))
    threshold = max(0.0, right[allowed] if len(right) > allowed else 0.0)

    summary = {"threshold": threshold}
    for name, rows in results.items():
        summary[name] = {
            "wrongSenseFlagged": rate(rows, "other_meaning", 0.0), "rightUseFlagged": rate(rows, "right_use", 0.0),
            "wrongSenseFlaggedAtThreshold": rate(rows, "other_meaning", threshold),
            "rightUseFlaggedAtThreshold": rate(rows, "right_use", threshold),
            "unscored": sum(not r["scored"] for r in rows),
        }
    cpu = Lens(args.checkpoint, args.tokenizer, "cpu")
    sample = [r for r in results["test"] if r["scored"]][:50]
    started = time.perf_counter()
    for row in sample:
        cpu.context(row["sentence"], *span(row))
    summary["cpuContextMs"] = round((time.perf_counter() - started) * 1000 / max(1, len(sample)), 1)
    args.out.write_text(json.dumps({"summary": summary, "cases": results}, indent=1) + "\n")
    print(json.dumps(summary, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
