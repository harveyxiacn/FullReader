package com.fullreader.app.data.books

import org.json.JSONObject

enum class BookFormat(val extension: String) {
    TXT("txt"),
    EPUB("epub"),
    MOBI("mobi"),
    PDF("pdf"),
    AZW3("azw3"),
    UNKNOWN("");

    companion object {
        fun fromFileName(name: String): BookFormat {
            val ext = name.substringAfterLast('.', "").lowercase()
            return when (ext) {
                "txt", "text" -> TXT
                "epub" -> EPUB
                "mobi", "prc", "azw" -> MOBI
                "azw3" -> AZW3
                "pdf" -> PDF
                else -> UNKNOWN
            }
        }
    }
}

data class Book(
    val id: String,
    val title: String,
    val author: String,
    val format: BookFormat,
    val fileName: String,
    val sourcePath: String,          // content:// uri or absolute path used to open the book
    val sizeBytes: Long,
    val chapterCount: Int,
    val description: String = "",
    val language: String = "zh-CN",
    val isSample: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("author", author)
        .put("format", format.name)
        .put("fileName", fileName)
        .put("sourcePath", sourcePath)
        .put("sizeBytes", sizeBytes)
        .put("chapterCount", chapterCount)
        .put("description", description)
        .put("language", language)
        .put("isSample", isSample)
        .put("addedAt", addedAt)

    companion object {
        fun fromJson(obj: JSONObject): Book = Book(
            id = obj.getString("id"),
            title = obj.getString("title"),
            author = obj.optString("author", "佚名"),
            format = runCatching { BookFormat.valueOf(obj.getString("format")) }
                .getOrDefault(BookFormat.UNKNOWN),
            fileName = obj.optString("fileName", ""),
            sourcePath = obj.optString("sourcePath", ""),
            sizeBytes = obj.optLong("sizeBytes", 0L),
            chapterCount = obj.optInt("chapterCount", 0),
            description = obj.optString("description", ""),
            language = obj.optString("language", "zh-CN"),
            isSample = obj.optBoolean("isSample", false),
            addedAt = obj.optLong("addedAt", System.currentTimeMillis()),
        )
    }
}

data class BookChapter(
    val index: Int,
    val title: String,
    val charOffset: Long,   // offset into the full plain-text stream
    val charLength: Int,    // number of chars in this chapter
)

data class ReadingProgress(
    val bookId: String,
    val chapterIndex: Int,
    val charOffset: Long,   // offset within the chapter
    val updatedAt: Long,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("bookId", bookId)
        .put("chapterIndex", chapterIndex)
        .put("charOffset", charOffset)
        .put("updatedAt", updatedAt)

    companion object {
        fun fromJson(obj: JSONObject): ReadingProgress = ReadingProgress(
            bookId = obj.getString("bookId"),
            chapterIndex = obj.optInt("chapterIndex", 0),
            charOffset = obj.optLong("charOffset", 0L),
            updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
        )
    }
}

data class Bookmark(
    val id: String,
    val bookId: String,
    val chapterIndex: Int,
    val charOffset: Long,
    val excerpt: String,
    val createdAt: Long,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("bookId", bookId)
        .put("chapterIndex", chapterIndex)
        .put("charOffset", charOffset)
        .put("excerpt", excerpt)
        .put("createdAt", createdAt)

    companion object {
        fun fromJson(obj: JSONObject): Bookmark = Bookmark(
            id = obj.getString("id"),
            bookId = obj.getString("bookId"),
            chapterIndex = obj.optInt("chapterIndex", 0),
            charOffset = obj.optLong("charOffset", 0L),
            excerpt = obj.optString("excerpt", ""),
            createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
        )
    }
}
