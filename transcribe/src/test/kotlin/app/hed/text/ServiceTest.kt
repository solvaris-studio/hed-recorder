package app.hed.text

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceTest {
    private fun allows(url: String) = url.toHttpUrlOrNull()?.let { allows(Service.DROPBOX, it) } ?: false

    @Test fun `only the files and the permission of this app are allowed in Dropbox`() {
        for (yes in listOf(
            "https://api.dropboxapi.com/oauth2/token", "https://api.dropboxapi.com/2/auth/token/revoke", "https://api.dropboxapi.com/2/files/list_folder", "https://api.dropboxapi.com/2/files/list_folder/continue",
            "https://content.dropboxapi.com/2/files/upload", "https://content.dropboxapi.com/2/files/download",
        )) assertTrue(yes, allows(yes))
        for (no in listOf(
            "http://api.dropboxapi.com/2/files/list_folder", "https://api.dropboxapi.com.evil.com/2/files/upload", "https://api.dropboxapi.com@evil.com/2/files/upload", "https://api.dropboxapi.com:444/2/files/upload", "https://www.dropbox.com/oauth2/authorize",
            "https://api.dropboxapi.com/2/users/get_current_account", "https://api.dropboxapi.com/2/sharing/create_shared_link_with_settings", "https://api.dropboxapi.com/2/files/../users/get_current_account", "https://content.dropboxapi.com/oauth2/token", "",
        )) assertFalse(no, allows(no))
    }
}
