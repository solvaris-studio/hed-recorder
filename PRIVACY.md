# Privacy policy

Hed Recorder, by Solvaris. Last changed: 24 December 2026.

[עברית](docs/he/PRIVACY.md) | [Español](docs/es/PRIVACY.md) | [العربية](docs/ar/PRIVACY.md) | [Русский](docs/ru/PRIVACY.md) | [Français](docs/fr/PRIVACY.md) | [Deutsch](docs/de/PRIVACY.md) | [Português](docs/pt-BR/PRIVACY.md)

**In short:** we receive nothing from you. Hed has no account, no server of ours, no ads, no analytics and no automatic crash reports. Recordings stay on your phone unless you send them somewhere.

## What is kept on your phone

- Recordings, transcripts, summaries, titles, tags and settings, in the private storage of the app.
- A second copy of each recording in the `Recordings/Hed` folder, so that it survives removing the app. This copy also holds the title, tags, folder, markers and notes, the transcript, the summary and texts made from them. It is not encrypted, and other apps that may read audio files can read it. You can move it or turn it off in Settings.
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
| A recording or a text | An app you pick | When you tap Share or Export |
| Text about a recording, never sound | A web address you approved for a rule | When a rule that uses the address runs. You see an example of what will be sent before you approve |
| A request for a file | GitHub | When you tap to download a model |
| A request for the list of versions | GitHub | When you tap to check for an update |

In the last two, nothing about you or your recordings is sent. Like any website, GitHub sees your IP address. Its own policy applies: https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement

A service that keeps your backup gets your sign-in to it and encrypted files, which only your recovery key opens. It cannot see what is in them, but it can see how many there are, how large they are, when they arrive, and the IP address of your phone. When you add or test a place, Hed also sends it a tiny test file with nothing about you and deletes it. The service's own policy applies. Dropbox and Google Drive are only in versions of Hed that were built with them.

Settings has a list of what Hed sent over the network: to your computer, to the services that keep your backup, and to the addresses of rules. Sharing, exporting, test files, and files that a rule or a backup writes to a folder are not in it. Android itself may show or keep things according to its own settings, such as notifications.

## Permissions

- **Microphone:** to record, for a check of three seconds before a recording when you ask for it, and for look-back recording, only while you have it turned on. Look-back keeps the microphone open and holds up to the last five minutes in memory only. They become part of the next recording, whether you start it or one of your rules does, and otherwise they are discarded. Hed shows a notification for as long as it records or look-back is on, unless you turned off its notifications.
- **Notifications:** to show that recording is on and to stop it.
- **Fingerprint or phone code:** to open what you locked. Hed never sees them, only Android's yes or no.
- **Internet and local network:** only for the table above.
- **Audio files:** only if you ask to bring back recordings from an earlier installation.
- **Calendar, Bluetooth, exact alarms:** only if you make a rule that needs them.

## Other people in your recordings

You decide what to record and what to do with it, and you are responsible for the law where you are. We have no access to your recordings, so we cannot open, change or delete them for anyone.

## Deleting

Deleting a recording moves it to the trash for 30 days, or you can erase it at once. When it is erased, its copy in `Recordings/Hed` is deleted too. The next backup deletes it from every place where backup is turned on. A place that you turned off or replaced keeps what it has until you delete it there. On your own computer, a deleted backup file waits another 30 days in a folder named `removed`. A service may also keep deleted files for a while, by its own settings. Files that you shared or exported stay where they are.

Removing the app deletes everything in it. The copies in `Recordings/Hed` and your backups stay until you delete them.

## Changes and contact

Changes to this policy appear in the history of this file. Questions: https://github.com/solvaris-studio/hed-recorder/issues. Issues are public, so do not include private information.
