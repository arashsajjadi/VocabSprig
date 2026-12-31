# Contributing

VocabSprig is in alpha and changes quickly. Please open an issue before a large change.

## Build and test

```bash
export JAVA_HOME=/path/to/jdk17 ANDROID_HOME=/path/to/android/sdk
cd android
./gradlew :app:testDebugUnitTest :app:assembleDebug
cd .. && python3 -m unittest discover -s dataset-builder/tests
```

## Rules

- No `INTERNET` permission, analytics, ads, accounts or remote services.
- Content must be your own work or clearly licensed, with the source recorded in
  `dataset-builder/sources/registry.json` and `THIRD_PARTY_NOTICES.md`. Never copy from dictionaries,
  coursebooks or exam papers.
- Run `python3 dataset-builder/check_content.py` after editing content.
- Keep commits small and tested, with subjects like `fix(learn): ...` or `test(sync): ...`.
- Do not commit keys, model files, recordings, real learner data or local paths.

By contributing you agree that your contribution is licensed under Apache-2.0.
