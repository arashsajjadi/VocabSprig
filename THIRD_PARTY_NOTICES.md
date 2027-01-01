# Third-party notices

VocabSprig's own source code and lesson content are © 2026 Arash Sajjadi, licensed under Apache-2.0
(see [LICENSE](LICENSE)). The components below keep their own licences. Their licence texts and the notice
files that libraries carry are included in the app under About → Third-party notices, and the ones that do not
come inside a library are in [third_party/notices](third_party/notices).

## Code

### FSRS-6 scheduler (ported)

`android/app/src/main/java/com/arashsajjadi/vocabsprig/learning/Fsrs6.kt` is a Kotlin port of the FSRS-6
scheduler in [py-fsrs](https://github.com/open-spaced-repetition/py-fsrs) 6.3.5.

> MIT License
>
> Copyright (c) 2022 Open Spaced Repetition
>
> Permission is hereby granted, free of charge, to any person obtaining a copy of this software and
> associated documentation files (the "Software"), to deal in the Software without restriction, including
> without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
> copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the
> following conditions:
>
> The above copyright notice and this permission notice shall be included in all copies or substantial
> portions of the Software.
>
> THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT
> LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN
> NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
> WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE
> SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.

### Android and Kotlin libraries

AndroidX libraries, including Jetpack Compose, Material 3 and its adaptive library, Material icons, Room,
DataStore, Navigation, Lifecycle, Activity, WindowManager and Core (© The Android Open Source Project), and the Kotlin standard library,
kotlinx.coroutines and kotlinx.serialization (© JetBrains s.r.o. and contributors), are used under the
[Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).

### Tink

[Tink](https://github.com/tink-crypto/tink-java) (`tink-android`, © Google LLC) encrypts progress and backup
files. It is used under the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0), as are the
libraries it brings with it: Gson and Error Prone annotations (© Google LLC) and the FindBugs JSR-305
annotations. Android's DataStore and Tink include parts of Protocol Buffers (© Google Inc., BSD-3-Clause).
Guava, failureaccess and listenablefuture, J2ObjC annotations (© Google LLC), Okio (© Square, Inc.), JSpecify,
and the JetBrains annotations are used under the Apache License 2.0.

### Tutor runtime

[LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) 0.21.0 and
[LiteRT](https://github.com/google-ai-edge/LiteRT) 2.5.0 (© Google LLC), Apache License 2.0. Their native
libraries include further components, listed in the notice files they ship, which the app shows.

### Speech runtime

[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 2.0.4 (© Xiaomi Corporation and the sherpa-onnx
authors), Apache License 2.0, in its build that links these statically:

| Component | Licence |
|---|---|
| [ONNX Runtime](https://github.com/microsoft/onnxruntime) 1.28.2, © Microsoft Corporation | MIT; its third-party notices are included |
| kaldi-native-fbank, kaldi-native-io, kaldifst, kaldi-decoder, kaldi-hmm-gmm (© their authors) | Apache-2.0 |
| [OpenFst](https://www.openfst.org/) (© Google and contributors) | Apache-2.0 |
| [simple-sentencepiece](https://github.com/pkufool/simple-sentencepiece) | Apache-2.0 |
| [KISS FFT](https://github.com/mborgerding/kissfft), © 2003–2010 Mark Borgerding | BSD-3-Clause |
| [hclust-cpp](https://github.com/csukuangfj/hclust-cpp), © 2011 Daniel Müllner, © 2018 Christoph Dalitz | BSD-2-Clause |
| [utf8proc](https://github.com/JuliaStrings/utf8proc), with Unicode data © Unicode, Inc. | MIT and Unicode licence |
| [nlohmann/json](https://github.com/nlohmann/json) 3.12.0, © Niels Lohmann | MIT |
| [Eigen](https://gitlab.com/libeigen/eigen/-/tree/5.0.1) 5.0.1 | MPL-2.0; source at the link |

The 2.x releases of sherpa-onnx do not include eSpeak NG or any other GPL text-to-phoneme code.

### Apache Commons

Apache Commons Compress, IO, Codec and Lang (© The Apache Software Foundation), Apache License 2.0, unpack
downloaded speech files. Their NOTICE files are included in the app.

## Models and voices the app can download

None of these are part of the app or of its APK. When the learner asks for one, the app downloads it straight
from its publisher (or takes a file the learner chose) and checks its exact size and SHA-256 before using it.
Each stays under its publisher's licence; the pinned versions are in
[`tutor/models.json`](android/app/src/main/assets/tutor/models.json) and
[`speech/packs.json`](android/app/src/main/assets/speech/packs.json).

Sentence feedback, Gemma 4 by Google, converted to LiteRT-LM by the LiteRT community on Hugging Face,
[Apache-2.0](https://ai.google.dev/gemma/docs/gemma_4_license) (checked against each repository on
1 January 2027):

| Model in the app | File and revision | Source |
|---|---|---|
| Light: Gemma 4 E2B | `gemma-4-E2B-it.litertlm`, `c6a1202` | [litert-community/gemma-4-E2B-it-litert-lm](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm) |
| Balanced: Gemma 4 E4B | `gemma-4-E4B-it.litertlm`, `b36a480` | [litert-community/gemma-4-E4B-it-litert-lm](https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm) |
| High accuracy (not offered yet): Gemma 4 12B | `gemma-4-12B-it.litertlm`, `df3ff55` | [litert-community/gemma-4-12B-it-litert-lm](https://huggingface.co/litert-community/gemma-4-12B-it-litert-lm) |

Voices and recognisers, from the [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) model releases:

| Pack | Publisher | Licence |
|---|---|---|
| Light voice: Piper `en_US-kristin-medium` (int8) | [Piper](https://github.com/rhasspy/piper); recordings from LibriVox volunteers | Public domain ([brycebeattie.com/files/tts](https://brycebeattie.com/files/tts/)) |
| Natural voices: Kokoro int8 English 0.19 | [hexgrad Kokoro](https://huggingface.co/hexgrad/Kokoro-82M) | Apache-2.0 |
| Recognisers: Moonshine tiny and base English, quantised, 27 February 2026 | [Moonshine AI](https://github.com/moonshine-ai/moonshine) | MIT |
| Recogniser: Whisper `base.en` | [OpenAI](https://github.com/openai/whisper) | MIT |

With thanks to Google, the LiteRT community, the sherpa-onnx, Piper, Kokoro, Moonshine and Whisper authors,
and the LibriVox readers.

## Data

### CMU Pronouncing Dictionary

Pronunciations in `dataset-builder/evidence/pronunciations.tsv`, `cmudict-voice.tsv` and `speech.tsv` there,
the packaged database and the voices' pronunciation list in the app come from the
[CMU Pronouncing Dictionary](https://github.com/cmusphinx/cmudict), including forms derived from its entries.

> Copyright (C) 1993-2015 Carnegie Mellon University. All rights reserved.
>
> Redistribution and use in source and binary forms, with or without modification, are permitted provided
> that the following conditions are met:
>
> 1. Redistributions of source code must retain the above copyright notice, this list of conditions and the
>    following disclaimer. The contents of this file are deemed to be source code.
>
> 2. Redistributions in binary form must reproduce the above copyright notice, this list of conditions and
>    the following disclaimer in the documentation and/or other materials provided with the distribution.
>
> This work was supported in part by funding from the Defense Advanced Research Projects Agency, the Office
> of Naval Research and the National Science Foundation of the United States of America, and by member
> companies of the Carnegie Mellon Sphinx Speech Consortium. We acknowledge the contributions of many
> volunteers to the expansion and improvement of this dictionary.
>
> THIS SOFTWARE IS PROVIDED BY CARNEGIE MELLON UNIVERSITY ``AS IS'' AND ANY EXPRESSED OR IMPLIED
> WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A
> PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL CARNEGIE MELLON UNIVERSITY NOR ITS EMPLOYEES BE
> LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING,
> BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR
> BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT
> LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
> SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.

### Word frequency evidence

`dataset-builder/evidence/frequency.tsv` holds two counts of each word and its forms and their mean. The
difficulty bands derived from it use the subtitle count, or the book count where there is none
([docs/difficulty.md](docs/difficulty.md)):

- **Google Books Ngram data**, English 1-grams, version 20200217, years 2000 to 2019, under the
  [Creative Commons Attribution 3.0 licence](https://creativecommons.org/licenses/by/3.0/)
  (<https://storage.googleapis.com/books/ngrams/books/datasetsv3.html>).
- **FrequencyWords** by Hermit Dave, OpenSubtitles 2018 English counts, content under the
  [Creative Commons Attribution-ShareAlike 4.0 licence](https://creativecommons.org/licenses/by-sa/4.0/)
  (<https://github.com/hermitdave/FrequencyWords>), from the OpenSubtitles corpus
  (<http://www.opensubtitles.org/>).

`frequency.tsv` is distributed under CC BY-SA 4.0.

The bands were checked against word levels from two profiles, which are not distributed with the app:

- The CEFR-J Wordlist Version 1.5. Compiled by Yukio Tono, Tokyo University of Foreign Studies. Retrieved
  from <https://github.com/openlanguageprofiles/olp-en-cefrj> on 2026-12-31.
- Octanove Vocabulary Profile C1/C2 1.0, Octanove Labs, CC BY-SA 4.0
  (<https://github.com/openlanguageprofiles/olp-en-cefrj>).

### SCOWL word lists

The American and British spelling pairs in `dataset-builder/evidence/spelling.tsv`, and the alternative
spellings accepted by typed exercises, are derived from the [SCOWL](http://wordlist.aspell.net/) lists in the
Debian packages `wamerican` and `wbritish` 2020.12.07.

> Copyright 2000-2011 by Kevin Atkinson
>
> Permission to use, copy, modify, distribute and sell these word lists, the associated scripts, the output
> created from the scripts, and its documentation for any purpose is hereby granted without fee, provided
> that the above copyright notice appears in all copies and that both that copyright notice and this
> permission notice appear in supporting documentation. Kevin Atkinson makes no representations about the
> suitability of this array for any purpose. It is provided "as is" without express or implied warranty.

### Speech check sentence

`android/app/src/main/assets/speech/check.wav` is one sentence synthesised for this project with the Kokoro
voice (Apache-2.0) by `tools/speech-eval/make_check_clip.py`. The app plays it to no one; it only checks that
an installed recogniser hears it.

## Build tools

Gradle and the Gradle wrapper (Apache-2.0) and the Android Gradle Plugin (Apache-2.0) build the app. They
are not part of the installed app apart from the wrapper files in this repository.
