# Hed Recorder (הד)

An Android voice recorder that never loses a recording, turns Hebrew speech into text on the phone itself, and leaves everything under your control.

[עברית](README.he.md) | [Español](README.es.md) | [العربية](README.ar.md) | [Русский](README.ru.md) | [Français](README.fr.md) | [Deutsch](README.de.md) | [Português](README.pt-BR.md)

**This is a public beta.** Keep another copy of recordings you cannot afford to lose. The app can make one by itself.

## What it does

- **Records safely.** Every second is written to the disk as it is spoken. If the phone turns off or the app is killed, the recording is there the next time you open it.
- **Transcribes on the phone.** No cloud service, no account. Tap a word to hear it. Transcription is built for Hebrew, including English terms inside it.
- **Finds things.** Search by title, tag, date, or anything that was said.
- **Edits without damage.** Cut, split, join and level the sound. The original never changes.
- **Exports** to M4A, MP3, Opus, FLAC and WAV, and text to TXT, Markdown, DOCX, PDF, SRT, VTT and JSON.
- **Backs up** to one or more places: a folder, your own computer, or a service you choose (Nextcloud, another WebDAV server or S3 storage, and Dropbox and Google Drive in versions that were built with them). Encryption on the phone is on by default: a service never gets your recordings or texts unencrypted, and for a folder or your own computer you can turn it off.
- **Locks recordings.** A locked recording is encrypted, and the app opens it only after your fingerprint or the phone's code. A recovery code opens it on another phone.
- **Works by rules**, for example: when a recording ends, transcribe it and put it in a folder.
- **Optional: your own computer at home** can transcribe faster, tell speakers apart, summarize and answer questions. This part is experimental. See [home/](home/README.md).

The screens are in Hebrew and English. There are no ads, no tracking and no account, and all of it is free.

## Install

You need Android 12 or newer and a 64 bit ARM phone, which is almost every phone from recent years.

1. Download `hed-<version>.apk` from [Releases](https://github.com/solvaris-studio/hed-recorder/releases).
2. Open the file. Android asks once to allow installing from your browser.
3. Open Hed and read the first screen.

For automatic updates, add `https://github.com/solvaris-studio/hed-recorder` to [Obtainium](https://github.com/ImranR98/Obtainium) and turn on "Include prereleases".

To make sure that the file is ours, compare its signing certificate (SHA-256):

```
7447d24575c5955cdd2bcb05d237737683f58b637514dcb3513fa4844d29cd00
```

It is the fingerprint of the certificate, not of the file. To see it: `apksigner verify --print-certs hed-<version>.apk`, with the program from the Android SDK build-tools.

## The speech model

Transcription needs a model of 874 MB, which is not part of the app. In Hed, open Settings, then Transcription and summary, and tap "Download from the project page". It downloads once, over Wi-Fi only. Two smaller models are optional: live text while recording (72 MB) and search by meaning (123 MB).

## Privacy

Recordings stay on your phone unless you send them somewhere. The full list of what can leave the phone, and when, is in the [privacy policy](PRIVACY.md).

## Recording and the law

Laws about recording conversations differ between countries, and some require the consent of everyone who takes part. Checking what applies to you is your responsibility. Hed shows a notification while it records, unless you turned off its notifications, and has no hidden mode.

## Build it yourself

JDK 21, Android SDK 37.1, NDK 30.0.16248370 and SDK CMake 4.1.2. Set `ANDROID_HOME` to the folder of your SDK, or write `sdk.dir=<folder>` in `local.properties`. The first build downloads whisper.cpp from GitHub.

```
git clone https://github.com/solvaris-studio/hed-recorder
cd hed-recorder
./gradlew :app:assembleDebug
```

The debug build is for testing only: it has test actions that other apps on the phone can use, so do not record anything real with it. For your own phone use `./gradlew :app:assemblePreview`. A build of your own cannot be installed over the official app, and removing an app deletes the recordings it keeps inside, so back up first.

Tests: `./gradlew testDebugUnitTest`. The recorder is also tested by killing it and by cutting the power of an emulator in the middle of a recording: see `scripts/`.

## Problems and ideas

Open an [issue](https://github.com/solvaris-studio/hed-recorder/issues). Issues are public, so do not attach recordings or transcripts. For a security problem, see [SECURITY.md](SECURITY.md).

## Support

Hed is free. If it helps you, you can support it on [Ko-fi](https://ko-fi.com/solvaris1), [Buy Me a Coffee](https://buymeacoffee.com/solvaris), [GitHub Sponsors](https://github.com/sponsors/DrummingBird1) or [Patreon](https://patreon.com/Solvaris).

## Licence

Apache License 2.0, see [LICENSE](LICENSE). The work of others that Hed uses is listed in [THIRD_PARTY.md](THIRD_PARTY.md).
