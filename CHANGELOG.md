# Changelog

Versions follow [SemVer](https://semver.org/). Dates are ISO 8601.

## 0.1.0-alpha.3 (2027-01-01)

A pre-release on GitHub. It installs over 0.1.0-alpha.2 and keeps your progress.

- **Find my starting point** is always in Learn, even with a lesson paused, and never ends that lesson
  without asking. Each question gives a meaning and four single words of a similar kind, from a set that
  lessons don't use. The result shows at the end. "I don't know", Skip and "I guessed this one" are kept
  apart, and skipping or stopping early suggests nothing. The check changes only which new words come first.
- A word you said you know, and then recalled with its first letter shown, is asked once more without it on
  a later day before it is left out.
- Settings calls sentence feedback **AI sentence checker** and shows whether it is ready. Sentence practice
  always has a way to set it up, change it or manage it, and says why a model size isn't available. A phone
  that can't run any size is no longer invited to set one up. While a model downloads, both say so.
- An explanation that says a word was used instead of itself is not shown; the corrected sentence still is.
- The result of the starting-point check says how many answers a suggestion needs, and that missed words
  which suit your goal are taught first.
- Plainer wording for the daily estimate, empty library filters, the progress page before any answer, memory
  against storage, a running download and "Hide this answer".
- What was kept as "checked sentences" is now "practice sentences": a sentence only compared with an example
  was never checked.
- Starting a download with no connection says you're offline and that it may use mobile data once connected.
- Progress counts recall, choosing among words and recall with first letters separately, says when there are
  not enough answers yet, and no longer offers the starting-point check as if it measured what you kept.
- "I don't know" no longer looks like a mistake, Skip says that it counts neither way, and the buttons on a
  word card say what they do. Today reports a paused lesson that an update could not continue.
- Time away from the app no longer counts as time spent answering.
- Voice downloads say whether a size is the download or the space used on the phone.
- With a lesson paused, asking for a list, a word or a kind of practice now says so and offers to resume it or
  end it, instead of reopening it. Nothing typed is discarded without saying so first.
- Fixed: a word of your own without letters closed the app, and "Save plan" did nothing after undoing a
  restore.
- Removing a device with a new recovery key shows the key, and stopping a sync says what may already be saved.
- Editors and previews keep what you entered or ask before dropping it, search stays inside the chosen
  collection, and a list is called a list everywhere.
- Toggles are announced as on or off.
- Content: 5,224 questions for the starting-point check (133,351 exercises of 29 types).
- After updating, don't go back to an older version: it can't read the new history.

## 0.1.0-alpha.2 (2027-01-01)

A pre-release on GitHub. It installs over 0.1.0-alpha.1 and keeps your progress.

- Lessons teach before they ask. A new word is shown on its card, picked out, recalled with the choices in
  view, used, and typed alone at the end. A word can first be checked with one definition, four words and
  "I don't know"; picking it counts only as provisional recognition until it is recalled later. Five new words
  a day by default.
- Setup is a goal and a plan with sensible defaults, then **Start learning**; checking your level is optional.
- Learn puts sentence practice, sentence building and pronunciation practice one tap away, and groups exam
  tasks by skill.
- Sentence feedback checks your own sentence for grammar, meaning, collocation, register and naturalness,
  and says when it is unsure. When your sentence is correct but uses the word as the wrong part of speech, it
  can show a rewrite that has been checked again. The follow-up chat is gone.
- Models and voices download inside the app, with progress, cancel and resume; each file is checked byte for
  byte and each model tested on the phone before use. The app now asks for the internet for this only. A full
  phone is reported as a lack of space.
- Your plan can leave planned days away out of the remaining study days, the streak and reminders.
- Today and Learn always show the same lesson, counts and "done for today". Reviews are counted in words
  everywhere.
- Settings has six rows. Colours and text sizes are easier to read, and system bar icons stay visible when
  the app's theme differs from the phone's. The speech speed slider is gone, since every audio control can
  play slowly; a speed saved before can be set back to normal from a question's options.
- Progress invites a first lesson until there is something to show, counts words you used correctly in your
  own sentences, and says when a week-later check has no unused question left. Milestones are now awarded for
  words learned without a pretest.
- Library can filter by level.
- Content: an audit fixed meaning choices that gave themselves away by their style or offered two defensible
  answers, and gap options that stood out as rare or unlike words; words sharing a definition are accepted,
  one misleading entry is withheld and "impact" is added as a noun (6,325 meanings, 128,127 exercises of 28
  types).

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
