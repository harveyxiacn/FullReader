package com.fullreader.app.data.format

import java.io.ByteArrayInputStream
import java.io.InputStream

/**
 * Routes an imported file to the correct format parser, by extension first,
 * then by magic bytes so a misnamed file still opens.
 */
object BookParser {

    fun parse(input: InputStream, fileName: String): ParsedBook {
        val bytes = input.readBytes()
        val lower = fileName.lowercase()

        return when {
            lower.endsWith(".txt") -> TxtParser.parse(bytes.inputStream(), fileName)
            lower.endsWith(".epub") -> EpubParser.parse(bytes.inputStream(), fileName)
            lower.endsWith(".mobi") || lower.endsWith(".azw3") || lower.endsWith(".azw") || lower.endsWith(".prc") ->
                MobiParser().parse(bytes.inputStream(), fileName)
            lower.endsWith(".pdf") -> PdfParser.parse(bytes.inputStream(), fileName)
            else -> when (sniff(bytes)) {
                "epub" -> EpubParser.parse(bytes.inputStream(), fileName)
                "mobi" -> MobiParser().parse(bytes.inputStream(), fileName)
                "pdf" -> PdfParser.parse(bytes.inputStream(), fileName)
                else -> TxtParser.parse(bytes.inputStream(), fileName)
            }
        }
    }

    private fun ByteArray.inputStream(): InputStream = ByteArrayInputStream(this)

    private fun sniff(bytes: ByteArray): String? {
        // ZIP container that starts with the EPUB "mimetype" member
        if (bytes.size >= 30 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
            if (asciiAt(bytes, 30, 8) == "mimetype") return "epub"
        }
        // Palm database: type "BOOK" at 0x3C, creator "MOBI" at 0x40
        if (bytes.size >= 0x44 && asciiAt(bytes, 0x3C, 4) == "BOOK" && asciiAt(bytes, 0x40, 4) == "MOBI") {
            return "mobi"
        }
        // "%PDF"
        if (bytes.size >= 4 && asciiAt(bytes, 0, 4) == "%PDF") return "pdf"
        return null
    }

    private fun asciiAt(bytes: ByteArray, offset: Int, length: Int): String =
        if (offset + length <= bytes.size) String(bytes, offset, length, Charsets.US_ASCII) else ""
}
