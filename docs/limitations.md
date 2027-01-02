# Known limitations

## Learning content

- No human review: the definitions, examples and tasks were written for this project with AI assistance and
  checked by automated rules only. See [CONTENT.md](CONTENT.md).
- 4,754 of the 6,325 meanings are machine-written and accepted by a second model and rules. In an
  AI-assisted sample of 60, about 3% of definitions were loose or wrong, and a few collocations and topic
  labels were odd. See [VOCABULARY.md](VOCABULARY.md#writing-and-accepting-entries).
- No psychometric calibration: difficulty bands follow word frequency, and nothing predicts an exam score or
  a CEFR level. The starting-point check was written for this app and has not been validated with learners;
  see [assessment.md](assessment.md). Someone who rules out choices and picks, without marking it as a guess,
  is often placed too high. There is no way to cross choices out.
- The smallest daily study time a plan offers is 10 minutes.
- A plan can leave out one planned absence at a time. Days away are study days removed, not a pause in the
  review dates.
- The daily number of new words a plan allows is a simulated estimate, including the month of reviews that
  follows, until the app has a week of your own pace.
- Each word has only a few typed prompts. Once a learner has seen them all, no further week-later check
  can be given: the word is still reviewed, and the app says its evidence is pending, but it cannot be
  counted as retained until new prompts ship.
- No tasks yet practise register (formal or informal choice) or telling near-synonyms apart.
- Lessons choose words by level, topic balance and list order, not by how useful each word is to the
  learner, and a paused lesson is not planned again.

## Speech

- Pronunciation is not scored; the reasons are in the
  [pronunciation evaluation](../tools/pron-eval/README.md#decision).
- The light voice (Kristin) is noticeably less clear than the natural voices; no listening test with people
  was run. See the [voice measurements](../tools/speech-eval/README.md#voices).
- Recognition is for practice: recognisers mishear, especially with accents.
- A natural voice chosen for lessons (about 100 MB) is loaded when a word is read aloud.

## Tutor

- Provisional. On 527 held-out sentences, run on a desktop, E4B (the Balanced tier) judged word use correctly
  88% of the time (aim 90%), passed 18% of faulty sentences as correct, and noticed only 11 of 25 uses of a word
  in another meaning. E2B (the Light tier, for smaller phones) gave a wrong verdict on one sentence in six and noticed no other
  meaning. Light often accepts a word used in another meaning. Only 12B, not yet run on a phone, reached the usage aim (93%). No model reached 99% valid structured
  answers on the first try ([evaluation](../tools/tutor-eval/results/README.md)). These figures predate a later
  rule that treats a sentence using the word as another part of speech as off-task, not wrong, when the
  model finds its English acceptable on its own; the rule was checked on the tuning sentences only.
- Feedback can be wrong, and so can its explanation (in a device test one called a pronoun a preposition, and
  in a walkthrough Light said a word was used instead of itself; that one kind is now replaced, others are
  not). An answer can be hidden in the app.
- Optional, and needs a phone with enough memory and storage. Without a model, everything else works;
  only the learner's own sentences are left unchecked.
- Gemma 4 12B is not listed for Android by its publisher (desktop and web only), and it has not run on a phone.
  In a 16 GB Android emulator no graphics processor was usable and, on the main processor, a check took about a
  minute and 6.7 GB of memory; one run was closed by Android for lack of memory. So the app offers it but does
  not suggest it, runs it on the graphics processor only, and uses it only after it passes the on-phone test.
- The smaller GPU-only 12B file (`-gpu`, 6.4 GB) is not offered: its publisher built it for desktop and web
  graphics processors, and it has not been tried on a phone.
- Graphics processor use, speculative decoding and speeds are chosen by the on-phone test; none of it was
  measured on a phone. Neural processing units (NPUs) are not used.

## Devices and backups

- No automatic exchange while two devices are both open; each exchange is started by hand.
- Empty lists, the order of lists, set-aside records and question reports stay on the device they were made
  on; backups carry them, exchange files don't.
- A record that conflicts with a different one under the same id can only be discarded.
- A finished lesson of fewer than five questions, with the day's review plan not complete, counts toward the
  habit view only on the device that ran it.
- A backup copies the learner database, including content installed from word packages.
- Quick Share, USB transfer and two physical devices of different brands are untested.

## Testing and distribution

- No physical Android device was used: results come from emulators and a desktop.
- TalkBack and other screen readers have not been tried by a person.
- No learner has been observed using the app. Walkthroughs were carried out by AI on an emulator, which is
  not usability research. No fresh walkthrough followed the last round of fixes.
- GitHub releases are signed with the owner's key. No Google Play upload key or Play App Signing exists yet.
- A public Google Play release with the tutor is blocked by the
  [AI flagging rule](store/checklist.md#open-decision-ai-flagging).
