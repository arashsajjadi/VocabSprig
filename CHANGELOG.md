# Changelog

Versions follow [SemVer](https://semver.org/). Dates are ISO 8601.

## 0.1.0-alpha.1 (unreleased)

First alpha. Not published to any app store.

- Course: 1,570 word meanings with 30,452 original exercises of 27 types, goals for exam and general
  English, a short adaptive check, FSRS-6 review scheduling, delayed checks, progress reports, reminders and
  optional habit milestones.
- Library: search and filters; your own words from pasted text, TXT or CSV; `.lexpack` word packages.
- Speech: offline system voices or optional sherpa-onnx voice packs (Kokoro, Kristin) and recognisers
  (Moonshine, Whisper), recording and comparison, shadowing and minimal pairs. Pronunciation is not scored.
- Sentence checker: an optional on-device model (Gemma 4 through LiteRT-LM) judges how a word is used in
  the learner's own sentence, answers short questions about that feedback and can be flagged. Its quality is
  provisional; see the evaluation in `tools/tutor-eval`.
- Devices: encrypted exchange over Bluetooth or files, backup, restore and erase.
