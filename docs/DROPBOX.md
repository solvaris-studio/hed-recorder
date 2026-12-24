# Dropbox

Backup to Dropbox is in the app only when whoever builds it has an app key from Dropbox. Without a key it is not offered. It was not yet tested against a real account. Dropbox gets encrypted backups only. To have it in your own build:

1. In the [App Console](https://www.dropbox.com/developers/console/apps), create an app: Scoped access, then **App folder**, then a name. The app sees one folder, `Apps/<name>`, and nothing else in the Dropbox. The name may not contain "Dropbox" or begin with "Drop".
2. On the Permissions tab, tick `files.metadata.read`, `files.content.read` and `files.content.write`, and press Save changes. Do it before anybody signs in: a permission that was given earlier does not change. `account_info.read` is ticked and cannot be removed, but the app does not ask for it.
3. On the Settings tab, turn on "Allow public clients". The app signs in without a secret, and Dropbox calls that a public client. Leave the redirect addresses empty: the app does not use one. Dropbox shows a code, and you paste it into the app.
4. Copy the **App key**. It only names the app and is not a secret. The App secret is not needed: do not put it anywhere.
5. Add `hed.dropbox=<App key>` to `local.properties` and build.

The app keeps what renews the permission closed with a key of Android, and it never goes into a backup. Removing Dropbox in the app gives the permission back. You can also do that in your Dropbox account, under Connected apps. The files stay until you delete them.

**A new app is in development status.** At first only your own account can connect. "Enable additional users" on the Settings tab allows up to 500. Once 50 people are connected, there are [two weeks](https://docs.dropboxapi.com/dropbox-api/docs/developer-resources/developer-guide#production-approval) to apply for production approval and to get it. After that nobody new can connect, and those who are connected go on as before.
