package com.fullreader.studio

import com.fullreader.app.tts.studio.VoicePack
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StudioReaderTest {
    @get:Rule val files = TemporaryFolder()
    private val reader = StudioReader()

    private fun open(file: File) = reader.respond(JSONObject()
        .put("action", "open").put("path", file.absolutePath))

    private fun chapter(n: Int, actors: JSONObject = JSONObject()) = reader.respond(
        JSONObject().put("action", "script").put("chapter", n).put("actors", actors),
    ).getJSONObject("script")

    @Test fun sendsOnlyCatalogThenChosenChapterWithConsistentActors() {
        val source = files.newFile("候车室 test.txt")
        val text = "第一章 风\n末班车已经走远了。\n第二章 雨\n林晚问道：“听见了吗？”\n陆川说：“听见了。”"
        source.writeText(text)
        val catalog = open(source)
        assertEquals(2, catalog.getJSONArray("chapters").length())
        assertFalse(catalog.toString().contains("末班车"))
        val script = chapter(1, JSONObject().put("陆川", "Aiden"))
        assertFalse(script.toString().contains("末班车"))
        assertEquals(VoicePack.sha256(text.substringAfter("走远了。\n")), script.getString("chapterSha256"))
        val cues = script.getJSONArray("cues")
        val line = (0 until cues.length()).map(cues::getJSONObject).single { it.getString("speaker") == "陆川" }
        assertEquals("Aiden", line.getString("voice"))
        assertEquals(text.substring(line.getInt("start"), line.getInt("end")), line.getString("source"))
        assertTrue(runCatching { chapter(2) }.isFailure)
        assertEquals(0, chapter(0).getInt("chapter"))
    }

    @Test fun textPdfIsReadableAndImageOnlyPdfOffersOcr() {
        val pdf = files.newFile("test.pdf")
        PDDocument().use { doc ->
            val page = PDPage()
            doc.addPage(page)
            doc.save(pdf)
            assertTrue(runCatching { open(pdf) }.exceptionOrNull()?.message?.contains("扫描版") == true)
            PDPageContentStream(doc, page).use { stream ->
                stream.beginText()
                stream.setFont(PDType1Font.HELVETICA, 14f)
                stream.newLineAtOffset(40f, 520f)
                stream.showText("The train disappeared into the night.")
                stream.endText()
            }
            doc.save(pdf)
        }
        assertEquals(1, open(pdf).getJSONArray("chapters").length())
        assertEquals("The train disappeared into the night.",
            chapter(0).getJSONArray("cues").getJSONObject(0).getString("source"))
    }
}
