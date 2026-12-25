<p align="center">
  <img src="docs/images/banner-en.png" alt="Hed Recorder (הד)" width="100%">
</p>

<p align="center">An Android voice recorder that never loses a recording, turns Hebrew speech into text on the phone itself, and leaves everything under your control.</p>

<p align="center">
  <a href="https://github.com/solvaris-studio/hed-recorder/releases/latest"><img src="https://img.shields.io/badge/Download%20APK-0D5868?style=for-the-badge&logo=android&logoColor=white" alt="Download APK"></a>
</p>

<p align="center">
  <a href="https://github.com/solvaris-studio/hed-recorder/releases"><img src="https://img.shields.io/github/v/release/solvaris-studio/hed-recorder?color=0D5868&label=version" alt="version"></a>
  <img src="https://img.shields.io/badge/Android-12%2B-0D5868" alt="Android 12+">
  <a href="LICENSE"><img src="https://img.shields.io/github/license/solvaris-studio/hed-recorder?color=0D5868" alt="Apache 2.0"></a>
</p>

<p align="center" dir="ltr"><a href="docs/he/README.md">עברית</a> | <a href="docs/es/README.md">Español</a> | <a href="docs/ar/README.md">العربية</a> | <a href="docs/ru/README.md">Русский</a> | <a href="docs/fr/README.md">Français</a> | <a href="docs/de/README.md">Deutsch</a> | <a href="docs/pt-BR/README.md">Português</a></p>

> **This is a public beta.** Keep another copy of recordings you cannot afford to lose. The app can make one by itself.

<table align="center">
  <tr>
    <td align="center" width="25%"><img src="docs/images/en/record.gif" width="176" alt="Record"><br>Record</td>
    <td align="center" width="25%"><img src="docs/images/en/list.png" width="176" alt="Your recordings"><br>Your recordings</td>
    <td align="center" width="25%"><img src="docs/images/en/transcript.png" width="176" alt="Transcript"><br>Transcript</td>
    <td align="center" width="25%"><img src="docs/images/en/search.png" width="176" alt="Search what was said"><br>Search what was said</td>
  </tr>
</table>

## What it does

<table>
  <tr>
    <td width="64" align="center"><img src="docs/images/icons/mic.svg" width="40" alt=""></td>
    <td><b>Records safely.</b> Every second is written to the disk as it is spoken. If the phone turns off or the app is killed, the recording is there the next time you open it.</td>
  </tr>
  <tr>
    <td width="64" align="center"><img src="docs/images/icons/text.svg" width="40" alt=""></td>
    <td><b>Transcribes on the phone.</b> No cloud service, no account. Tap a word to hear it. Transcription is built for Hebrew, including English terms inside it.</td>
  </tr>
  <tr>
    <td width="64" align="center"><img src="docs/images/icons/search.svg" width="40" alt=""></td>
    <td><b>Finds things.</b> Search by title, tag, date, or anything that was said. A smart folder keeps a search and updates by itself.</td>
  </tr>
  <tr>
    <td width="64" align="center"><img src="docs/images/icons/cut.svg" width="40" alt=""></td>
    <td><b>Edits without damage.</b> Cut, split, join and level the sound. The original never changes.</td>
  </tr>
  <tr>
    <td width="64" align="center"><img src="docs/images/icons/share.svg" width="40" alt=""></td>
    <td><b>Exports</b> to M4A, MP3, Opus, FLAC and WAV, and text to TXT, Markdown, DOCX, PDF, SRT, VTT and JSON. A recording can also be shared with everything inside (name, folder, tags, markers, text and summary, in a file that is not encrypted), for example over Bluetooth.</td>
  </tr>
  <tr>
    <td width="64" align="center"><img src="docs/images/icons/computer.svg" width="40" alt=""></td>
    <td><b>Moves recordings to and from a computer</b> on your home network, in the computer's browser, with nothing to install on it. It works only while its screen is open, after you type the code shown on the phone.</td>
  </tr>
  <tr>
    <td width="64" align="center"><img src="docs/images/icons/backup.svg" width="40" alt=""></td>
    <td><b>Backs up</b> to one or more places: a folder, your own computer, or a service you choose (Nextcloud, another WebDAV server or S3 storage, and Dropbox and Google Drive in versions that were built with them). Encryption on the phone is on by default: a service never gets your recordings or texts unencrypted, and for a folder or your own computer you can turn it off. Once a computer or a service has a backup of a recording, you can remove its audio from the phone to make room, and bring it back later.</td>
  </tr>
  <tr>
    <td width="64" align="center"><img src="docs/images/icons/lock.svg" width="40" alt=""></td>
    <td><b>Locks recordings.</b> A locked recording is encrypted, and the app opens it only after your fingerprint or the phone's code. A recovery code opens it on another phone.</td>
  </tr>
  <tr>
    <td width="64" align="center"><img src="docs/images/icons/rules.svg" width="40" alt=""></td>
    <td><b>Works by rules</b>, for example: when a recording ends, transcribe it and put it in a folder.</td>
  </tr>
  <tr>
    <td width="64" align="center"><img src="docs/images/icons/computer.svg" width="40" alt=""></td>
    <td><b>Optional: your own computer at home</b> can transcribe faster, tell speakers apart, summarize and answer questions. This part is experimental. See <a href="home/README.md">home/</a>.</td>
  </tr>
</table>

The screens are in eight languages: Hebrew, English, Spanish, Arabic, Russian, French, German and Brazilian Portuguese. Transcription is for Hebrew. There are no ads, no tracking and no account, and all of it is free.

## Install

You need Android 12 or newer and a 64 bit ARM phone, which is almost every phone from recent years.

1. Download `hed-<version>.apk` from [Releases](https://github.com/solvaris-studio/hed-recorder/releases).
2. Open the file. Android asks once to allow installing from your browser.
3. Open Hed and read the first screen.

For automatic updates, add `https://github.com/solvaris-studio/hed-recorder` to [Obtainium](https://github.com/ImranR98/Obtainium) and turn on "Include prereleases".

<details>
<summary>To make sure that the file is ours, compare its signing certificate (SHA-256)</summary>

```
7447d24575c5955cdd2bcb05d237737683f58b637514dcb3513fa4844d29cd00
```

It is the fingerprint of the certificate, not of the file. To see it: `apksigner verify --print-certs hed-<version>.apk`, with the program from the Android SDK build-tools.

</details>

## The speech model

Transcription needs a model of 874 MB, which is not part of the app. In Hed, open Settings, then Transcription and summary, and tap "Download from the project page". It downloads once, over Wi-Fi only. Two smaller models are optional: live text while recording (72 MB) and search by meaning (123 MB).

## Privacy

Recordings stay on your phone unless you send them somewhere. The full list of what can leave the phone, and when, is in the [privacy policy](PRIVACY.md).

## Recording and the law

Laws about recording conversations differ between countries, and some require the consent of everyone who takes part. Checking what applies to you is your responsibility. Hed shows a notification while it records, unless you turned off its notifications, and has no hidden mode.

## Build it yourself

<details>
<summary>Show the steps</summary>

JDK 21, Android SDK 37.1, NDK 30.0.16248370 and SDK CMake 4.1.2. Set `ANDROID_HOME` to the folder of your SDK, or write `sdk.dir=<folder>` in `local.properties`. The first build downloads whisper.cpp from GitHub.

```
git clone https://github.com/solvaris-studio/hed-recorder
cd hed-recorder
./gradlew :app:assembleDebug
```

The debug build is for testing only: it has test actions that other apps on the phone can use, so do not record anything real with it. For your own phone use `./gradlew :app:assemblePreview`. A build of your own cannot be installed over the official app, and removing an app deletes the recordings it keeps inside, so back up first.

Tests: `./gradlew testDebugUnitTest`. The recorder is also tested by killing it and by cutting the power of an emulator in the middle of a recording: see `scripts/`.

</details>

## Problems and ideas

Open an [issue](https://github.com/solvaris-studio/hed-recorder/issues). Issues are public, so do not attach recordings or transcripts. For a security problem, see [SECURITY.md](.github/SECURITY.md).

## Support

Hed is free. If it helps you, you can support it on [Ko-fi](https://ko-fi.com/solvaris1), [Buy Me a Coffee](https://buymeacoffee.com/solvaris), [GitHub Sponsors](https://github.com/sponsors/DrummingBird1) or [Patreon](https://patreon.com/Solvaris).

## Licence

Apache License 2.0, see [LICENSE](LICENSE). The work of others that Hed uses is listed in [THIRD_PARTY.md](docs/THIRD_PARTY.md).
