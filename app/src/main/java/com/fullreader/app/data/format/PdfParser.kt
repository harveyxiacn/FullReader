package com.fullreader.app.data.format

import com.fullreader.app.data.books.BookChapter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.InputStream

/**
 * PDF parser built on pdfbox-android. Extracts plain text + document metadata.
 *
 * The [extractor] seam exists so JVM unit tests can verify the metadata /
 * chapter wiring without an Android context (pdfbox-android's font resource
 * loader is Android-only). On-device, [PdfBoxExtractor] is used.
 */
object PdfParser {

    fun interface Extractor {
        fun extract(input: InputStream): Extracted
    }

    data class Extracted(
        val title: String?,
        val author: String?,
        val subject: String?,
        val text: String,
    )

    /** Real implementation backed by pdfbox-android. */
    class PdfBoxExtractor : Extractor {
        override fun extract(input: InputStream): Extracted {
            PDDocument.load(input.buffered()).use { doc ->
                val info = doc.documentInformation
                val text = PDFTextStripper().getText(doc)
                return Extracted(
                    title = info.title,
                    author = info.author,
                    subject = info.subject,
                    text = text,
                )
            }
        }
    }

    @Volatile
    var extractor: Extractor = PdfBoxExtractor()

    fun parse(input: InputStream, fileName: String): ParsedBook {
        val e = extractor.extract(input)
        val title = e.title?.takeIf { it.isNotBlank() } ?: fileName.removeSuffix(".pdf")
        val text = e.text.replace("\r\n", "\n").replace('\r', '\n')

        val chapters = Chapterizer.chapterize(text)
        val chapterList = if (chapters.isEmpty()) {
            listOf(BookChapter(0, "正文", 0L, text.length))
        } else chapters

        return ParsedBook(
            title = title,
            author = e.author.orEmpty(),
            language = "zh-CN",
            description = e.subject.orEmpty(),
            text = text,
            chapters = chapterList,
            formatName = "PDF",
        )
    }
}
