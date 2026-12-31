"""Evaluates the pretrained GOPT model (Gong et al., ICASSP 2022) on SpeechOcean762, phone level.

    python3 -I gopt_eval.py --gopt GOPT_CHECKOUT --features FEATURES --corpus speechocean762 --out results.json

GOPT_CHECKOUT is https://github.com/YuanGongND/gopt at bed909daf8ec. FEATURES holds the Kaldi GOP features
made by gopt/run.sh. The features are prepared exactly as the project's gen_seq_data_phn.py does, and the
thresholds are chosen on the training set, as in gop_eval.py. Needs torch and numpy.
"""

import argparse
import hashlib
import importlib.util
import json
import pathlib
import re
import sys

import numpy as np
import torch

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from gop_eval import CORRECT, Phone, detection, operating_points, threshold  # noqa: E402

PINNED = {
    "src/models/gopt.py": "e63a178f5d32221ebc1233a4fe32dc12a092f804360b1782a6159d3185b3be34",
    "pretrained_models/gopt_librispeech/best_audio_model.pth": "ab07451e51648f9d2455505a51055b20ac4ad7921d771ccc5170ff486a826259",
}
NORM_MEAN, NORM_STD = 3.203, 4.045  # The LibriSpeech features' statistics, from GOPT's data loader.
LENGTH = 50


def pinned(checkout: pathlib.Path, name: str) -> pathlib.Path:
    path = checkout / name
    if hashlib.sha256(path.read_bytes()).hexdigest() != PINNED[name]:
        raise SystemExit(f"{name} is not the pinned file")
    return path


def load_model(checkout: pathlib.Path, device: str) -> torch.nn.Module:
    sys.dont_write_bytecode = True
    spec = importlib.util.spec_from_file_location("gopt_model", pinned(checkout, "src/models/gopt.py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    model = module.GOPT(embed_dim=24, num_heads=1, depth=3, input_dim=84)
    weights = pinned(checkout, "pretrained_models/gopt_librispeech/best_audio_model.pth")
    state = torch.load(weights, map_location="cpu", weights_only=True)
    model.load_state_dict({name.removeprefix("module."): value for name, value in state.items()})
    return model.to(device).eval()


def human_scores(corpus: pathlib.Path) -> dict[str, list[tuple[str, int, float]]]:
    """Per utterance, the phone, word number and score of each phone, rounded as the Kaldi recipe does."""
    scores = json.loads((corpus / "resource/scores.json").read_text(encoding="utf-8"))
    result = {}
    for utterance, info in scores.items():
        phones = []
        for index, word in enumerate(info["words"]):
            for name, value in zip(word["phones"], word["phones-accuracy"], strict=True):
                score = round(max(min(2.0, float(value)), 0.0) / 0.1) * 0.1
                phones.append((re.sub(r"[_\d].*", "", name), index, score))
        result[utterance] = phones
    return result


def read_features(path: pathlib.Path) -> dict[str, dict[int, np.ndarray]]:
    """Kaldi text vectors, `utterance.phone [ phone-id features... ]`, in file order."""
    result: dict[str, dict[int, np.ndarray]] = {}
    with path.open() as lines:
        for line in lines:
            key, _, rest = line.partition("[")
            utterance, index = key.strip().rsplit(".", 1)
            values = np.array(rest.rstrip().removesuffix("]").split(), dtype=np.float64)
            result.setdefault(utterance, {})[int(index)] = values
    return result


class Sequences:
    def __init__(self, features, labels, symbols, ids: dict[str, int]):
        count = len(features)
        self.utterances = list(features)
        self.features = np.zeros((count, LENGTH, 84), dtype=np.float32)
        self.phones = np.full((count, LENGTH), -1, dtype=np.int64)
        self.scores = np.full((count, LENGTH), -1.0, dtype=np.float32)
        self.mismatched = 0
        for row, utterance in enumerate(self.utterances):
            human = labels[utterance]
            rows = features[utterance]
            if sorted(rows) != list(range(len(human))):
                raise SystemExit(f"{utterance}: {len(rows)} feature rows for {len(human)} scored phones")
            for index, (phone, _, score) in enumerate(human):
                values = rows[index]
                self.mismatched += symbols[int(values[0])] != phone
                self.features[row, index] = (values[1:] - NORM_MEAN) / NORM_STD
                self.phones[row, index] = ids[phone]
                self.scores[row, index] = score

    def predict(self, model: torch.nn.Module, device: str) -> np.ndarray:
        output = []
        with torch.inference_mode():
            for start in range(0, len(self.utterances), 250):
                features = torch.from_numpy(self.features[start:start + 250]).to(device)
                phones = torch.from_numpy(self.phones[start:start + 250]).float().to(device)
                output.append(model(features, phones)[5].squeeze(2).cpu().numpy())
        return np.concatenate(output)


def as_results(sequences: Sequences, labels, predictions: np.ndarray) -> list[dict]:
    """The shape gop_eval's analysis reads: a higher value means a better phone."""
    return [
        {
            "phones": [Phone(name, word, score) for name, word, score in labels[utterance]],
            "gop": [float(x) for x in predictions[row, :len(labels[utterance])]],
        }
        for row, utterance in enumerate(sequences.utterances)
    ]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--gopt", type=pathlib.Path, required=True)
    parser.add_argument("--features", type=pathlib.Path, required=True)
    parser.add_argument("--corpus", type=pathlib.Path, required=True)
    parser.add_argument("--out", type=pathlib.Path, required=True)
    parser.add_argument("--device", default="cpu")
    args = parser.parse_args()

    symbols = {int(index): symbol for symbol, index in (
        line.split() for line in (args.features / "phones-pure.txt").read_text().splitlines())}
    labels = human_scores(args.corpus)
    train_features = read_features(args.features / "feat_train.txt")
    test_features = read_features(args.features / "feat_test.txt")
    # Phone numbers in order of first appearance in the training data, as the pretrained model was trained.
    ids: dict[str, int] = {}
    for utterance in train_features:
        for phone, _, _ in labels[utterance]:
            ids.setdefault(phone, len(ids))

    train = Sequences(train_features, labels, symbols, ids)
    test = Sequences(test_features, labels, symbols, ids)
    model = load_model(args.gopt, args.device)
    train_predictions = train.predict(model, args.device)
    test_predictions = test.predict(model, args.device)

    valid = test.phones >= 0
    truth, predicted = test.scores[valid], test_predictions[valid]
    train_results = as_results(train, labels, train_predictions)
    test_results = as_results(test, labels, test_predictions)
    correct = [g for r in train_results for p, g in zip(r["phones"], r["gop"]) if p.score >= CORRECT]
    limit = threshold(correct, 0.05)
    report = {
        "model": "GOPT, pretrained on LibriSpeech GOP features (bed909daf8ec)",
        "phoneInventory": len(ids),
        "trainUtterances": len(train.utterances),
        "testUtterances": len(test.utterances),
        "testPhones": int(valid.sum()),
        "phonesDisagreeingWithAlignment": train.mismatched + test.mismatched,
        "phonePcc": float(np.corrcoef(truth, predicted)[0, 1]),
        "phoneMse": float(np.mean((truth - predicted) ** 2)),
        "threshold": limit,
        "test": detection(test_results, {}, limit),
        "operatingPoints": operating_points(train_results, test_results),
    }
    args.out.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({k: v for k, v in report.items() if k != "operatingPoints"}, indent=2))
    for point in report["operatingPoints"]:
        print(point)


if __name__ == "__main__":
    main()
