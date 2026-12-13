package com.fullreader.studio

import com.fullreader.app.data.format.EpubParser
import com.fullreader.app.data.format.MobiParser
import com.fullreader.app.data.format.ParsedBook
import com.fullreader.app.data.format.TxtParser
import com.fullreader.app.data.format.pdfContent
import com.fullreader.app.tts.studio.StudioScript
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.text.PDFTextStripper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private class EmptyText : IllegalArgumentException("未提取到可朗读的正文。扫描版 PDF 需要先识别文字。")

/** One local subprocess per open book. The editor only receives the table of
 * contents and the chapter the user chooses. No temporary book copy or port. */
internal class StudioReader {
    private var current: ParsedBook? = null

    private fun read(file: File): ParsedBook {
        require(file.isFile && file.canRead()) { "无法访问这本书，请检查文件和访问权限。" }
        val book = file.inputStream().buffered().use { input ->
            when (file.extension.lowercase()) {
                "txt", "text" -> TxtParser.parse(input, file.name)
                "epub" -> EpubParser.parse(input, file.name)
                "mobi", "azw3", "azw", "prc" -> MobiParser().parse(input, file.name)
                "pdf" -> PDDocument.load(input).use { doc ->
                    val info = doc.documentInformation
                    pdfContent(file.name, info.title, info.author, info.subject, PDFTextStripper().getText(doc))
                }
                else -> error("请选择 TXT、EPUB、MOBI 或 PDF 电子书。")
            }
        }
        if (book.text.isBlank() || book.chapters.isEmpty()) throw EmptyText()
        return book
    }

    fun respond(request: JSONObject): JSONObject {
        return when (request.getString("action")) {
            "open" -> {
                val book = read(File(request.getString("path")))
                current = book
                val chapters = JSONArray()
                for (c in book.chapters) {
                    chapters.put(JSONObject().put("title", c.title.take(240)).put("length", c.charLength))
                }
                JSONObject().put("title", book.title.take(240)).put("chapters", chapters)
            }
            "script" -> {
                val book = current ?: error("请先打开电子书。")
                val choices = request.optJSONObject("actors") ?: JSONObject()
                val cast = choices.keySet().asSequence().take(256)
                    .associateWith { choices.getString(it) }
                val script = StudioScript.export(book, request.getInt("chapter"), actors = cast)
                JSONObject().put("script", script)
            }
            else -> error("无法识别的操作")
        }
    }
}

fun main() {
    val session = StudioReader()
    val output = System.out.bufferedWriter(Charsets.UTF_8)
    System.`in`.bufferedReader(Charsets.UTF_8).forEachLine { line ->
        val reply = try {
            session.respond(JSONObject(line))
        } catch (error: Exception) {
            val message = when (error) {
                is org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException -> "PDF 受密码保护，无法读取。"
                is IllegalArgumentException, is IllegalStateException -> error.message?.take(160) ?: "无法读取章节"
                else -> "无法解析这本书。请检查文件格式、加密状态或用手机导出章节脚本。"
            }
            JSONObject().put("error", message).apply {
                if (error is EmptyText) put("code", "NO_TEXT")
            }
        }
        output.write(reply.toString())
        output.newLine()
        output.flush()
    }
}
