"""Word error rate and speed of the offline recognisers the app accepts, on a desktop CPU.

    python3 asr_eval.py --models DIR --librispeech DIR/LibriSpeech --speechocean DIR/speechocean762

Needs `pip install sherpa-onnx==2.0.4 soundfile numpy`. The datasets are LibriSpeech test-clean (native
audiobook speech) and SpeechOcean762 test (Mandarin-first-language adults and children); both CC BY 4.0.
Speed here is a desktop figure, not a phone measurement.
"""

from __future__ import annotations

import argparse
import json
import pathlib
import platform
import random
import re
import statistics
import time

import numpy as np
import sherpa_onnx
import soundfile

ONES = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen " \
       "seventeen eighteen nineteen".split()
TENS = "_ _ twenty thirty forty fifty sixty seventy eighty ninety".split()


def say(number: int) -> str:
    if number < 20:
        return ONES[number]
    if number < 100:
        return TENS[number // 10] + ("" if number % 10 == 0 else " " + ONES[number % 10])
    if number < 1000:
        return ONES[number // 100] + " hundred" + ("" if number % 100 == 0 else " " + say(number % 100))
    for size, name in ((1_000_000, "million"), (1000, "thousand")):
        if number >= size:
            return say(number // size) + f" {name}" + ("" if number % size == 0 else " " + say(number % size))
    return str(number)


def words(text: str, *, digit_by_digit: bool = False) -> list[str]:
    text = text.lower().replace("’", "'")
    spell = (lambda m: " ".join(ONES[int(d)] for d in m.group())) if digit_by_digit else (lambda m: say(int(m.group())))
    text = re.sub(r"\d{1,9}", spell, text)
    return re.findall(r"[a-z]+(?:'[a-z]+)?", text)


def errors(reference: list[str], hypothesis: list[str]) -> int:
    previous = list(range(len(hypothesis) + 1))
    for i, r in enumerate(reference, 1):
        current = [i] + [0] * len(hypothesis)
        for j, h in enumerate(hypothesis, 1):
            current[j] = min(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + (r != h))
        previous = current
    return previous[-1]


def librispeech(root: pathlib.Path) -> list[tuple[pathlib.Path, str]]:
    items = []
    for transcript in sorted(root.glob("test-clean/*/*/*.trans.txt")):
        for line in transcript.read_text().splitlines():
            key, text = line.split(" ", 1)
            items.append((transcript.parent / f"{key}.flac", text))
    return items


def speechocean(root: pathlib.Path) -> list[tuple[pathlib.Path, str]]:
    scp = dict(line.split(None, 1) for line in (root / "test/wav.scp").read_text().splitlines())
    text = dict(line.split(None, 1) for line in (root / "test/text").read_text().splitlines())
    return [(root / scp[key].strip(), text[key]) for key in sorted(scp)]


def recogniser(name: str, models: pathlib.Path, threads: int) -> sherpa_onnx.OfflineRecognizer:
    if name.startswith("whisper"):
        size = name.split("-")[1]
        directory = models / f"sherpa-onnx-whisper-{size}"
        return sherpa_onnx.OfflineRecognizer.from_whisper(
            encoder=str(directory / f"{size}-encoder.int8.onnx"), decoder=str(directory / f"{size}-decoder.int8.onnx"),
            tokens=str(directory / f"{size}-tokens.txt"), num_threads=threads)
    size = name.split("-")[1]
    directory = models / f"sherpa-onnx-moonshine-{size}-en-quantized-2026-02-27"
    return sherpa_onnx.OfflineRecognizer.from_moonshine_v2(
        encoder=str(directory / "encoder_model.ort"), decoder=str(directory / "decoder_model_merged.ort"),
        tokens=str(directory / "tokens.txt"), num_threads=threads)


def evaluate(name: str, models: pathlib.Path, items: list, threads: int, whisper_limit: int | None) -> dict:
    started = time.time()
    engine = recogniser(name, models, threads)
    whisper = name.startswith("whisper")
    load = time.time() - started
    total_errors = total_words = 0
    audio_seconds = busy = 0.0
    exact = 0
    factors = []
    for path, reference in items:
        samples, rate = soundfile.read(path, dtype="float32")
        started = time.time()
        stream = engine.create_stream()
        if whisper and whisper_limit:
            stream.set_option("max_tokens_per_second", str(whisper_limit))
        stream.accept_waveform(rate, samples)
        engine.decode_stream(stream)
        spent = time.time() - started
        hypothesis = stream.result.text
        expected = words(reference)
        wrong = min(errors(expected, words(hypothesis)), errors(expected, words(hypothesis, digit_by_digit=True)))
        total_errors += wrong
        total_words += len(expected)
        exact += wrong == 0
        seconds = len(samples) / rate
        audio_seconds += seconds
        busy += spent
        factors.append(spent / seconds)
    return {
        "model": name, "utterances": len(items), "words": total_words, "wer": total_errors / total_words,
        "sentencesExact": exact / len(items), "realTimeFactor": busy / audio_seconds,
        "medianRealTimeFactor": statistics.median(factors), "loadSeconds": load,
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--models", type=pathlib.Path, required=True)
    parser.add_argument("--librispeech", type=pathlib.Path)
    parser.add_argument("--speechocean", type=pathlib.Path)
    parser.add_argument("--sample", type=int, default=300, help="utterances per set, 0 for all")
    parser.add_argument("--threads", type=int, default=2)
    parser.add_argument("--whisper-tokens-per-second", type=int,
                        help="raise Whisper's default limit of 6, which cuts off some slow or repeated speech")
    parser.add_argument("--only", nargs="*", default=["whisper-tiny.en", "whisper-base.en", "moonshine-tiny", "moonshine-base"])
    parser.add_argument("--out", type=pathlib.Path)
    args = parser.parse_args()
    sets = {}
    for name, loader, root in (("librispeech-test-clean", librispeech, args.librispeech),
                               ("speechocean762-test", speechocean, args.speechocean)):
        if root:
            items = loader(root)
            if args.sample and len(items) > args.sample:
                items = random.Random("vocabsprig-asr-1").sample(items, args.sample)
            sets[name] = items
    results = []
    for model in args.only:
        for name, items in sets.items():
            limit = args.whisper_tokens_per_second
            result = {"set": name, **evaluate(model, args.models, items, args.threads, limit)}
            results.append(result)
            print(f"{model:16} {name:24} WER {result['wer']:6.1%}  exact {result['sentencesExact']:5.1%}  "
                  f"RTF {result['realTimeFactor']:.3f}  load {result['loadSeconds']:.2f}s", flush=True)
    if args.out:
        args.out.write_text(json.dumps({
            "sherpaOnnx": sherpa_onnx.__version__, "threads": args.threads, "seed": "vocabsprig-asr-1",
            "machine": f"{platform.system()} {platform.machine()}", "results": results,
        }, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
