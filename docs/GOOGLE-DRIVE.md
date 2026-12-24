# Google Drive

Backup to Google Drive is written but not part of the released app, because it was not yet tested against a real account. To try it in your own build:

1. Create a project in the [Google Cloud console](https://console.cloud.google.com), and turn on the Google Drive API.
2. In Google Auth Platform, choose External, and add the scope `https://www.googleapis.com/auth/drive.file` only. It lets the app see the files it made and nothing else. Add yourself as a test user.
3. Create an OAuth client of type Android, with your application id and the SHA-1 of your signing certificate (`keytool -list -v -keystore <file>`). There is no secret to put in the code.
4. Add `hed.drive=true` to `local.properties` and build.

While the project is in testing, Google asks for the permission again every seven days. Removing that limit needs a published project with a home page and a privacy policy.
