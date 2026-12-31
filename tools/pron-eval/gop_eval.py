"""Phone-level pronunciation scores from a pretrained CTC phone model, compared with expert ratings.

Goodness of pronunciation (GOP) without forced alignment, following Cao et al., Interspeech 2024:

    gop_i = log P(audio | expected phones) - log P(audio | phone i replaced by any phone, or dropped)

computed with the CTC forward algorithm. Each expected phone accepts a set of the model's symbols, so normal
American and Canadian variants (a tapped t, cot-caught, weak vowels) are not marked down. Thresholds are
chosen on the training split and measured on the test split.

    python3 gop_eval.py --corpus speechocean762 --model MODEL_DIR --kind espeak --out results.json

Needs torch, transformers, numpy and soundfile. The corpus is SpeechOcean762 (openslr.org/101, CC BY 4.0).
Desktop measurement: speed figures are not phone measurements.
"""

from __future__ import annotations

import argparse
import json
import math
import pathlib
import platform
import statistics
import time

import numpy as np
import soundfile
import torch
import transformers

# ARPAbet (stress removed) to the model symbols that count as that sound.
SYMBOLS = {
    "espeak": {
        "AA": "ɑː ɑ ɔ", "AE": "æ a", "AH": "ʌ ə ɐ", "AO": "ɔː ɔ oː ɑː", "AW": "aʊ", "AY": "aɪ", "B": "b",
        "CH": "tʃ", "D": "d ɾ", "DH": "ð", "EH": "ɛ e", "ER": "ɚ ɜː ɜ", "EY": "eɪ e eː", "F": "f", "G": "ɡ",
        "HH": "h", "IH": "ɪ ᵻ", "IY": "iː i", "JH": "dʒ", "K": "k", "L": "l", "M": "m", "N": "n", "NG": "ŋ",
        "OW": "oʊ o oː", "OY": "ɔɪ", "P": "p", "R": "ɹ r", "S": "s", "SH": "ʃ", "T": "t ɾ ʔ", "TH": "θ",
        "UH": "ʊ", "UW": "uː u", "V": "v", "W": "w", "Y": "j", "Z": "z", "ZH": "ʒ",
    },
    "gruut": {
        "AA": "ɑ ɔ", "AE": "æ", "AH": "ʌ ə", "AO": "ɔ ɑ", "AW": "aʊ", "AY": "aɪ", "B": "b", "CH": "t͡ʃ",
        "D": "d", "DH": "ð", "EH": "ɛ", "ER": "ɚ", "EY": "eɪ", "F": "f", "G": "ɡ", "HH": "h", "IH": "ɪ",
        "IY": "i", "JH": "d͡ʒ", "K": "k", "L": "l", "M": "m", "N": "n", "NG": "ŋ", "OW": "oʊ", "OY": "ɔɪ",
        "P": "p", "R": "ɹ", "S": "s", "SH": "ʃ", "T": "t", "TH": "θ", "UH": "ʊ", "UW": "u", "V": "v",
        "W": "w", "Y": "j", "Z": "z", "ZH": "ʒ",
    },
}
SPECIAL = {"<pad>", "<s>", "</s>", "<unk>", "[PAD]", "[UNK]", "|"}
CORRECT, WRONG = 1.8, 1.0  # Mean of five ratings from 0 to 2: at least 1.8 is right, below 1.0 is wrong.


class Phone:
    def __init__(self, name: str, word: int, score: float):
        self.name, self.word, self.score = name, word, score


def utterances(corpus: pathlib.Path, split: str) -> list[dict]:
    scores = json.loads((corpus / "resource/scores.json").read_text(encoding="utf-8"))
    paths = dict(line.split(None, 1) for line in (corpus / split / "wav.scp").read_text().splitlines())
    items = []
    for key in sorted(paths):
        phones, words = [], []
        for index, word in enumerate(scores[key]["words"]):
            for name, value in zip(word["phones"], word["phones-accuracy"], strict=True):
                phones.append(Phone(name.rstrip("012"), index, float(value)))
            words.append(float(word["accuracy"]))
        items.append({"key": key, "audio": corpus / paths[key].strip(), "phones": phones, "words": words})
    return items


class Model:
    def __init__(self, directory: pathlib.Path, kind: str, device: str):
        self.device = device
        self.extractor = transformers.Wav2Vec2FeatureExtractor.from_pretrained(directory)
        self.network = transformers.Wav2Vec2ForCTC.from_pretrained(directory).to(device).eval()
        vocabulary = json.loads((directory / "vocab.json").read_text(encoding="utf-8"))
        self.blank = self.network.config.pad_token_id
        self.silent = [self.blank] + ([vocabulary["|"]] if "|" in vocabulary else [])
        self.anything = [i for s, i in vocabulary.items() if s not in SPECIAL and i != self.blank]
        missing = {s for symbols in SYMBOLS[kind].values() for s in symbols.split() if s not in vocabulary}
        self.sets = {a: [vocabulary[s] for s in symbols.split() if s in vocabulary] for a, symbols in SYMBOLS[kind].items()}
        empty = [a for a, ids in self.sets.items() if not ids]
        if empty:
            raise SystemExit(f"no model symbol for {empty}; missing {missing}")

    def log_probs(self, samples: np.ndarray) -> np.ndarray:
        inputs = self.extractor(samples, sampling_rate=16000, return_tensors="pt").input_values.to(self.device)
        with torch.no_grad():
            logits = self.network(inputs).logits[0]
        return torch.log_softmax(logits, dim=-1).float().cpu().numpy()


def forward(emit: np.ndarray, blank: np.ndarray, skip: np.ndarray, lengths: np.ndarray) -> np.ndarray:
    """CTC log-likelihoods for several sequences at once.

    emit[v, j, t] is the log-probability that frame t is phone j of sequence v, blank[t] that it is silence;
    skip[v, j] allows phone j to follow phone j - 1 without silence between (not for a repeated phone).
    """
    variants, size, frames = emit.shape
    states = 2 * size + 1
    alpha = np.full((variants, states), -np.inf)
    alpha[:, 0] = blank[0]
    alpha[:, 1] = emit[:, 0, 0]
    allow = np.full((variants, states), -np.inf)  # From two states back: only phone to phone.
    allow[:, 3::2] = np.where(skip[:, 1:], 0.0, -np.inf)
    for t in range(1, frames):
        step = alpha.copy()
        step[:, 1:] = np.logaddexp(step[:, 1:], alpha[:, :-1])
        step[:, 2:] = np.logaddexp(step[:, 2:], alpha[:, :-2] + allow[:, 2:])
        step[:, 0::2] += blank[t]
        step[:, 1::2] += emit[:, :, t]
        alpha = step
    ends = 2 * lengths
    rows = np.arange(variants)
    return np.logaddexp(alpha[rows, ends], alpha[rows, ends - 1])


def scores(model: Model, log_probs: np.ndarray, names: list[str]) -> tuple[np.ndarray, float]:
    """GOP for every expected phone, and the average log-likelihood per frame of the expected phones."""
    frames = len(log_probs)
    blank = np.logaddexp.reduce(log_probs[:, model.silent], axis=1)
    expected = np.stack([np.logaddexp.reduce(log_probs[:, model.sets[n]], axis=1) for n in names])
    anything = np.logaddexp.reduce(log_probs[:, model.anything], axis=1)
    count = len(names)
    repeats = np.array([False] + [names[j] == names[j - 1] for j in range(1, count)])

    # Row 0: the expected phones. Rows 1..n: phone i replaced by anything. Rows n+1..2n: phone i dropped.
    emit = np.full((2 * count + 1, count, frames), -np.inf)
    skip = np.zeros((2 * count + 1, count), dtype=bool)
    lengths = np.full(2 * count + 1, count)
    emit[0], skip[0] = expected, ~repeats
    for i in range(count):
        emit[1 + i] = expected
        emit[1 + i, i] = anything
        skip[1 + i] = ~repeats
        skip[1 + i, i] = True
        if i + 1 < count:
            skip[1 + i, i + 1] = True
        kept = [j for j in range(count) if j != i]
        row = 1 + count + i
        if kept:
            emit[row, : len(kept)] = expected[kept]
            skip[row, 1: len(kept)] = [names[kept[j]] != names[kept[j - 1]] for j in range(1, len(kept))]
        lengths[row] = max(1, len(kept))
    likelihood = forward(emit, blank, skip, lengths)
    correct = likelihood[0]
    anything_or_nothing = np.logaddexp(likelihood[1:1 + count], likelihood[1 + count:])
    return correct - anything_or_nothing, correct / frames


def pearson(a: list[float], b: list[float]) -> float:
    return float(np.corrcoef(a, b)[0, 1])


def threshold(values: list[float], budget: float) -> float:
    """The highest threshold that flags at most [budget] of these correct phones (flag when below)."""
    ordered = np.sort(np.array(values))
    return float(ordered[int(math.floor(budget * len(ordered)))])


def detection(results: list[dict], limits: dict[str, float], default: float) -> dict:
    flagged_correct = correct = caught = wrong = flags = flags_not_correct = 0
    for r in results:
        for p, g in zip(r["phones"], r["gop"]):
            flag = g < limits.get(p.name, default)
            flags += flag
            flags_not_correct += flag and p.score < CORRECT
            if p.score >= CORRECT:
                correct += 1
                flagged_correct += flag
            elif p.score < WRONG:
                wrong += 1
                caught += flag
    return {
        "falseFlagRate": flagged_correct / correct, "detectionRate": caught / wrong,
        "flaggedShare": flags / sum(len(r["phones"]) for r in results),
        "flagsOnNotFullyCorrect": flags_not_correct / max(1, flags), "correctPhones": correct, "wrongPhones": wrong,
    }


def operating_points(train: list[dict], test: list[dict]) -> list[dict]:
    """How trustworthy flags are at stricter settings, and when only the worst phone of an utterance is shown."""
    correct = [g for r in train for p, g in zip(r["phones"], r["gop"]) if p.score >= CORRECT]
    points = []
    for budget in (0.005, 0.01, 0.02, 0.05):
        limit = threshold(correct, budget)
        for single in (False, True):
            shown = []
            for r in test:
                flagged = [(g, p) for p, g in zip(r["phones"], r["gop"]) if g < limit]
                if single and flagged:
                    flagged = [min(flagged, key=lambda x: x[0])]
                shown += [p for _, p in flagged]
            wrong = sum(p.score < WRONG for r in test for p in r["phones"])
            points.append({
                "falseFlagBudget": budget, "oneCuePerUtterance": single, "cues": len(shown),
                "cuesOnWrongPhones": sum(p.score < WRONG for p in shown) / max(1, len(shown)),
                "cuesOnCorrectPhones": sum(p.score >= CORRECT for p in shown) / max(1, len(shown)),
                "wrongPhonesCaught": sum(p.score < WRONG for p in shown) / wrong,
            })
    return points


def run(model: Model, items: list[dict], report_every: int = 500) -> tuple[list[dict], dict]:
    results, inference, seconds = [], 0.0, 0.0
    for index, item in enumerate(items, 1):
        samples, rate = soundfile.read(item["audio"], dtype="float32")
        assert rate == 16000
        started = time.time()
        log_probs = model.log_probs(samples)
        inference += time.time() - started
        seconds += len(samples) / rate
        gop, fit = scores(model, log_probs, [p.name for p in item["phones"]])
        results.append({**item, "gop": gop.tolist(), "fit": float(fit)})
        if index % report_every == 0:
            print(f"  {index}/{len(items)}", flush=True)
    return results, {"audioSeconds": seconds, "modelRealTimeFactor": inference / seconds}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--corpus", type=pathlib.Path, required=True)
    parser.add_argument("--model", type=pathlib.Path, required=True)
    parser.add_argument("--kind", choices=sorted(SYMBOLS), required=True)
    parser.add_argument("--device", default="cuda" if torch.cuda.is_available() else "cpu")
    parser.add_argument("--limit", type=int, default=0, help="utterances per split, 0 for all")
    parser.add_argument("--false-flags", type=float, default=0.05, help="share of correct phones allowed to be flagged")
    parser.add_argument("--cache", type=pathlib.Path, help="keeps the model's scores, to re-analyse without it")
    parser.add_argument("--out", type=pathlib.Path)
    args = parser.parse_args()
    cache = json.loads(args.cache.read_text()) if args.cache and args.cache.exists() else None
    model = None if cache else Model(args.model, args.kind, args.device)
    splits = {}
    for split in ("train", "test"):
        items = utterances(args.corpus, split)
        if args.limit:
            items = items[:: max(1, len(items) // args.limit)][: args.limit]
        print(split, len(items), flush=True)
        if cache:
            results = [{**item, **cache[split]["utterances"][item["key"]]} for item in items]
            splits[split] = results, cache[split]["timing"]
        else:
            splits[split] = run(model, items)
    if args.cache and not cache:
        args.cache.write_text(json.dumps({
            split: {"timing": timing, "utterances": {r["key"]: {"gop": r["gop"], "fit": r["fit"]} for r in results}}
            for split, (results, timing) in splits.items()
        }))
    train, test = splits["train"][0], splits["test"][0]

    correct = [g for r in train for p, g in zip(r["phones"], r["gop"]) if p.score >= CORRECT]
    one = threshold(correct, args.false_flags)
    by_phone = {}
    for name in SYMBOLS[args.kind]:
        values = [g for r in train for p, g in zip(r["phones"], r["gop"]) if p.name == name and p.score >= CORRECT]
        if len(values) >= 100:
            by_phone[name] = threshold(values, args.false_flags)

    phones = [(p, g) for r in test for p, g in zip(r["phones"], r["gop"])]
    words, word_gop = [], []
    for r in test:
        for index, value in enumerate(r["words"]):
            mine = [g for p, g in zip(r["phones"], r["gop"]) if p.word == index]
            words.append(value)
            word_gop.append(statistics.mean(mine))
    humans = [p.score for p, _ in phones]
    report = {
        "model": (args.model / "REVISION").read_text().strip() if (args.model / "REVISION").exists() else None,
        "modelName": args.model.name, "symbols": args.kind, "device": args.device,
        "torch": torch.__version__, "transformers": transformers.__version__,
        "machine": f"{platform.system()} {platform.machine()}",
        "testUtterances": len(test), "testPhones": len(phones),
        "shareRatedWrong": sum(s < WRONG for s in humans) / len(humans),
        "shareRatedCorrect": sum(s >= CORRECT for s in humans) / len(humans),
        "phonePearson": pearson([g for _, g in phones], humans),
        "phonePearsonOfProbability": pearson([math.exp(min(0.0, g)) for _, g in phones], humans),
        "wordPearson": pearson(word_gop, words),
        "oneThreshold": {"threshold": one, **detection(test, {}, one)},
        "perPhoneThresholds": {"thresholds": by_phone, **detection(test, by_phone, one)},
        "operatingPoints": operating_points(train, test),
        **splits["test"][1],
    }
    print(json.dumps({k: v for k, v in report.items() if k not in ("perPhoneThresholds", "operatingPoints")}, indent=1))
    print("per phone:", {k: v for k, v in report["perPhoneThresholds"].items() if k != "thresholds"})
    for point in report["operatingPoints"]:
        print(f"false flags {point['falseFlagBudget']:.1%} one cue={point['oneCuePerUtterance']!s:5} cues {point['cues']:5} "
              f"on wrong {point['cuesOnWrongPhones']:.0%} on correct {point['cuesOnCorrectPhones']:.0%} "
              f"caught {point['wrongPhonesCaught']:.0%}")
    if args.out:
        args.out.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
