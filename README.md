<p align="center"><img src="brand/feature-graphic.svg" alt="VocabSprig. Learn. Recall. Speak." width="640"></p>

# VocabSprig

**Learn. Recall. Speak.** An offline English vocabulary course for Android: practise what you actually
need, produce language of your own, find out exactly what to improve, and check days later that it lasted.

Created by Arash Sajjadi. Original concept, product direction and project ownership by Arash Sajjadi.

> Status: `0.1.0-alpha.3`. An alpha: not on any app store and not yet tested on a physical phone. What passed
> and what did not is in the [test results](docs/test-results.md) and [known limitations](docs/limitations.md);
> what changed is in the [changelog](CHANGELOG.md).

## What it does

- 6,325 word meanings with 133,351 exercises of 29 types, with goals for CELPIP, IELTS, TOEFL, the Duolingo
  English Test, PTE, Cambridge B2–C2, the Oxford Test of English, general English or a custom goal with your
  own exam name and task kinds. 1,571 meanings were written for the app; 4,754 more are machine-written
  for Open English WordNet meanings and accepted by a second model and automated rules,
  [not reviewed by a person](docs/VOCABULARY.md#writing-and-accepting-entries).
- An optional [starting-point check](docs/assessment.md) that decides which new words come first, FSRS-6
  spaced review, a delayed check a week after first learning, a plan that can leave out days you will be away,
  and progress reports that show only what was measured.
- Your own words from pasted text, TXT or CSV, and `.lexpack` word packages.
- Speaking: record and compare, shadowing and minimal pairs, with the phone's offline voice or optional voice
  packs and recognisers. Pronunciation is not scored.
- An optional AI sentence checker: Gemma 4 running on the phone through LiteRT-LM checks your sentence against
  what you are practising, and says when it isn't sure. One tap downloads Light or Balanced (High accuracy is not yet
  offered: it has not been tried on a physical phone); the phone checks it and then you can try it. Without it,
  everything else works and no sentence is marked right or wrong. Its quality is still provisional.
- Progress moves between your devices over Bluetooth or in encrypted files; backup, restore and erase.

## Privacy

The internet is used only to download the AI sentence checker and speech files you choose, over HTTPS from their
publishers. There are no accounts, ads, analytics, subscriptions or cloud services, and nothing you write, say or
learn is sent anywhere. Moving your history between devices is something you start yourself. See
[privacy](docs/privacy.md).

## Install

1. On an Android 8 or newer phone, download
   [VocabSprig-0.1.0-alpha.3.apk](https://github.com/arashsajjadi/VocabSprig/releases/download/v0.1.0-alpha.3/VocabSprig-0.1.0-alpha.3.apk)
   (a pre-release; the [release page](https://github.com/arashsajjadi/VocabSprig/releases/tag/v0.1.0-alpha.3)
   gives its checksum and known limits), open it and allow your browser or file manager to install it.
2. Choose a goal and press **Start learning**. Everything needed to study is inside the app and works in
   airplane mode.
3. Optional: Settings → AI sentence checker downloads Light (2.5 GB) or Balanced (3.5 GB); voices and speech
   recognisers (about 20 to 110 MB each) are offered where you first need them. Use Wi-Fi for large files.

**Upgrading from an earlier alpha:** install the new APK over the old app; don't uninstall, which would erase
your progress. Don't go back to an older version afterwards: it can't read the new history.

The APK is signed with certificate SHA-256
`1785080d63fc91e0dc6fcb1d2f425c7098103440862960d7d1dd2966a8f0c0a6`.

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
