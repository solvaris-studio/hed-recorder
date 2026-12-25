package app.hed.recorder

import app.hed.audio.Edits
import app.hed.audio.Op
import app.hed.audio.Paragraph
import app.hed.audio.Transcript
import app.hed.audio.Word
import org.junit.Assert.assertEquals
import org.junit.Test

class ExportsTest {
    @Test fun `with everything inside, what others will get has what was cut and not what was hidden`() {
        val said = Transcript("model", 1, listOf(Paragraph(listOf(Word("cut", 0, 100), Word("open", 200, 300), Word("secret", 400, 500)))))
        val edits = Edits(listOf(Op(Op.Type.CUT, 0, 1_200), Op(Op.Type.HIDE, 3_100, 4_100)))
        fun read(whole: Boolean) = said.edited(told(edits, whole), 8_000, 8_000, "[hidden]").paragraphs.joinToString { it.text }
        assertEquals("cut open [hidden]", read(true))
        assertEquals("open [hidden]", read(false))
    }
}
