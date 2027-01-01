# Test results

Checks for 0.1.0-alpha.2, run on 2027-01-01 on a Linux desktop with JDK 17 and Android emulators. **No
physical Android device was used.**

## Automated tests

| Suite | Tests | Failed | Skipped |
|---|---:|---:|---:|
| Unit and Robolectric tests, including ten screen layouts (`:app:testDebugUnitTest`) | 530 | 0 | 1 |
| Content builder (`dataset-builder/tests`) | 55 | 0 | 0 |
| Tutor evaluation harness (`tools/tutor-eval`) | 13 | 0 | 0 |

The skipped test only writes the full planner comparison when asked. Android lint: 0 errors, 14 warnings (newer
tool versions, free-space API suggestions, target SDK and style). Dependency versions are locked and their
checksums verified during every build.

Continuous integration runs these suites, lint, the debug and release builds and a smoke flow on an emulator
for each push.

## Instrumented tests

API 36 emulator with 16 KB memory pages, 6 virtual CPUs and 6 GB of memory.

| Test | Result |
|---|---|
| `SmokeTest` on a fresh install: setup, a lesson, search, progress | Passed |
| `ReportDialogTest`, `CreateCollectionTest`, `KeystoreOnDeviceTest`, `ReminderRebootSetupTest` | Passed |
| `PerformanceOnDeviceTest` | Passed; [figures](performance.md#everyday-operations) |
| `TutorOnDeviceTest` with Gemma 4 E2B: install, device test, correct, wrong and missing-word sentences, release | Passed |
| `SpeechOnDeviceTest`: microphone recording and playback | Passed; the two voice-pack cases were skipped (no pack files pushed) |
| `SystemVoiceOnDeviceTest` | Failed as expected on this image: its voice engine writes no audio, which the app detects and shows text instead |
| `NearbyOverBluetoothTest` | Skipped: needs two devices |

Speech packs were last run through `SpeechOnDeviceTest` for 0.1.0-alpha.1; in this release the same files were
downloaded in the app on the emulator and used.

## Walkthrough on an emulator

The release build (R8), signed with a debug key, mostly in both themes: first launch and goal, optional level
check, lessons on several days with every exercise kind, the weekly check, progress, the library, every setting,
sentence feedback from download to a corrected sentence, pronunciation practice, and About. Downloads were
interrupted by airplane mode, a closed app, cancelling, a full disk and too little free space; a lesson was
interrupted by rotation, backgrounding and killing the process.

## Release build

`./gradlew :app:assembleRelease :app:bundleRelease`; the artifacts are unsigned until the owner's key signs
them.

| Check | Result |
|---|---|
| Universal APK, signed | 150.2 MB (alpha.1: 149.7 MB) |
| App bundle | 81.0 MB |
| Permissions | notifications, microphone, internet and network state, foreground service, Bluetooth (connect; the old permission up to Android 11), wake lock, start after boot |
| Android backup | off (`allowBackup=false`) |
| 16 KB memory pages | `zipalign -P 16` passes |

## Upgrade from 0.1.0-alpha.1

On the API 36 emulator the published alpha.1 APK was installed and used: setup, a first lesson, new words from
a second lesson left paused, dark theme, reminders on, automatic audio off, and the Gemma 4 E2B file added and
device-tested. The alpha.2 APK signed with the release key was then installed over it without uninstalling.
This was run twice, the second time with the final release candidate over a fresh alpha.1 install carrying the
same history.

| Check | Result |
|---|---|
| Identity | same package and signing certificate, version code 1 to 2 |
| History | the same 83 events, 56 answers, two sessions and plan; database version 1, integrity check passes |
| Settings | byte for byte identical |
| Sentence feedback | the added model is still installed and in use, with no new download or test; a sentence was checked |
| Paused lesson | resumed at item 54 of 80, and the next answer was recorded |

## Not run

Physical phones and tablets, graphics and neural processors, Bluetooth between two devices, TalkBack used by a
person, and Play review.
