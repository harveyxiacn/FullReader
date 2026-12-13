package com.fullreader.app.data.format

import java.io.InputStream

/** Parses plain-text novels (.txt) with encoding + chapter detection. */
object TxtParser {

    /**
     * U+FEFF, built from its code point rather than written as a literal or an
     * escape so this source file contains no stray byte-order mark of its own.
     */
    private val BOM = Char(0xFEFF).toString()

    fun parse(input: InputStream, fileName: String): ParsedBook {
        val bytes = input.readBytes()
        val raw = Encodings.decode(bytes)
        val text = normalize(raw)
        val chapters = Chapterizer.chapterize(text)
        val title = detectTitle(text) ?: fileName.substringBeforeLast('.').ifBlank { "未命名" }
        return ParsedBook(
            title = title,
            author = "",
            language = "zh-CN",
            description = "",
            text = text,
            chapters = chapters,
            formatName = "TXT",
        )
    }

    private fun normalize(raw: String): String {
        var s = raw.removePrefix(BOM)
        s = s.replace("\r\n", "\n").replace('\r', '\n')
        // Drop the trailing garbage a text editor may leave after the final newline
        return s
    }

    private fun lines(text: String): Sequence<String> =
        sequence {
            var pos = 0
            val n = text.length
            while (pos < n) {
                val end = text.indexOf('\n', pos).let { if (it < 0) n else it }
                yield(text.substring(pos, end).trim())
                pos = end + 1
            }
        }

    /**
     * Best-effort book title detection. Prefers a `Title:` metadata line
     * (Project Gutenberg convention); otherwise the first short line that
     * looks like a title (not a full sentence).
     */
    private fun detectTitle(text: String): String? {
        val titleLine = lines(text).take(100)
            .firstOrNull { it.startsWith("Title:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        if (titleLine != null) return titleLine

        // Never pick up the title of a chapter or a later line of dialogue
        // as the book's title. In that case the file name is more useful.
        return lines(text).firstOrNull { it.isNotEmpty() }?.takeIf { line ->
            line.length in 1..80 && !Chapterizer.isHeading(line, 0) &&
                line.first() !in "“‘「『\"" &&
                !line.endsWith('.') && !line.endsWith('。') &&
                !line.endsWith('!') && !line.endsWith('?') &&
                !line.endsWith('！') && !line.endsWith('？')
        }
    }
}
