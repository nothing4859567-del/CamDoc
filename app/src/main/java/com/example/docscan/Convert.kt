package com.example.docscan

import android.content.Context
import android.graphics.*
import android.graphics.pdf.*
import android.os.ParcelFileDescriptor
import android.text.*
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.util.zip.*

fun pages(pdf: File, block: (Int, Bitmap) -> Unit) {
    ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { r ->
            for (n in 0 until r.pageCount) r.openPage(n).use { p ->
                val b = Bitmap.createBitmap(1800, 1800 * p.height / p.width, Bitmap.Config.ARGB_8888)
                b.eraseColor(Color.WHITE)
                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                Progress.set(n, r.pageCount)
                block(n, b)
                Progress.set(n + 1, r.pageCount)
                b.recycle()
            }
        }
    }
}

fun ocr(c: Context, feed: ((Bitmap) -> Unit) -> Unit): String {
    val base = File(c.filesDir, "tess")
    val data = File(base, "tessdata").apply { mkdirs() }
    for (name in listOf("ben.traineddata", "eng.traineddata")) {
        val out = File(data, name)
        if (!out.exists()) {
            val tmp = File(data, "$name.tmp")
            c.assets.open("tessdata/$name").use { i -> tmp.outputStream().use { i.copyTo(it) } }
            tmp.renameTo(out)
        }
    }
    val api = TessBaseAPI()
    check(api.init(base.absolutePath, "ben+eng"))
    val text = StringBuilder()
    try { feed { api.setImage(it); text.appendLine(api.utF8Text) } }
    finally { api.recycle() }
    return text.toString().trim()
}

fun docx(text: String, out: File) {
    fun esc(s: String) = s.filter { it == '\t' || it >= ' ' }
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    val body = text.lines().joinToString("") {
        "<w:p><w:r><w:t xml:space=\"preserve\">${esc(it)}</w:t></w:r></w:p>" }
    val pkg = "http://schemas.openxmlformats.org/package/2006"
    val files = mapOf(
        "[Content_Types].xml" to "<Types xmlns=\"$pkg/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>",
        "_rels/.rels" to "<Relationships xmlns=\"$pkg/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>",
        "word/document.xml" to "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>$body</w:body></w:document>")
    ZipOutputStream(out.outputStream()).use { z ->
        files.forEach { (n, x) -> z.putNextEntry(ZipEntry(n)); z.write(x.toByteArray()) }
    }
}

fun officeText(file: File): String = ZipFile(file).use { z ->
    val parts = z.entries().asSequence()
        .filter { it.name == "word/document.xml" || it.name.matches(Regex("ppt/slides/slide\\d+\\.xml")) }
        .sortedBy { it.name.filter(Char::isDigit).toIntOrNull() ?: 0 }.toList()
    check(parts.isNotEmpty())
    parts.joinToString("\n\n") { e ->
        z.getInputStream(e).bufferedReader().readText()
            .replace(Regex("</w:p>|</a:p>|<w:br/>"), "\n").replace("<w:tab/>", "\t")
            .replace(Regex("<[^>]+>"), "")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&apos;", "'").replace("&amp;", "&")
    }
}

fun textPdf(text: String, out: File) {
    val paint = TextPaint().apply { textSize = 12f; isAntiAlias = true }
    val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, 515).build()
    val doc = PdfDocument()
    var line = 0
    var number = 1
    do {
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, number++).create())
        var y = 52f
        while (line < layout.lineCount && y < 802f) {
            page.canvas.drawText(text.substring(layout.getLineStart(line), layout.getLineEnd(line)).trimEnd(), 40f, y, paint)
            y += 18f; line++
        }
        doc.finishPage(page)
    } while (line < layout.lineCount)
    out.outputStream().use { doc.writeTo(it) }
    doc.close()
}

fun sharpen(src: Bitmap): Bitmap {
    val w = src.width
    val h = src.height
    val small = Bitmap.createScaledBitmap(src, maxOf(1, w / 3), maxOf(1, h / 3), true)
    val soft = Bitmap.createScaledBitmap(small, w, h, true)
    val a = IntArray(w * h).also { src.getPixels(it, 0, w, 0, 0, w, h) }
    val b = IntArray(w * h).also { soft.getPixels(it, 0, w, 0, 0, w, h) }
    for (i in a.indices) {
        fun ch(s: Int): Int {
            val v = (a[i] shr s) and 255
            return (v + 1.2f * (v - ((b[i] shr s) and 255))).toInt().coerceIn(0, 255)
        }
        a[i] = Color.rgb(ch(16), ch(8), ch(0))
    }
    return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888)
}
