# The work of others

Inside the app:

| What | Licence |
|---|---|
| [whisper.cpp and ggml](https://github.com/ggml-org/whisper.cpp) | MIT |
| [Silero VAD](https://github.com/snakers4/silero-vad) | MIT |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime) | MIT, with parts by others under their own licences: `onnxruntime-ThirdPartyNotices.txt` |
| [jump3r](https://codeberg.org/sciss/jump3r) 1.0.5, a Java version of [LAME](https://lame.sourceforge.io) 3.98.4, by Ken Händel and Hanns Holger Rutz from the work of the LAME authors | LGPL 2.1 or later |
| AndroidX, Jetpack Compose, Media3, Room, Kotlin, kotlinx.coroutines, Guava, [OkHttp](https://github.com/square/okhttp), [Okio](https://github.com/square/okio) | Apache 2.0 |
| [Public Suffix List](https://publicsuffix.org), unchanged, a file that comes with OkHttp | [MPL 2.0](https://mozilla.org/MPL/2.0/) |
| [libc++](https://libcxx.llvm.org), as the Android NDK ships it | Apache 2.0 with LLVM exceptions |
| [SQLite](https://sqlite.org), through androidx.sqlite | Public domain |
| [Rubik](https://github.com/googlefonts/rubik) | SIL Open Font License 1.1 |

jump3r is used unchanged, and it is built into the app like the rest of the code. Its source, which is also attached to every release: [jump3r-1.0.5-sources.jar](https://repo1.maven.org/maven2/de/sciss/jump3r/1.0.5/jump3r-1.0.5-sources.jar). You can replace it: change its version or its file in `core-audio/build.gradle.kts` and build the app again.

Models, which the owner of the phone downloads apart:

| File | What | Licence and changes |
|---|---|---|
| `ivrit-ai-whisper-turbo-q8.bin` | [whisper-large-v3-turbo-ggml](https://huggingface.co/ivrit-ai/whisper-large-v3-turbo-ggml) by ivrit.ai, trained from Whisper by OpenAI | Apache 2.0, and MIT for Whisper (Copyright (c) 2022 OpenAI). Converted here to the 8 bit form (q8_0) with whisper.cpp |
| `live.zip` | [zipformer2-66m-streaming-he](https://huggingface.co/ivrit-ai/zipformer2-66m-streaming-he) by Yakov Kolani, published by ivrit.ai | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). The int8 files as published, put together in one zip |
| `meaning.zip` | [multilingual-e5-small](https://huggingface.co/intfloat/multilingual-e5-small) by Liang Wang and others | MIT. The int8 file made by [Xenova](https://huggingface.co/Xenova/multilingual-e5-small), put together in one zip with the tokenizer |

The texts are in `app/src/main/assets/licenses`, and inside the app under Settings, About, Licences. For CC BY 4.0 there is a link to the text.
