<p align="center"><img src="brand/feature-graphic.svg" alt="VocabSprig. Learn. Recall. Speak." width="640"></p>

# VocabSprig

**Learn. Recall. Speak.** An offline English vocabulary course for Android: practise what you actually
need, produce language of your own, find out exactly what to improve, and check days later that it lasted.

Created by Arash Sajjadi. Original concept, product direction and project ownership by Arash Sajjadi.

> Status: `0.1.0-alpha.1`. An alpha: not on any app store and not yet tested on a physical phone. What passed
> and what did not is in the [acceptance ledger](docs/ACCEPTANCE.md) and [known limitations](docs/limitations.md).

## What it does

- 6,325 word meanings with 121,893 exercises of 27 types, with goals for CELPIP, IELTS, TOEFL, the Duolingo
  English Test, PTE, Cambridge B2–C2, the Oxford Test of English, general English or a custom goal with your
  own exam name and task kinds. 1,570 meanings were written for the app; 4,755 more are machine-written
  for Open English WordNet meanings and accepted by a second model and automated rules,
  [not reviewed by a person](docs/VOCABULARY.md#writing-and-accepting-entries).
- A short adaptive check, FSRS-6 spaced review, a delayed check a week after first learning, and progress
  reports that show only what was measured.
- Your own words from pasted text, TXT or CSV, and `.lexpack` word packages.
- Speaking: record and compare, shadowing and minimal pairs, with the phone's offline voice or optional voice
  packs and recognisers. Pronunciation is not scored.
- Optional sentence feedback: Gemma 4 running on the phone through LiteRT-LM checks your sentence against what
  you are practising, and says when it isn't sure. One tap downloads Light or Balanced (High accuracy is not yet
  offered: it has not been tried on a physical phone); the phone checks it and then you can try it. Without it,
  everything else works and no sentence is marked right or wrong. Its quality is still provisional.
- Progress moves between your devices over Bluetooth or in encrypted files; backup, restore and erase.

## Privacy

The internet is used only to download the sentence feedback and speech files you choose, over HTTPS from their
publishers. There are no accounts, ads, analytics, subscriptions or cloud services, and nothing you write, say or
learn is sent anywhere. Moving your history between devices is something you start yourself. See
[privacy](docs/privacy.md).

## Install

1. On an Android 8 or newer phone, download
   [VocabSprig-0.1.0-alpha.1.apk](https://github.com/arashsajjadi/VocabSprig/releases/download/v0.1.0-alpha.1/VocabSprig-0.1.0-alpha.1.apk)
   (a pre-release; see the [release page](https://github.com/arashsajjadi/VocabSprig/releases/tag/v0.1.0-alpha.1)
   for its checksum and known limits), open it and allow your browser or file manager to install it.
2. Set a goal and start. Everything needed to study is inside the app.
3. Optional, in Settings: a voice and speech packs (from about 20 MB), and a sentence-checker model (12B
   6.9 GB, E4B 3.5 GB, E2B 2.5 GB, from its publisher under its terms). The download button opens the exact
   file in your browser; then choose it in the app. The app checks every byte, tests the model on your phone to
   pick the processor and settings, and keeps a model you already use until the new one passes.

## Build and test

Requirements: JDK 17, Python 3.10 or newer whose SQLite has FTS4, and the Android SDK with
`platforms;android-37.2` and `build-tools;36.0.0` (`ANDROID_HOME` set). Gradle 9.8.1 comes with the wrapper.
Dependency versions are locked and their checksums verified.

```bash
python3 -m unittest discover -s dataset-builder/tests   # content builder
cd android
./gradlew :app:testDebugUnitTest :app:lintDebug           # logic, screens and layout; lint
./gradlew :app:assembleDebug                              # installable APK (com.arashsajjadi.vocabsprig.debug)
./gradlew :app:assembleRelease :app:bundleRelease         # unsigned release APK and app bundle
./gradlew :app:smokeApi36DebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.arashsajjadi.vocabsprig.SmokeTest   # on an emulator
```

APKs appear in `android/app/build/outputs/apk/`. Device measurements and benchmarks are described in
[benchmarks](docs/benchmarks.md).

## Documents

[Architecture](docs/architecture.md) · [learning rules](docs/learning.md) · [content and rights](docs/CONTENT.md) ·
[word packages](docs/LEXPACK.md) · [sync and backup formats](docs/SYNC.md) · [privacy](docs/privacy.md) ·
[accessibility](docs/accessibility.md) · [performance](docs/performance.md) ·
[test results](docs/test-results.md) · [release](docs/RELEASE.md) · [store checklist](docs/store/checklist.md) ·
[changelog](CHANGELOG.md) · [contributing](CONTRIBUTING.md) · [security](SECURITY.md) ·
[third-party notices](THIRD_PARTY_NOTICES.md)

## Licence

Original source is licensed under [Apache-2.0](LICENSE), © 2026 Arash Sajjadi. Content, models, voices,
libraries and tools keep their own licences, listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

VocabSprig is independent. It is not affiliated with, endorsed by or approved by CELPIP, IELTS, ETS,
Duolingo, Pearson, Cambridge University Press & Assessment, Oxford University Press or any other exam
provider. Practice tasks are original and do not reproduce official test material.

Developed with AI-assisted software engineering using ChatGPT and Claude.
