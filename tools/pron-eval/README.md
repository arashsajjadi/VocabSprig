# Pronunciation scoring evaluation

Can the app tell a learner how well each sound was said? Measured on the SpeechOcean762 test set
([openslr.org/101](https://www.openslr.org/101/), CC BY 4.0): 2,500 utterances, 47,369 phones, read by
Mandarin-first-language adults and children and rated by five experts. Below, a phone is *wrong* if its mean
rating is under 1.0 of 2 (4.2% of phones) and *right* if it is at least 1.8 (87.9%).

## Methods

- **GOPT** ([Gong et al., 2022](https://github.com/YuanGongND/gopt), BSD-3-Clause), pretrained weights, with
  its required GOP features from the Kaldi LibriSpeech chain model
  ([kaldi-asr.org/models/m13](https://kaldi-asr.org/models/m13)). The features are rebuilt with the 2021 Kaldi
  recipe by [`gopt/run.sh`](gopt/run.sh) (Kaldi image pinned by digest, no network inside).
- **CTC goodness of pronunciation** without forced alignment (after Cao et al., 2024) with two Apache-2.0
  wav2vec2 phone recognisers, [`gop_eval.py`](gop_eval.py).

No model was trained. Thresholds are chosen on the training split so that at most a given share of right
phones is flagged, then applied to the test split.

```sh
gopt/run.sh M13_DIR speechocean762 WORK
python3 -I gopt_eval.py --gopt GOPT_CHECKOUT --features WORK/kaldi --corpus speechocean762 --out gopt.json
python3 gop_eval.py --corpus speechocean762 --model MODEL_DIR --kind espeak --out ctc.json
```

## Results

With thresholds set for a 5% false-flag budget:

| Method | Phone correlation with raters | Wrong phones flagged | Right phones flagged |
|---|---|---|---|
| GOPT with Kaldi features | 0.618 | 70.0% | 4.9% |
| CTC GOP, wav2vec2-lv-60-espeak | 0.490 | 61.6% | 5.3% |
| CTC GOP, wav2vec2-ljspeech-gruut | 0.289 | 18.5% | 4.6% |

GOPT's paper reports 0.612, so the reproduction matches.

What a learner would actually see at stricter settings: the share of flags that land on wrong and on right
phones (the rest are phones the raters scored in between), and the share of wrong phones caught.

| False-flag budget | GOPT: on wrong / right, caught | CTC espeak: on wrong / right, caught |
|---|---|---|
| 0.5% | 66% / 20%, 34% | 52% / 30%, 22% |
| 1% | 58% / 26%, 45% | 46% / 35%, 30% |
| 2% | 47% / 36%, 56% | 39% / 42%, 43% |
| 5% | 32% / 48%, 70% | 29% / 52%, 62% |

Raw numbers, including one-flag-per-utterance settings, are in [`results/`](results/).

## Decision

**The app does not score pronunciation.** It says there is no automatic score and asks the learner to compare
by ear, and offers listening (also slowly), recording and replaying, shadowing, minimal-pair discrimination,
stress guidance and transcript practice instead. A transcript is never presented as a judgement of how
something was said. Recorded on 2026-12-31 for these reasons:

1. The only rated data here covers one first language, in the corpus's own recording conditions: no other
   accents, noise or phone microphones. Results must not be generalised from one group of learners.
2. Even GOPT's strictest setting is wrong often: one flag in five points at a sound the raters judged right.
3. The Kaldi model GOPT needs states no licence, neither on its download page nor in its archives, so the app
   cannot offer it.
4. On a phone, GOPT needs Kaldi built for Android, which has not been done.

To reopen it: a licence for that model (or a licensed one, re-evaluated with GOPT), rated recordings from
speakers of other first languages made with phone microphones, then the Android port with checks that the
phone reproduces the desktop numbers.
