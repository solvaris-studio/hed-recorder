# Google Drive

Backup to Google Drive is written but not part of the released app, because it was not yet tested against a real account. Google gets encrypted backups only. To try it in your own build:

1. Create a project in the [Google Cloud console](https://console.cloud.google.com), and turn on the Google Drive API.
2. In Google Auth Platform, choose External, and add the scope `https://www.googleapis.com/auth/drive.file` only. It lets the app see the files it made and nothing else. Add yourself as a test user.
3. Create a client of type Android, with the package name `io.github.solvaris_studio.hed` and the SHA-1 of the certificate that signs your build (`keytool -list -v -keystore <file>`). Every certificate needs a client of its own: one for a debug build, one for a release, and one for the certificate of Google Play if Google signs the app. There is no secret to put in the code.
4. Add `hed.drive=true` to `local.properties` and build.

**While the project is in Testing**, up to 100 test users can use it, and Google ends every permission [seven days](https://support.google.com/cloud/answer/15549945) after it was given. The backup then stops, the app says so, and you allow it again on the backup screen. What was sent stays there, and nothing is sent twice.

**To end that limit**, the project has to be published (In production). For that Google asks for a home page and a privacy policy, [on a domain that you own and have verified](https://support.google.com/cloud/answer/13807376). A page on a site that you share with others may not be accepted, so plan for a domain of your own. The scope above is not a sensitive one, so no security review is needed, only the check of the name and the pages.
