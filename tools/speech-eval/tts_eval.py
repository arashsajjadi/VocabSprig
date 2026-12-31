"""How intelligible the offline voices are: example sentences from the app's catalogue are synthesised and
transcribed by two recognisers, and the word error rate against the sentence is reported.

    python3 tts_eval.py --content content.db --lexicon lexicon.txt --recognisers MODELS \
        --voice light=DIR --voice kokoro=DIR:1

content.db and lexicon.txt are built by the app (android/app/build/generated/assets/). Needs the same packages as asr_eval.py. A recogniser is not a listener: this finds mumbled or broken speech,
not naturalness. Piper and icefall voices vary from run to run, so the mean of several passes is reported
with the lowest and highest. Speed is a desktop figure.
"""

from __future__ import annotations

import argparse
import json
import pathlib
import random
import sqlite3
import statistics
import time

import sherpa_onnx

from asr_eval import errors, recogniser, words

RECOGNISERS = ["moonshine-base", "whisper-base.en"]


def sentences(content: pathlib.Path, count: int) -> list[str]:
    db = sqlite3.connect(content)
    rows = [text for (text,) in db.execute("SELECT text FROM example ORDER BY id") if not any(c.isdigit() for c in text)]
    db.close()
    return random.Random("vocabsprig-tts-1").sample(rows, count)


def voice(directory: pathlib.Path, lexicon: str, threads: int) -> sherpa_onnx.OfflineTts:
    model = str(next(directory.glob("*.onnx")))
    tokens = str(directory / "tokens.txt")
    if (directory / "voices.bin").exists():
        config = sherpa_onnx.OfflineTtsModelConfig(
            kokoro=sherpa_onnx.OfflineTtsKokoroModelConfig(
                model=model, voices=str(directory / "voices.bin"), tokens=tokens, lexicon=lexicon),
            num_threads=threads)
    else:
        config = sherpa_onnx.OfflineTtsModelConfig(
            vits=sherpa_onnx.OfflineTtsVitsModelConfig(model=model, tokens=tokens, lexicon=lexicon),
            num_threads=threads)
    return sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=config))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--content", type=pathlib.Path, required=True)
    parser.add_argument("--lexicon", type=pathlib.Path, required=True)
    parser.add_argument("--recognisers", type=pathlib.Path, required=True)
    parser.add_argument("--voice", action="append", required=True, help="NAME=DIR or NAME=DIR:SPEAKER")
    parser.add_argument("--sample", type=int, default=60)
    parser.add_argument("--repeats", type=int, default=3)
    parser.add_argument("--threads", type=int, default=2)
    parser.add_argument("--out", type=pathlib.Path)
    args = parser.parse_args()
    texts = sentences(args.content, args.sample)
    listeners = {name: recogniser(name, args.recognisers, args.threads) for name in RECOGNISERS}
    results = []
    for spec in args.voice:
        name, _, location = spec.partition("=")
        directory, _, speaker = location.partition(":")
        engine = voice(pathlib.Path(directory), str(args.lexicon), args.threads)
        rates = {r: [] for r in listeners}
        factors = []
        for _ in range(args.repeats):
            wrong = {r: 0 for r in listeners}
            total = 0
            for text in texts:
                started = time.time()
                audio = engine.generate(text, sid=int(speaker or 0), speed=1.0)
                factors.append((time.time() - started) / (len(audio.samples) / audio.sample_rate))
                expected = words(text)
                total += len(expected)
                for label, listener in listeners.items():
                    stream = listener.create_stream()
                    stream.accept_waveform(audio.sample_rate, audio.samples)
                    listener.decode_stream(stream)
                    wrong[label] += errors(expected, words(stream.result.text))
            for label in listeners:
                rates[label].append(wrong[label] / total)
        row = {"voice": name, "sentences": len(texts), "words": total, "passes": args.repeats,
               "wer": {r: {"mean": statistics.mean(v), "lowest": min(v), "highest": max(v)}
                       for r, v in rates.items()},
               "medianRealTimeFactor": statistics.median(factors)}
        results.append(row)
        print(f"{name:28} " + "  ".join(
            f"{r} {100 * v['mean']:4.1f}% ({100 * v['lowest']:.1f}–{100 * v['highest']:.1f})"
            for r, v in row["wer"].items()) + f"  RTF {row['medianRealTimeFactor']:.3f}", flush=True)
    if args.out:
        args.out.write_text(json.dumps({"sherpaOnnx": sherpa_onnx.__version__, "threads": args.threads,
                                        "results": results}, indent=2) + "\n")


if __name__ == "__main__":
    main()
