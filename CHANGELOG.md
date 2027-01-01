# Changelog

Versions follow [SemVer](https://semver.org/). Dates are ISO 8601.

## 0.1.0-alpha.1 (2027-01-01)

First public alpha, a pre-release on GitHub. Not published to any app store.

- Course: 6,325 word meanings with 121,893 exercises of 27 types (1,570 written for the app, 4,755
  machine-written and accepted by a second model and rules), goals for exam and general English, a short
  adaptive check, FSRS-6 review scheduling, delayed checks, progress reports, reminders and optional habit
  milestones.
- Exam and goal practice: original tasks for each exam's writing and speaking, with illustrations and charts
  for description tasks; reading and listening for CELPIP, TOEFL and the Duolingo English Test; custom goals
  with their own name and task kinds.
- Library: search and filters; your own words from pasted text, TXT or CSV; `.lexpack` word packages.
- Speech: offline system voices or optional sherpa-onnx voice packs (Kokoro, Kristin) and recognisers
  (Moonshine, Whisper), recording and comparison, shadowing and minimal pairs. Pronunciation is not scored.
- Sentence checker: an optional on-device model (Gemma 4 12B, E4B or E2B through LiteRT-LM, or none) judges
  how a word is used in the learner's own sentence, answers short questions about that feedback and can be
  flagged. Models are listed with our measured accuracy and what suits the phone, downloaded through the
  browser, verified byte for byte and tested on the phone (graphics or main processor, speculative decoding);
  a working model stays until its replacement passes. Its quality is provisional; see the evaluation in
  `tools/tutor-eval`.
- Devices: encrypted exchange over Bluetooth or files, backup, restore and erase.
