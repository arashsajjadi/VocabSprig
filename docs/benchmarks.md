# Benchmark protocols

Every result names the hardware it ran on. Desktop and emulator figures are not phone figures. Results are
in [performance.md](performance.md) and the tool READMEs.

| Question | Protocol |
|---|---|
| Are the offline voices intelligible, and how fast? | [speech-eval](../tools/speech-eval/README.md#voices) |
| How well do the recognisers transcribe? | [speech-eval](../tools/speech-eval/README.md) |
| Can pronunciation be scored? | [pron-eval](../tools/pron-eval/README.md) |
| Are the tutor's answers good enough? | [tutor-eval](../tools/tutor-eval/README.md) |
| Do speech packs install and run on this device? | `SpeechOnDeviceTest` |
| Does the phone's own offline voice produce audio? | `SystemVoiceOnDeviceTest` |
| Does the tutor model load, answer, cancel and release on this device? | `TutorOnDeviceTest` |
| Search, answer feedback and history replay time | `PerformanceOnDeviceTest` |
| Cold start and scrolling frames | `android/benchmark` |

## On a device

Build and install the debug app and its tests, run one class, then read its report:

```sh
cd android
./gradlew :app:installDebug :app:installDebugAndroidTest
adb shell am instrument -w -e class com.arashsajjadi.vocabsprig.performance.PerformanceOnDeviceTest \
  com.arashsajjadi.vocabsprig.debug.test/androidx.test.runner.AndroidJUnitRunner
adb shell run-as com.arashsajjadi.vocabsprig.debug cat files/performance-report.txt
```

`SpeechOnDeviceTest` and `TutorOnDeviceTest` skip unless their packs are on the device; their class
documentation says where to put them.

## Startup and frames

```sh
cd android
./gradlew :benchmark:connectedBenchmarkAndroidTest
```

The build measured is the release build (R8, baseline profile) signed with the debug key, installed beside
the app as `com.arashsajjadi.vocabsprig.benchmark`. On an emulator add
`-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR` and treat the
numbers as relative only.

The baseline profile in `app/src/main/baseline-prof.txt` comes from `BaselineProfileGenerator`. Record it
without R8, so it names classes as written (R8 then renames them in the release), and copy the output:

```sh
./gradlew :benchmark:connectedBenchmarkAndroidTest -PrecordProfile \
  -Pandroid.testInstrumentationRunnerArguments.class=com.arashsajjadi.vocabsprig.macrobenchmark.BaselineProfileGenerator
cp "benchmark/build/outputs/connected_android_test_additional_output/benchmark/connected/"*/*-baseline-prof.txt \
  app/src/main/baseline-prof.txt
```
