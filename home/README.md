# The home computer (experimental)

A small server for your own computer. It transcribes recordings for the phone, tells speakers apart, writes summaries and answers questions. It does not connect to the internet by itself, and it keeps no sound or text, unless you give it a folder for backups.

It was tried on one computer only: Windows 11 with an NVIDIA graphics card of 12 GB. Expect to solve things by yourself.

[עברית, עם כל הפרטים](README.he.md)

## What you need

- [uv](https://docs.astral.sh/uv/). The first run downloads the libraries, about 1.4 GB, most of them from NVIDIA.
- OpenSSL. On Windows it comes with [Git for Windows](https://git-scm.com).
- A transcription model in the faster-whisper form, such as [ivrit-ai/whisper-large-v3-ct2](https://huggingface.co/ivrit-ai/whisper-large-v3-ct2).
- Optional: two speaker models, a language model, and models for the phone. See below.

## Run

```
uv run hed_home.py --model <faster-whisper folder> --lan --pair
```

`--pair` shows a code. Scan it with the phone's camera, and approve the connection in Hed. A code works once, for 10 minutes.

| Option | What it does |
|---|---|
| `--lan` | Answers phones on your home network. Without it, only this computer |
| `--forget` | Disconnects every phone |
| `--speakers <folder>` | Tells speakers apart. See the files below |
| `--think <file.gguf>` | Summaries and answers, with a language model. Tried with Qwen3.5-9B Q6_K, which needs about 8 GB on the graphics card |
| `--engine <file>` | The `llama-server` program of llama.cpp. Without this option, the one inside LM Studio is looked for |
| `--backup <folder>` | Keeps backups of the phone. The folder has to be on another drive than Windows. The phone encrypts them, unless you chose there a backup without encryption. What the phone deletes waits 30 more days in `removed` inside it |
| `--phone-model <file>`, `--packs <folder>` | Models that the phone can take from this computer, without the internet |
| `--cpu` | Works without a graphics card, much slower |

The folder for `--speakers` holds two models, from the sherpa-onnx project:

```
<folder>/wespeaker_en_voxceleb_resnet34_LM.onnx
<folder>/sherpa-onnx-pyannote-segmentation-3-0/model.onnx
```

The [first](https://github.com/k2-fsa/sherpa-onnx/releases/tag/speaker-recongition-models) is one file. The [second](https://github.com/k2-fsa/sherpa-onnx/releases/tag/speaker-segmentation-models) is inside `sherpa-onnx-pyannote-segmentation-3-0.tar.bz2`.

## Security

TLS 1.3 with a certificate that is made on your computer. The phone remembers it when you pair and accepts no other. Every phone has its own secret. The phone connects only to addresses of a private network.

## Tests

```
uv run python -m unittest
```

They need no model.

## Credits

[faster-whisper](https://github.com/SYSTRAN/faster-whisper) and CTranslate2 (MIT), ONNX Runtime (MIT), [llama.cpp](https://github.com/ggml-org/llama.cpp) (MIT), [segno](https://github.com/heuer/segno) (BSD), [PyAV](https://github.com/PyAV-Org/PyAV) (BSD), which brings FFmpeg. The cuBLAS and cuDNN libraries are NVIDIA's, under its own terms and not open source. uv downloads all of them from their publishers. Models, which you download apart: ivrit.ai (Apache 2.0), pyannote segmentation 3.0 (MIT), Qwen3.5 (Apache 2.0), and [WeSpeaker](https://github.com/wenet-e2e/wespeaker) ResNet34-LM trained on VoxCeleb (CC BY 4.0).
