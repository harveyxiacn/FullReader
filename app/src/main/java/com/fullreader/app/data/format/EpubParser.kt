package com.fullreader.app.data.format

import com.fullreader.app.data.books.BookChapter
import nl.siegmann.epublib.epub.EpubReader
import org.jsoup.Jsoup
import java.io.InputStream

/**
 * EPUB parser built on epublib (metadata + spine) + jsoup (HTML → plain text).
 * Each spine resource becomes one chapter.
 */
object EpubParser {

    fun parse(input: InputStream, fileName: String): ParsedBook {
        val epub = EpubReader().readEpub(input.buffered())
        val title = epub.title?.takeIf { it.isNotBlank() } ?: fileName.removeSuffix(".epub")
        val author = epub.metadata.authors.joinToString("、") {
            listOfNotNull(it.firstname, it.lastname).joinToString(" ").trim()
        }
        val description = epub.metadata.descriptions.firstOrNull().orEmpty()
        val language = epub.metadata.language?.takeIf { it.isNotBlank() } ?: "zh-CN"

        val sb = StringBuilder()
        val chapters = ArrayList<BookChapter>()
        val refs = epub.spine.spineReferences

        refs.forEachIndexed { i, ref ->
            runCatching {
                val html = String(ref.resource.data, Charsets.UTF_8)
                val (text, heading) = htmlToText(html)
                if (text.isNotBlank()) {
                    // The chapter's charLength must include the separator newline
                    // appended below, or offset+length won't account for it.
                    val needsNewline = !text.endsWith("\n")
                    val title2 = heading ?: "第 ${i + 1} 节"
                    // A spine can include empty navigation, cover or title resources.
                    // Chapter indices address the emitted text stream, so they must
                    // remain dense even when an earlier spine resource is skipped.
                    chapters.add(BookChapter(chapters.size, title2, sb.length.toLong(), text.length + if (needsNewline) 1 else 0))
                    sb.append(text)
                    if (needsNewline) sb.append('\n')
                }
            }
        }

        if (chapters.isEmpty()) {
            chapters.add(BookChapter(0, "正文", 0L, sb.length))
        }

        return ParsedBook(
            title = title,
            author = author,
            language = language,
            description = description,
            text = sb.toString(),
            chapters = chapters,
            coverBytes = epub.coverImage?.data,
            formatName = "EPUB",
        )
    }

    private fun htmlToText(html: String): Pair<String, String?> {
        val doc = Jsoup.parse(html)
        doc.select("script,style,head,noscript").remove()

        // First heading = chapter title candidate
        var heading: String? = null
        for (tag in listOf("h1", "h2", "h3", "h4")) {
            val h = doc.selectFirst(tag)?.text()?.trim()
            if (!h.isNullOrBlank()) { heading = h; break }
        }

        val sb = StringBuilder()
        val body = doc.body() ?: return "" to heading
        MobiParser.HtmlWalker.walk(body, sb)
        return clean(sb.toString()) to heading
    }

    /** Remove single spaces inserted by HTML parsing between CJK characters. */
    private fun clean(text: String): String =
        text.replace(Regex("([\\u4e00-\\u9fff\\u3000-\\u303f])\\s([\\u4e00-\\u9fff\\u3000-\\u303f])"), "$1$2")
}
