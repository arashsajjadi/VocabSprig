# Speech benchmarks

## Recognition

Desktop comparison of the offline English recognisers considered for VocabSprig, run with sherpa-onnx 2.0.4
on an Intel Core i7-14700F with 2 threads. It measures transcription only, not pronunciation, and its speed
figures are not phone measurements.

```sh
pip install sherpa-onnx==2.0.4 soundfile numpy
python3 asr_eval.py --models MODELS --librispeech LibriSpeech --speechocean speechocean762 --sample 300 \
  --threads 2 --out results.json
```

`MODELS` holds the unpacked sherpa-onnx releases. Data: [LibriSpeech](https://www.openslr.org/12) test-clean
(native read speech) and [SpeechOcean762](https://www.openslr.org/101) test (Mandarin-first-language adults
and children), both CC BY 4.0. Each set is a seeded sample of 300 utterances. Numbers in hypotheses are
written out before scoring.

### Results

| Model | Download | LibriSpeech WER | SpeechOcean762 WER | Real-time factor |
|---|---|---|---|---|
| Whisper tiny.en (int8) | 118 MB | 6.0% | 36.9% | 0.03 |
| Whisper base.en (int8) | 209 MB | 4.0% | 31.2% | 0.05–0.06 |
| Moonshine tiny (2026-02-27, quantised) | 30 MB | 4.8% | 40.7% | 0.01 |
| Moonshine base (2026-02-27, quantised) | 111 MB | 3.4% | 34.4% | 0.01–0.02 |

Raw numbers: [`results/asr-default-limit.json`](results/asr-default-limit.json).

Whisper stops after 6 tokens per second of audio by default, which cut off 4 transcripts. Allowing 12
(`--whisper-tokens-per-second 12`,
[`results/asr-whisper-12-tokens-per-second.json`](results/asr-whisper-12-tokens-per-second.json)) raised
SpeechOcean762 errors (tiny.en 37.6%, base.en 33.5%) without changing LibriSpeech, so the default stays.

### What the app offers

Moonshine base (fast, accurate on native speech), Moonshine tiny (small) and Whisper base.en (fewest errors
on accented speech, but larger and slower). Whisper tiny.en is left out: a 118 MB download that is less accurate
than Moonshine base on both sets.

### Limits

- The SpeechOcean762 reference is the prompt each speaker read, so its error rate includes the speakers' own
  reading mistakes.
- Only one first language is represented among the non-native speakers. No noise, device-microphone or other
  accent coverage was measured, and recogniser memory use was not measured.
- A transcript is never used to score pronunciation: recognisers guess likely words and can hide mistakes.

## Voices

How often two recognisers mishear an offline voice reading 60 example sentences from the app (seeded sample,
636 words, digits excluded), with sherpa-onnx 2.0.4 and 2 threads on the same desktop:

```sh
python3 tts_eval.py --content content.db --lexicon lexicon.txt --recognisers MODELS \
  --voice NAME=DIR[:SPEAKER] ... --repeats 3 --out results.json
```

`content.db` and `lexicon.txt` are built by the app. Piper and icefall voices vary from run to run (up to
about ±3 points between passes here), so three passes are averaged.

| Voice (American English) | Moonshine base WER | Whisper base.en WER | Real-time factor | Offered |
|---|---|---|---|---|
| Kokoro 0.19 int8, af_bella | 1.7% | 1.9% | 0.62 | yes |
| Kokoro 0.19 int8, am_adam | 2.1% | 0.9% | 0.60 | yes |
| Piper Kristin, medium int8 | 14.4% | 13.7% | 0.10 | yes, as the light voice |
| Piper John, medium int8 | 19.7% | 16.9% | 0.10 | no, Kristin is clearer |
| Piper LJSpeech, medium int8 | 19.5% | 17.1% | 0.11 | no, Kristin is clearer |
| Piper LibriTTS-R, medium int8 | 8.2% | 6.3% | 0.10 | no: fine-tuned from a voice made with research-only data |
| icefall LJSpeech, medium | 7.5% | 8.4% | 0.05 | no: no licence is stated for the weights |
| icefall LJSpeech, low | 9.9% | 9.7% | 0.04 | no: no licence is stated for the weights |

Raw numbers: [`results/voices-shipped-list.json`](results/voices-shipped-list.json).

The icefall medium voice is much clearer than the light voice on offer. If its publishers state a licence that
permits use, it should replace Kristin.

### Pronunciation list

The voices turn words into sounds with a pronunciation list, which the app builds from CMUdict. The list
published with these voices
([`piper`](results/voices-downloaded-list-piper-icefall.json), [`kokoro`](results/voices-downloaded-list-kokoro.json))
is not used: it has no published licence and includes entries from eSpeak NG (GPL-3.0). On the two bundled
voices the app's list does at least as well (Kristin 14.4% / 13.7% against 16.3% / 15.2%, Kokoro within a
point); on the voices not offered that list is still up to 2.5 points better.

How the app's list got there, on the same sentences: a plain CMUdict conversion was worst (LJSpeech 24.0% /
20.8%). Marking only primary stress, leaving short function words unstressed and using the weak article "a"
helped (two runs gave 20.8% / 18.7% and 22.3% / 20.4%). Then writing t as t instead of tapping it between
vowels, which these voices often slurred, took Kristin from 19.1% / 17.9% to 14.4% / 13.7% and LJSpeech to
19.5% / 17.1%.

### Limits

- A recogniser is not a listener: it finds mumbled or broken speech, not naturalness. No listening test with
  people was run.
- Desktop speed figures. On an x86_64 emulator Kristin ran at about 0.13 and Kokoro at 0.83–0.90 times real
  time; no phone was measured.

