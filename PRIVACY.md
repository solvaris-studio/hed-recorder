# Privacy policy

Hed Recorder, by Solvaris. Last changed: 25 December 2026.

[עברית](docs/he/PRIVACY.md) | [Español](docs/es/PRIVACY.md) | [العربية](docs/ar/PRIVACY.md) | [Русский](docs/ru/PRIVACY.md) | [Français](docs/fr/PRIVACY.md) | [Deutsch](docs/de/PRIVACY.md) | [Português](docs/pt-BR/PRIVACY.md)

**In short:** we receive nothing from you. Hed has no account, no server of ours, no ads, no analytics and no automatic crash reports. Recordings stay on your phone unless you send them somewhere.

## What is kept on your phone

- Recordings, transcripts, summaries, titles, tags and settings, in the private storage of the app.
- A second copy of each recording in the `Recordings/Hed` folder, so that it survives removing the app. This copy also holds the title, tags, folder, markers and notes, the transcript, the summary and texts made from them. Its sound is the original and its text is whole, so parts that you cut or hid can still be heard and read there. It is not encrypted, and other apps that may read audio files can read it. You can move it or turn it off in Settings.
- Recordings that you lock are encrypted on the phone and have no such copy.
- What people sound like, only if you turn on recognizing speakers. This is biometric information. Deleting a recording also deletes what was learned from it, and turning this off deletes all of it from the phone.

## What can leave the phone, and only when you choose it

| What | Where to | When |
|---|---|---|
| Sound and text | Your own computer at home | After you pair it by scanning a code. The connection is encrypted |
| A backup | Your computer or a folder you choose | After you turn it on. Encrypted by default. What people sound like is included only if you ask for that separately |
| An encrypted backup | A service you choose: Dropbox, Google Drive, Nextcloud or another WebDAV server, or S3 storage such as Backblaze B2, Cloudflare R2, Wasabi, Amazon S3 or your own server | After you add it in Settings. Nothing goes there without encryption. What people sound like is included only if you ask for that separately |
| Everything Hed keeps | Your new phone | When you use Android's own transfer to a new phone, if it takes Hed along. Hed does not encrypt this transfer, but locked recordings stay encrypted |
| Sound or text, not encrypted | A folder you choose for a rule | Each time that rule runs, without a tap |
| A recording or a text. With everything inside, a recording also carries its name, folder, tags, markers, text and summary, not encrypted | An app you pick | When you tap Share or Export |
| The list of your recordings, and the ones you download, with everything inside. No locked recordings and no hidden parts; parts you cut are inside | A computer on your network, in its browser | Only while the "Transfer with a computer" screen is open, after you type the code from the phone. The connection is encrypted |
| Text about a recording, never sound | A web address you approved for a rule | When a rule that uses the address runs. You see an example of what will be sent before you approve |
| A request for a file | GitHub | When you tap to download a model |
| A request for the list of versions | GitHub | When you tap to check for an update |

In the last two, nothing about you or your recordings is sent. Like any website, GitHub sees your IP address. Its own policy applies: https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement

A recording with everything inside, downloaded in the browser or sent with Share, is one file: the sound with its name, folder, tags, markers and notes, the transcript, the summary and texts made from them. The file is not encrypted. It also says when the recording was made (date, time and time zone) and when it was paused or interrupted. Parts that you cut are inside it too, sound and words, and an ordinary player plays them. Hidden parts are never in it: a tone takes their place, their words are replaced in the text and their markers are left out, and a recording with hidden parts travels without its summary and the texts made from it. What people sound like is not in it. Locked recordings are not sent this way.

A service that keeps your backup gets your sign-in to it and encrypted files, which only your recovery key opens. It cannot see what is in them, but it can see how many there are, how large they are, when they arrive, and the IP address of your phone. When you add or test a place, Hed also sends it a tiny test file with nothing about you and deletes it. The service's own policy applies. Dropbox and Google Drive are only in versions of Hed that were built with them.

Settings has a list of what Hed sent over the network: to your computer (also each recording that a computer downloads in its browser), to the services that keep your backup, and to the addresses of rules. Sharing, exporting, test files, files that a rule or a backup writes to a folder, and the list of recordings that the browser shows are not in it. Android itself may show or keep things according to its own settings, such as notifications.

## Permissions

- **Microphone:** to record, for a check of three seconds before a recording when you ask for it, and for look-back recording, only while you have it turned on. Look-back keeps the microphone open and holds up to the last five minutes in memory only. They become part of the next recording, whether you start it or one of your rules does, and otherwise they are discarded. Hed shows a notification for as long as it records or look-back is on, unless you turned off its notifications.
- **Notifications:** to show that recording is on and to stop it.
- **Fingerprint or phone code:** to open what you locked. Hed never sees them, only Android's yes or no.
- **Internet and local network:** only for the table above, and to receive the files that you send from a computer while the "Transfer with a computer" screen is open.
- **Audio files:** only if you ask to bring back recordings from an earlier installation.
- **Calendar, Bluetooth, exact alarms:** only if you make a rule that needs them.
- **State of the network:** to know whether you are on Wi-Fi and whether a connection is metered. A backup to a service waits for a connection that is not metered (usually Wi-Fi) unless you allow mobile data, a model is downloaded from the project page only over a Wi-Fi or cable connection that is not metered, and a rule can depend on Wi-Fi. For the transfer with a computer, also to find the phone's address on your network, and to stop when that network is lost or changes.
- **Starting after a restart or an update:** to save a recording that was cut off, and to set the scheduled jobs and your rules again.
- **Working in the background:** to go on recording, playing or finishing long work while the screen is off, with a notification.
- **Vibration:** to let you feel that a recording started or stopped.

## Other people in your recordings

You decide what to record and what to do with it, and you are responsible for the law where you are. We have no access to your recordings, so we cannot open, change or delete them for anyone.

## Deleting

Deleting a recording moves it to the trash for at least 30 days, or you can erase it at once. When it is erased, its copy in `Recordings/Hed` is deleted too. The next backup deletes it from every place where backup is turned on. There are two exceptions. While another phone manages a backup (or it was this phone before the app was installed again), this phone removes nothing there until you choose to go on with that backup from here. And audio that another phone sharing the backup removed from itself is not deleted there until you choose to. A place that you turned off or replaced keeps what it has until you delete it there. On your own computer, a deleted backup file waits another 30 days in a folder named `removed`. A service may also keep deleted files for a while, by its own settings. Files that you shared or exported, or that a computer downloaded, stay where they are.

You can remove the audio of a recording from the phone to make room, after a backup outside the phone has been read back and found the same. The second copy that Hed currently keeps track of in the phone's own storage, such as the one in `Recordings/Hed`, goes with it, and then the audio is where you chose to back up. A copy on a memory card, with another app, or one that Hed no longer keeps track of (for example from before the app was installed again) stays there. Before the audio is removed, a small file is added to that backup, so that another phone that goes on with the same backup does not erase the audio. Such a recording stays in the trash until you delete it yourself.

Removing the app deletes everything in it. The copies in `Recordings/Hed` and your backups stay until you delete them.

## Changes and contact

Changes to this policy appear in the history of this file. Questions: https://github.com/solvaris-studio/hed-recorder/issues. Issues are public, so do not include private information.
