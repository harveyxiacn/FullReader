package com.fullreader.app.data.format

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
        return pdfContent(fileName, e.title, e.author, e.subject, e.text)
    }
}
