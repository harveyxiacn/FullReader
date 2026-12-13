package com.fullreader.app.data.format

import com.fullreader.app.data.books.BookChapter

/** Keep chapter boundaries identical for desktop PDFBox and pdfbox-android. */
fun pdfContent(fileName: String, title: String?, author: String?, subject: String?, raw: String): ParsedBook {
    val text = raw.replace("\r\n", "\n").replace('\r', '\n')
    return ParsedBook(
        title = title?.takeIf { it.isNotBlank() } ?: fileName.removeSuffix(".pdf"),
        author = author.orEmpty(),
        language = "zh-CN",
        description = subject.orEmpty(),
        text = text,
        chapters = Chapterizer.chapterize(text).ifEmpty { listOf(BookChapter(0, "正文", 0L, text.length)) },
        formatName = "PDF",
    )
}
