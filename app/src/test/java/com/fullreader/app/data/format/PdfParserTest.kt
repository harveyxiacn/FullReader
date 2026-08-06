package com.fullreader.app.data.format

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class PdfParserTest {

    @Test
    fun mapsExtractedTextToMetadataAndChapters() {
        val saved = PdfParser.extractor
        PdfParser.extractor = PdfParser.Extractor {
            PdfParser.Extracted(
                title = null, // force filename fallback
                author = "Lewis Carroll",
                subject = "Project Gutenberg",
                text = "The Project Gutenberg eBook of Alice\n\n" +
                    "CHAPTER I.\nDown the Rabbit-Hole\n" +
                    "Alice was beginning to get very tired of sitting by her sister.\n\n" +
                    "CHAPTER II.\nThe Pool of Tears\n" +
                    "Curiouser and curiouser!\n",
            )
        }
        try {
            val book = PdfParser.parse(ByteArrayInputStream(ByteArray(0)), "wonderland.pdf")

            assertEquals("title falls back to filename", "wonderland", book.title)
            assertEquals("Lewis Carroll", book.author)
            assertEquals("Project Gutenberg", book.description)
            assertEquals("PDF", book.formatName)
            assertEquals("zh-CN", book.language)
            assertTrue(book.text.contains("Down the Rabbit-Hole"))
            assertTrue(book.chapters.any { it.title.contains("CHAPTER I") })
        } finally {
            PdfParser.extractor = saved
        }
    }

    @Test
    fun fallbackSingleChapterWhenNoHeadings() {
        val saved = PdfParser.extractor
        PdfParser.extractor = PdfParser.Extractor {
            PdfParser.Extracted(
                title = "Plain",
                author = null,
                subject = null,
                text = "Some text without any chapter headings at all.",
            )
        }
        try {
            val book = PdfParser.parse(ByteArrayInputStream(ByteArray(0)), "plain.pdf")
            assertEquals("Plain", book.title)
            assertEquals(1, book.chapters.size)
            assertEquals("正文", book.chapters[0].title)
        } finally {
            PdfParser.extractor = saved
        }
    }

    /**
     * Exercises the real pdfbox-android read path (the Android resource loader is
     * patched to serve the AAR font assets from the test classpath). Skipped
     * gracefully when the mockable android jar cannot provide an AssetManager.
     */
    @Test
    fun realPdfboxRoundTrip() {
        if (!PdfboxTestSupport.available) return

        val pdf = ByteArrayOutputStream()
        PDDocument().use { doc ->
            val page = PDPage()
            doc.addPage(page)
            PDPageContentStream(doc, page).use { cs ->
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, 12f)
                cs.newLineAtOffset(50f, 720f)
                cs.showText("CHAPTER I. Down the Rabbit-Hole")
                cs.newLineAtOffset(0f, -20f)
                cs.showText("Alice was beginning to get very tired.")
                cs.endText()
            }
            doc.documentInformation.title = "Alice in Wonderland Test"
            doc.documentInformation.author = "Lewis Carroll"
            doc.save(pdf)
        }

        val book = PdfParser.parse(ByteArrayInputStream(pdf.toByteArray()), "test.pdf")

        assertEquals("Alice in Wonderland Test", book.title)
        assertEquals("Lewis Carroll", book.author)
        assertTrue(book.text.contains("CHAPTER I"))
    }
}
