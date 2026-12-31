"""Write the spoken clip the app uses to check an installed speech recogniser.

    python3 make_check_clip.py --kokoro KOKORO_DIR --lexicon lexicon.txt \
        --out ../../android/app/src/main/assets/speech/check.wav

Kokoro (Apache-2.0) speaks the sentence with the app's pronunciation list, and the app expects an installed
recogniser to hear the same words back. lexicon.txt is built by the app (android/app/build/generated/assets/).
"""

from __future__ import annotations

import argparse
import pathlib
import wave

import numpy as np

from tts_eval import voice

SENTENCE = "Please water the young plants before the weekend."  # Also in SpeechCheck.kt.
SPEAKER = 1  # af_bella
RATE = 16_000


def resample(samples: np.ndarray, rate: int) -> np.ndarray:
    """To 16 kHz: upsample to a common multiple, remove what would fold back, then decimate."""
    common = np.lcm(rate, RATE)
    up, down = common // rate, common // RATE
    stretched = np.zeros(len(samples) * up)
    stretched[::up] = samples * up
    taps = np.arange(-200, 201)
    cutoff = 0.5 / max(up, down)
    kernel = 2 * cutoff * np.sinc(2 * cutoff * taps) * np.hamming(len(taps))
    return np.convolve(stretched, kernel, mode="same")[::down]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--kokoro", type=pathlib.Path, required=True)
    parser.add_argument("--lexicon", type=pathlib.Path, required=True)
    parser.add_argument("--out", type=pathlib.Path, required=True)
    args = parser.parse_args()
    audio = voice(args.kokoro, str(args.lexicon), threads=4).generate(SENTENCE, sid=SPEAKER, speed=1.0)
    samples = resample(np.asarray(audio.samples), audio.sample_rate)
    pcm = np.clip(np.round(samples * 32767), -32768, 32767).astype("<i2")
    with wave.open(str(args.out), "wb") as out:
        out.setnchannels(1)
        out.setsampwidth(2)
        out.setframerate(RATE)
        out.writeframes(pcm.tobytes())
    print(f"{args.out}: {len(pcm) / RATE:.2f} s, {args.out.stat().st_size} bytes")


if __name__ == "__main__":
    main()
