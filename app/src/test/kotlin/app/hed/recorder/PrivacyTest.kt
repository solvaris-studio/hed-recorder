package app.hed.recorder

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The settings open the policy in the language of the app, on the project's page. */
class PrivacyTest {
    private fun path(values: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$values/strings.xml")).getElementsByTagName("string")
        .let { l -> (0 until l.length).map { l.item(it) } }.single { it.attributes.getNamedItem("name").nodeValue == "about_privacy_path" }.textContent

    /** The public repository is the folder public/ with the code beside it, so a file is either there or at the top here. */
    @Test fun `the page it opens is published`() = File("src/main/res").listFiles().orEmpty().filter { File(it, "strings.xml").isFile }.forEach { folder ->
        val path = path(folder.name)
        assertTrue(path, File("../public/$path").isFile || File("../$path").isFile)
        // The page at the top is the English one, and every other language of the app has a page of its own.
        if (folder.name != "values") assertTrue("${folder.name}: $path", path.startsWith("docs/"))
    }
}
