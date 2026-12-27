**English** · [עברית](docs/he/CHANGELOG.md) · [العربية](docs/ar/CHANGELOG.md) · [Deutsch](docs/de/CHANGELOG.md) · [Español](docs/es/CHANGELOG.md) · [Français](docs/fr/CHANGELOG.md) · [Português](docs/pt-BR/CHANGELOG.md) · [Русский](docs/ru/CHANGELOG.md)

# Changelog

## 0.21.0

The third public beta.

**Keep another copy of recordings you cannot afford to lose.** Hed makes one by itself in `Recordings/Hed`, and can keep an encrypted backup.

All the changes since 0.20.0 are below.

### New

- **Your own kinds of recording.** Make them in Settings, under kinds of recording, and set the quality and the microphone of each. Rules and smart folders can use them. They are kept in the settings file and in the backup.
- A kind of your own can be renamed. Rules and smart folders that use it follow the new name; recordings made before keep the old one. A kind can also be deleted, and its recordings keep its name.
- **Choose which kinds the recording screen shows.** Each kind has a switch, and at least one always stays.
- **Cancel a recording that was started by mistake:** a bin button on the recording screen, which asks first, and a "Cancel" button in the notification during the first 30 seconds (after that the same place is "Mark"). The "Cancel" in the notification does not ask.
- A cancelled recording goes to the recycle bin for 30 days. No copy of it is made outside the app, and rules do not act on it.
- When you come back to the app after cancelling, a bar says so and offers to restore.

### Changed

- **Transfer with a computer** moved from the menu of the recordings list to Settings, under Backup and restore. "Back" returns there.
- Shorter names in Settings, such as "Transcription" instead of "Transcription and summary", and "Computer transfer" instead of "Transfer with a computer".
- Most explanation lines were removed from the rows in Settings, and from the restore row of the backup page.
- The warning about a lost key for locked recordings is now a line of its own on the privacy page.

### Fixed

#### Recording and saving

- Saving a recording no longer waits for the whole library to be copied.
- Pressing Record right after Stop is no longer ignored: the recording starts when the last one is closed.
- An encoding that fails no longer leaves half a file behind.

#### Rules, backup and transcription

- Opening the app no longer stops and restarts a rule or a backup that is running.
- A rule that asked to record while something else was recording is written in the journal as busy.
- A rule that is being edited is not lost after a lock or a recording.
- A change made to a recording while a rule reads it is not missed.
- The list of texts waiting to be transcribed no longer loses one when two actions update it together.

#### Sharing, restore and transfer

- A file shared to the app is not imported again when the app is opened from the recent apps.
- A restore takes the newest settings file.
- An upload from the browser waits for its turn and does not fail.
- An upload to the home computer that is stuck for 60 seconds is stopped.
- The home computer server says why when it refuses a file.

#### Speed and reports

- Saving the playing position no longer reads the whole recording again.
- A crash report now says the exact place in the code.


Android 12 or newer, 64 bit ARM. It installs over 0.20.0 and keeps your recordings.

Known, also in 0.20.0: if the phone turns off suddenly, an extra copy can be left in `Recordings/Hed`, and deleting or locking the recording does not remove it. After that, look in the folder when you delete or lock something private.

Known, also in 0.20.0: when one backup place is on and another is switched off or removed, the delete question can still say the backup will be deleted, while the copy in that other place stays.

Not checked yet: the changes in this version were tried on an emulator, in Hebrew and English. On a real phone only the update and opening the app were checked. Not checked: the other languages on screen, and the computer transfer from its new place.

## 0.20.0

The second public beta.

**Keep another copy of recordings you cannot afford to lose.** Hed makes one by itself in `Recordings/Hed`, and can keep an encrypted backup.

All the changes since 0.12.0 are below.

### New

#### Transfer with a computer

- A new screen, "Transfer with a computer", in the menu of the recordings list. A browser on a computer on the same Wi-Fi or cable network downloads recordings from the phone and sends files to it. Nothing is installed on the computer.
- The screen shows the whole address to type in the browser.
- The connection is encrypted (HTTPS) with a certificate that the phone made, so the browser says that it is not private. The screen shows the certificate's fingerprint, to compare before you continue.
- The certificate is made once, its key stays in the phone's secure key store, and the same port is used when it is free, so the address stays the same and the browser can remember the phone.
- A six-digit code shown on the phone lets one browser in, once. After that the code is hidden and "Start again" appears. Another browser that opens the address is told to start again on the phone. Five wrong codes stop the transfer.
- It works only over Wi-Fi or a cable network, and only for devices on that same network. Never over mobile data or inside a VPN.
- It works only while its screen is open. Leaving the screen, switching apps, locking, another screen covering it, turning the display off or starting a recording stops it. The phone's screen stays on meanwhile.
- It also stops after ten minutes without use, or when the network is lost or changes. The phone says why it stopped (no Wi-Fi, ten idle minutes, too many wrong codes, or it could not start), and offers to start again.
- The screen shows whether it is waiting for the computer, connected, sending or receiving, and how many recordings were sent.
- The screen says that locked recordings are not shown, that hidden parts are sent as a tone, that cut parts travel too, and that this should be used only on a network you trust.
- On Android 17 it asks for permission to reach devices on the local network.
- The page on the computer lists the recordings with their names and details, without the locked ones. It marks those whose cut parts are inside the file and those whose hidden parts are a tone. It is in the app's language, right to left where needed.
- You can download one recording, or the chosen ones (all of them when none is chosen) as one ZIP file, `Hed.zip`, where equal names are numbered. Each file carries its name, markers, text and summary inside.
- Files are sent to the phone by choosing them or dragging them onto the page. They go one after another and wait their turn while another transfer runs, and the browser warns before you leave the page in the middle.
- Files from a computer are only added. Nothing on the phone is renamed or removed.
- For each file the page says what became of it: added, already on the phone or in its trash, no sound in it, could not be read, no room, stopped on the phone, or not finished yet (then look on the phone).
- The phone takes the files in as a background job, so it finishes even after you leave the screen. A file is refused when there is not enough room, and room is always left for a recording that is running.

#### Share with everything inside

- A new switch in the export window, "With everything inside": one file with the audio, name, folder, tags, markers, notes, transcript, summary and the texts made from them.
- It is shared through the phone's share sheet, so also over Bluetooth. There is no format to choose and no saving to a folder.
- The file is not encrypted. The window says so, and says what happens to cut and hidden parts.
- Parts that you cut are inside the file, sound and words, and an ordinary player plays them.
- With hidden parts, the audio is made anew with a tone in their place, their words are replaced, their markers are left out, and the summary and written texts are not included. Such a file gets an id of its own, so it is never taken for the original, and taking the same one in twice is noticed.
- Locked, trashed and unfinished recordings, and ones whose audio is not on the phone, never leave this way. Nothing is handed over if a recording was locked, trashed or edited while its file was being made.
- Only what is current travels: not titles or markers that you replaced or deleted, and not tasks that you rejected.
- Progress is shown while the files are made, and the preview shows the cut text too.
- Hed takes such a file in with its details, as a new recording: unlocked, outside the trash, and with tasks only as suggestions. What cannot be read in it is left out.
- Taking in Hed's own file with the very same audio puts the sound back into a recording whose audio was removed from the phone, and takes that recording out of the trash if it is there. A watched folder leaves a trashed one where it is, and runs no rules on audio that it brought back.
- If the audio of the existing recording is not on the phone and the file holds other audio under the same id, the file comes in as a separate recording, unless the existing one is locked. While the audio is still on the phone, such a file is reported as already there.

#### Free up space

- A new page, opened from the Storage screen, removes from the phone the audio of the recordings you choose. The name, transcript, summary, notes and markers stay.
- It offers only recordings that are backed up outside the phone: on a computer at home, a server or a cloud service. A folder does not count. The largest come first, each with where it is backed up, with "Select all" and a button that shows how much will be freed.
- It says why nothing can be removed, and how many recordings changed since the last backup, and offers "Back up now".
- Before removing, it says that the only copy will be in the backup, how much will be downloaded to check it, to keep the recovery key, and how many of the chosen recordings have no transcript.
- Each description and every part of the audio is read back from the backup and the fingerprints are compared. Audio is removed only if the recording did not change since, is not locked and is not in the trash.
- The second copy on the phone goes with it, also an older one left in another folder and one saved through Downloads. It says if copies are still on the phone outside the app, Android asks you to remove the ones that only you can remove, and a copy whose address cannot be read is reported.
- Removing and bringing back are jobs that can be cancelled. Each ends with a message, such as how many recordings were removed and how much was freed.
- A recording that was not removed is listed with the reason: changed since the backup, no answer, the copy does not match, another phone manages the backup, waiting for Wi-Fi, damaged file, the files could not be changed, or locked, in the trash or being transcribed.
- Audio comes back from the same page, from the button in the list or from the player, with a clear message when it is not found, the backup does not answer, Wi-Fi is needed or space is short. It is accepted only if it is the same file byte for byte, and is written aside before it takes its place.
- In the list such a recording is marked "Audio in backup only", and its play button becomes "Bring back the audio". Opening it shows a panel instead of the wave, the controls and the editing. The transcript, notes and markers stay.
- Exporting, sharing, splitting, saving as new, joining, leveling, quoting and transcribing ask to bring the audio back first. It cannot be locked before that either.
- Automatic transcription, and transcription of a selection, skip such recordings (a selection says how many). Rules that need the audio skip them and write why in the journal.
- In the trash such a recording is never erased automatically after 30 days, and the 30 days start again when the audio comes back. Moving it to the trash explains this, its row in the trash says that it stays, and the question before deleting it for good adds that audio which exists only in the backup is deleted there too, and nothing of it will be left. Emptying the trash from the Storage screen asks the same.
- The recording's details say when the audio was removed, where it was backed up, and that it cannot be checked while it is not on the phone.
- A backup never sends, replaces or deletes the stored audio of such a recording. It keeps updating its description, and is marked as holding the only copy.
- Each backup place says when removed audio is no longer found there (and asks for attention), how many recordings were not sent to it because their audio is not on the phone, and how many that you deleted here are still kept for another phone, with "Delete from this backup too". That yes covers only the recordings you were asked about.
- A restore puts only the audio back into recordings that are on the phone without it, and changes nothing else in them.
- Before a backup place or the backup is turned off, the computer is disconnected or another one is paired, or a new or an encrypted backup is started, the app says how many recordings have audio that exists only there.
- A new backup, encryption or a new key is held back while removed audio is only in the current backup. "Start anyway" asks a second time. The key of the earlier backup is kept, so the audio can still come back from it, and deleting such a recording says that it is not deleted there.
- A phone that takes over a backup does not erase audio that the other phone removed from itself.
- If two phones use one backup, update both first: 0.12.0 does not know that the other phone removed the audio, and can still delete it from the backup.

#### Smart folders

- A smart folder is a saved search whose contents update by themselves. Smart folders are made, renamed, changed and deleted on the folders and tags page. Deleting one removes only the search.
- Conditions: words (each one has to be in the name, kind of recording, folder, tags, date, summary or transcript), tags that must all be there, any of several kinds of recording (also imported and edited ones), one folder, favorites only, a date (any time, the last 7, 30 or 365 days, or between two dates), and the shortest and longest length in minutes.
- It is not saved without a name and at least one condition, with a name already in use, or with a length or date range that is the wrong way round.
- The page shows how many recordings each one finds and their total length. Each one is also a button above the recordings list that combines with the other filters, and tapping it on the page opens the list filtered by it. Search by meaning stays inside it.
- "The last so many days" moves on with the date. Locked recordings and the trash never appear.
- Renaming a folder or a tag updates the smart folders that look for it (undoing puts them back), and removing one warns which smart folders will find nothing.
- They are part of the backup and of the settings file, and come back from both. One that cannot be read is skipped.

#### Languages

- The screens are now also in Spanish, Arabic, Russian, French, German and Brazilian Portuguese, eight languages in all. Transcription is still for Hebrew.
- A language can be chosen for Hed alone in Android's per-app language settings.
- Tags in a rule can also be separated with an Arabic comma.

#### Also new

- Each of the marker, note, name, live text and microphone buttons of the recording screen can be hidden in Settings. Pause and stop always stay, and a hidden marker button leaves its place empty, so they do not move. The choice is part of the settings file and of the backup.
- A new alert, "Not recording from Bluetooth", says when the chosen Bluetooth microphone is not in use, while the app keeps trying it.
- Transcripts, summaries and other texts that you asked for are now saved in a waiting line. They are no longer lost when the app is closed or the phone restarts: they go on when the app is opened, and also while the phone is charging with enough battery.
- A request that the computer at home could not take because it was away, busy, full or failing is kept and asked again later. One that it tried and could not do is sent three times and then marked as failed. One that was started three times with nothing done waits for "try again".
- When Android's daily time for long tasks runs out, what was finished is kept, the rest is not cancelled and goes on when the app is opened, and a message says so. "Try again" on a notification, when Android does not let work start, keeps the request until the app is opened.
- A shared voice message opened in "Transcribe without saving" goes to the front of the line.
- With a screen reader, the player's seek bar offers skipping by the chosen number of seconds and jumping to the previous or next marker or stop (named with its time), and in the editing tools also steps of one second and of a tenth of a second.
- A screen reader reads the transfer code digit by digit.

### Changed

- The warning about a recording that is waiting to be saved says to free some space if storage is full, and has a button that opens the phone's storage.
- The explanation of the headset marker button says that with a Bluetooth microphone the headset may treat it as a call button, and then no marker is added.
- The app keeps 8 MB in reserve, so that moving to the trash, erasing and refreshing the list still work on a full phone.
- After erasing, the app says when a copy of the recording may be left outside it.
- Emptying the trash from the Storage screen asks the same question as deleting from the trash, with the size.
- The texts for taking over a backup, starting a separate one and encrypting say more exactly what is sent again and what stays only in the old backup, and that an old backup that was not encrypted stays that way.
- The message about a lost recovery key says to first bring back audio that is only in the backup, with the key you wrote down.
- The speech page says that transcription is made for Hebrew.
- In the speaker window, moving a paragraph to another speaker looks and reads like an action, with an arrow, and not like something to tick.
- Deleting a rule also forgets which files of its watched folder it had seen or tried.
- The part of the sound wave that was not played yet is easier to see, also in the seek bar, and a silent stretch on the recording wave has a line under it, so it does not depend on color alone.

### Fixed

#### Recording and saving

- Finishing one save, turning listen-back on or off, or a failed start no longer takes away the protection (the notification and keeping the processor awake) of another save that is still running.
- A save goes on to its end even when Android closes the recording service.
- A recording started from the widget or the tile just as a save finished is no longer stopped by that save's cleanup, and starting right after stopping no longer collides with the stop.
- A recording that could not be turned into a file is no longer silently missing. The record and list tabs show how many are waiting to be saved, with a tap to try again, and a notification says so.
- A save that failed for lack of room is tried again after room is made.
- The app no longer says that everything was saved while a save is waiting or has failed. It says that an interrupted recording was saved only if it really was, and takes back an earlier "saved until here" notice when saving fails.
- Pressing record with storage completely full says that there is no room instead of crashing the recorder, and a recording that fails to start leaves no empty folder.
- An unexpected error while finishing a recording no longer kills the recorder, which could take a running recording with it, and no longer does so again every time the app starts.
- The raw audio pieces are deleted only after the details of the finished recording were read.
- The background job that rescues unfinished recordings no longer waits forever when one of them cannot be saved.
- A small file write that fails on a full disk no longer leaves its temporary file behind.
- A recording or a listen-back that was asked for before the microphone was allowed still starts if the screen was rebuilt meanwhile, for example by turning the phone.
- With a large library, pressing record no longer waits for the check for unfinished recordings.
- The "nothing has been heard" alert no longer fires the moment a long call ends.
- A paused recording lets the phone sleep, unless it has a time set to stop, instead of draining the battery.
- A minimized recording screen stays minimized when the phone is turned.

#### Microphone and Bluetooth

- Choosing a Bluetooth microphone now opens the Bluetooth voice link, so the sound comes from it and not from the phone's own microphone.
- A chosen microphone that disconnects and comes back, or is taken by a call, is asked for again.
- Rules that start with a Bluetooth device did not work on a real phone, because the app did not receive the connect and disconnect events. Now it does, and a device with two kinds of link counts once.

#### A full phone

- Moving to the trash, deleting for good, renaming, marking as a favorite and editing markers on a full phone say that there is no room instead of crashing.
- Opening the app with full or damaged storage no longer crashes it while it clears old trash. A list that could not be read shows that storage is full instead of looking empty, and the list and other live views try again.
- Playback no longer crashes the app when the listening position cannot be saved.
- Saving a rule, a setting, the file name pattern or a sound choice, and adding or removing a dictionary word, say that there is no room and keep the page open instead of crashing. The rule page closes only once the rule was written.
- Correcting a word is kept even when the dictionary cannot learn it.
- When several recordings are trashed, locked or erased together, one that fails no longer stops the others. A failed write while locking no longer leaves other recordings unlocked or their names in notifications.
- A recording from the widget or the tile is no longer refused for lack of room because of what an interrupted import, transcription or model transfer left behind: it is cleared first. It is also cleared when a save finds no room.

#### Working files and long tasks

- The working files of restoring, editing, joining, importing, quick transcription, transcription on the phone and sending sound to the computer at home are no longer in the cache that Android empties when space runs low. So a recording can no longer come out with part of its sound missing, and a restore cannot report success for one that lost its sound.
- Starting another long task no longer deletes the folder that a running import, or an import by a rule, is still writing into.
- The "working" notification no longer stays stuck after the work ended, with a Cancel button that does not remove it.
- A second long task can no longer run beside the first and share its progress bar and Cancel button.
- Transcriptions that the phone queued by itself for charging time no longer go on using the battery after it is unplugged.
- When Android's daily time for long tasks runs out, the service stops itself, so Android no longer ends the app for leaving it running, and the progress notification does not come back.

#### Trash, deleting and copies

- A phone clock that jumps forward no longer empties the trash at once. A recording is erased only after it was found expired twice, three days apart, so it stays about three days longer.
- Deleting a single recording for good is asked in words for one.
- The trash and delete questions no longer promise that a backup will be deleted when it is kept, because another phone manages it. With no backup turned on they do not say that a backup will be deleted, and warn that turning the same backup on again may delete those recordings from it.
- "Every recording has a copy" is shown only when it is true, counting locked recordings that have none.

#### Editing and markers

- Adding, deleting or editing markers quickly, or before they had loaded, no longer erases other markers and their notes.
- Several cuts, hides or undos in a row are all kept.
- Splitting, saving as new and joining use the edits as they are written, and say that they failed if these cannot be read, instead of making a recording without the cuts or the hidden parts.

#### Backup and restore

- The automatic backup, and transcribing while charging, keep working after a phone restart or an app update without the app being opened.
- A recording made from the widget or the tile without opening the app is backed up soon afterwards.
- A restore that turns on transcribing while charging schedules it right away.
- Listening to a recording no longer marks it as changed, so it is not backed up or copied again for that.
- Restoring a backup on a phone that already has recordings of its own no longer changes the chosen recording type.
- A restore that runs out of room leaves the phone going on with that same backup, so new recordings are not left without one, and says so.
- The explanation about someone else's computer appears in the encryption window only when such a place asked for encryption.
- A changed certificate of the computer at home is shown on its backup place, with a button to connect again. A missing permission for the home network is no longer reported as the computer being away.

#### Transcription and models

- Cancelling one transcription no longer makes every other waiting one fail.
- A transcription whose temporary sound file disappears no longer goes round forever. It fails, and can be tried again.
- Cancelling takes effect also during long stretches where nobody speaks.
- A piece of sound that cannot be read is no longer treated as silence, with its words missing from the transcript.
- A very long transcription gives up only after the engine dies three times with no progress in between, not three times in total.
- Asking again for a text while it is still stopping after Cancel is no longer ignored, and cancelling just as a transcription finishes no longer lets its automatic summary run.
- Recordings that wait for you to choose a model are still transcribed if the screen was rebuilt meanwhile.
- A half-downloaded or empty model file no longer takes the place of the working model, and a good file is not rejected because its first piece arrives very small.
- The download window and notification name the model that is being brought (live text, search by meaning or a file), not always the speech model.
- The window for a shared voice message says that transcribing was stopped (also after Cancel on the notification), and offers to try again, instead of an endless progress bar. When Android ended the app and the window comes back, it reads the message again.

#### The computer at home

- A computer that is busy, full, failed or shows a changed certificate (with advice to connect again, and a warning that someone may be pretending to be it) is reported as such, and not as away. A sound file that cannot be read on the phone is no longer blamed on the computer.
- Pairing with an outdated code, or without the permission for nearby devices, says which of these is wrong.
- Fetching the speech model says when the computer no longer knows the phone, its certificate changed or the permission is missing.
- On Android 17, the transcript, summary, question and speech screens, and a shared voice message, ask for the permission to reach the computer, instead of just failing.
- A speaker without a name is sent to the computer and written into summaries in the language of the request, Hebrew or English, and not the language of the screen.

#### Rules and watched folders

- A recording or a rule that cannot be read no longer stops all the other rules. It is noted once in the rules journal.
- A run of the rules that fails is tried again later. A step that fails because the phone is full is tried again and written in the journal, and a rule whose saving failed halfway on a full disk cannot run afterwards on every old recording.
- A rule that transcribes or summarizes waits up to three days for a computer at home that cannot take the work, asking less and less often, instead of failing after a few quick tries. Steps that wait are also looked at after the phone restarts.
- Steps that need the words, such as summarizing, sharing, exporting the text or sending it to an address, wait until the words exist.
- The rules journal says why the computer at home did not do a step.
- A watched folder that is briefly unavailable or shows only some of its files no longer makes them all count as new, be imported again and run the rule again. A file is not imported a second time when the rule fails right after importing it.
- A watched file that could not be taken is tried again, with growing gaps, up to eight times, instead of being marked as seen. One that found no room is imported once there is space.
- Words in a rule that stand for the date or the time are still filled in after the app's language is changed.

#### Widget

- A widget added or redrawn during a recording keeps its stop, pause and marker buttons instead of looking idle, and its clock goes on from the right time, also when paused.
- Opening the app redraws the widget, so its words follow a change of language.
- In the two-row widget, the words are under the icons and shrink to fit instead of being cut off on a narrow widget: Record and the three kinds of recording at rest, Pause, Resume and Marker while recording.

#### Screens, turning the phone and languages

- Turning the phone, changing the language or Android rebuilding the screen keeps the selection (without recordings that are gone meanwhile), the search text (without the keyboard popping up), the filters, the place in the list, the offer to name and file a recording that was just saved, and a player opened from a notification.
- Open windows and what was typed in them also stay: a question, names, folders, tags and speakers, marker text, go to time, chosen words, a word correction with its boxes, the speed, skip, summary and writing menus, the storage confirmations and the questions of the folders and tags page.
- A new recovery key or lock code on the screen is no longer replaced by another one when the phone is turned, and your progress in that window stays.
- A name that is mostly Hebrew but starts with an English word runs right to left (and stays on the same side of the screen), a name with no letters (a date, a phone number) runs left to right, and the names of the running and the playing recording and in the list of what was sent run in their own direction.
- With large text, the names of the tabs and of recordings take two lines, and the wave in the player takes less height.
- The button under a problem message sits below the words instead of squeezing them from the side.
- The privacy policy link in Settings opens the policy in the app's language. In Hebrew it opened the English one.
- Naming a speaker also updates summaries and written texts made in another language than the screen.

#### Sharing and files

- Sharing more than 200 recordings at once no longer closes the app. It says that up to 200 can be shared and suggests saving them to a folder, and in the audio and transcript export windows the share button is off with the reason above it. Saving still works. If Android refuses a share, a message is shown.
- When you share from Hed, the list no longer offers to import the file back into Hed or to transcribe it with Hed.
- A Hed file that another program made or changed can no longer arrive locked, closed or already in the trash.
- Taking in an M4A or WAV copy of Hed's that was changed outside the app no longer leaves the old description inside, which made every second copy of the new recording fail its check.
- An MP3 that Hed made and another program tagged again, also in the older ID3 2.3 format, is recognized and its details are read correctly.

#### Screen readers

- The clock on the player reads the time, and not only that it can be tapped to go to a time. The speed button says the current speed.
- On the home screen, the back to recording button reads the running time, the running recording bar reads what is in it, the round record buttons are announced as buttons, and the widget says when the recording is paused.
- Buttons that look alike say what they act on: undoing an edit, editing or deleting a marker (by its text and time), undoing in the rules journal (by rule and time), accepting or rejecting a task, restoring or deleting in the trash. Play buttons of unnamed recordings say their date and time.
- Each entry of the rules journal is read as one item, with its undo button apart.
- A new recovery key or lock code is read letter by letter, with a stop between groups.
- Rows that open say whether they are open, such as licenses, more export options and months, and headings are marked as headings, among them the recording type on the recording screen.
- Single choices are announced as such with their state: recording types, sort order, folder lists, export formats of audio and transcripts, listen-back lengths, the buttons of the tasks page, and the buttons, devices and addresses of the rule editor. The microphone menu says which one is in use, and weekdays are read by their full names.
- Rows that can be pressed are announced as buttons: markers, recordings and their sort window, folders and tags, speaker names, rule cards, storage rows, written texts and summary lines, quoted passages in answers, and the line that says a recording was saved, which is also taller.
- Items of the readiness check that need attention have a warning sign, not only another color, and are read as needing attention.
- A transcript paragraph says when words in it were cut, are hidden when shared or may be wrong. The bar of actions for chosen words is its own part of the screen.
- It is told when something appears by itself: the backup being looked into before a restore, a wrong key or code, a live text failure, the text of a shared voice message being ready, or that no speech was found.

### Privacy and security

- The on-device AI library was moved back from ONNX Runtime 1.32.0 to 1.28.0, so the app no longer contains Microsoft's telemetry code. In 0.12.0 the part that starts it was removed, and no connection from it was seen.
- The app declares no new permission. The network permissions are now also used for the transfer, and the app accepts connections only while the transfer screen is open.
- Markers inside hidden parts are no longer carried into a recording made by splitting, joining or saving as new.
- A new recording made from one with a hidden part is no longer named after the title that the summary gave it.
- A hidden part that reaches the end of a recording covers also the last bit of sound and words.
- The list of what was sent records a send only after the computer answered as the paired one, and nothing when the permission is missing and nothing left the phone. Every recording that a computer downloads is listed before its first byte goes.
- The waiting line of texts holds only ids of recordings and no words, messages of "Transcribe without saving" are never written to it, and a request is dropped if its recording was meanwhile trashed or locked.
- The privacy policy, in all its languages, now says that the second copy in `Recordings/Hed` holds the original sound and the whole text, so parts that you cut or hid can still be heard and read there.
- It describes the transfer with a computer and the file with everything inside: not encrypted, with cut parts and with date, time, time zone and pauses, never with hidden parts or voice data, and staying wherever it was saved even after you delete the recording.
- It describes removing audio after a checked backup: the second copy goes with it, the recording stays in the trash until you delete it, a small file is added to the backup, and copies that Hed no longer keeps track of stay.
- It names the two cases where deleting on the phone does not delete from a backup: another phone manages it (until you choose to continue that backup from this phone), or another phone removed that audio from itself. And that the trash keeps a recording for at least 30 days.
- It now explains permissions that the app already had: the state of the network, starting after a restart or an update, working in the background and vibration.

### Under the hood

- The transfer is a small HTTPS server inside the app, in the one place that opens network connections and now also the only one that listens. It listens on port 8765 or a random one, limits how many connections are open, how large and slow a request may be and how long nothing may move, and sends strict browser security headers and a content security policy. Downloads are plain links that open in a new tab.
- Names of incoming files are cleaned, and one data transfer runs at a time.
- A description in an incoming file that is longer than 32 MiB or than the file itself is refused, titles are cut to 200 characters and cleared of control characters, an unreadable description of another program is stripped, and half-received files are cleared.
- The recorder changes its state on one thread only, which closes races between saving, starting and stopping. A save that outlives the service is shown as saving and is not picked up a second time.
- Bluetooth events have their own receiver, waiting texts have their own job for charging time, and leftovers are cleared when the app starts.
- The library database moved from version 6 to 7. A recording without its audio is marked in `away.json`, with the audio's fingerprint, size and backup places, and no second copy is made for it again. Smart folders are kept in `smart.json`, where a damaged file is set aside and not written over, and unknown fields are kept.
- The third-party notices match what ONNX Runtime 1.28.0 contains.
- Release builds come out the same from build to build, as preparation for F-Droid. The release build is shrunk but no longer optimized, and the app bundle is not split by language.
- The code modules are grouped into `core/` and `features/` folders, with the same names.

### The home computer server

- After answering that it is busy or has no room, the server takes in the rest of the upload, so the phone receives the answer instead of a broken connection.


Android 12 or newer, 64 bit ARM. It installs over 0.12.0 and keeps your recordings.

Known, also in 0.12.0: if the phone turns off suddenly, an extra copy can be left in `Recordings/Hed`, and deleting or locking the recording does not remove it. After that, look in the folder when you delete or lock something private.

Known: when one backup place is on and another is switched off or removed, the delete question can still say the backup will be deleted, while the copy in that other place stays.

Not checked yet: most of what is new was tried on an emulator only (on a real phone: the update over 0.12.0, the transfer with a computer and the widget). Also not checked: folding phones, Bluetooth and USB microphones, Bluetooth rules, sending over Bluetooth, TalkBack, restoring a backup on a real phone, real Nextcloud and S3 services, and the new languages by people who speak them. These fixes were not tried even on an emulator: Android clearing its cache during a long task, markers tapped in quick succession, and the trash after the clock jumps. If something goes wrong, open an [issue](https://github.com/solvaris-studio/hed-recorder/issues), without recordings or transcripts in it.

## 0.12.0

The first public beta.

**Keep another copy of recordings you cannot afford to lose.** Hed makes one by itself in `Recordings/Hed`, and can keep an encrypted backup.

- Android 12 or newer, 64 bit ARM.
- Encrypted backup to a folder, to your own computer, or to Nextcloud, WebDAV or S3 storage that you choose. Off until you turn it on.
- Transcription needs a model of 874 MB. Hed downloads it when you tap, over Wi-Fi only.
- The part that runs on a home computer is experimental.

Not checked yet: folding phones, Bluetooth and USB microphones, and a full listening pass with TalkBack. If something goes wrong, open an [issue](https://github.com/solvaris-studio/hed-recorder/issues), without recordings or transcripts in it.
