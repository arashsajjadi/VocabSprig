<p align="center"><img src="brand/feature-graphic.svg" alt="VocabSprig. Learn. Recall. Speak." width="640"></p>

# VocabSprig

**Learn. Recall. Speak.** An offline English vocabulary course for Android: practise what you actually
need, produce language of your own, find out exactly what to improve, and check days later that it lasted.

Created by Arash Sajjadi. Original concept, product direction and project ownership by Arash Sajjadi.

> Status: `0.1.0-alpha.1`, under active development. What works and what does not is recorded in
> [docs/ACCEPTANCE.md](docs/ACCEPTANCE.md).

## Privacy in one paragraph

The app declares no `INTERNET` permission. There are no accounts, ads, analytics, subscriptions or cloud
services. Learning history stays on your devices; moving it between devices is something you start yourself.

## Build

Requirements: JDK 17, Python 3.10 or newer, and the Android SDK with `platforms;android-37.2` and
`build-tools;36.0.0` (`ANDROID_HOME` set). Gradle 9.8.1 comes with the wrapper.

```bash
cd android
./gradlew :app:testDebugUnitTest   # unit tests
./gradlew :app:assembleDebug       # installable debug APK (com.arashsajjadi.vocabsprig.debug)
```

The APK appears in `android/app/build/outputs/apk/debug/`.

## Licence

Original source is licensed under [Apache-2.0](LICENSE), © 2026 Arash Sajjadi. Content, models, voices,
libraries and tools keep their own licences, listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

VocabSprig is independent. It is not affiliated with, endorsed by or approved by CELPIP, IELTS, ETS,
Duolingo, Pearson, Cambridge University Press & Assessment, Oxford University Press or any other exam
provider. Practice tasks are original and do not reproduce official test material.

Developed with AI-assisted software engineering using ChatGPT and Claude.
