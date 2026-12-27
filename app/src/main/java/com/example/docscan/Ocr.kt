package com.example.docscan

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

fun ocr(context: Context, pdf: File): String {
    val base = File(context.filesDir, "tess")
    val data = File(base, "tessdata").apply { mkdirs() }
    for (name in listOf("ben.traineddata", "eng.traineddata")) {
        val out = File(data, name)
        if (!out.exists()) {
            val tmp = File(data, "$name.tmp")
            context.assets.open("tessdata/$name").use { i -> tmp.outputStream().use { i.copyTo(it) } }
            tmp.renameTo(out)
        }
    }
    val api = TessBaseAPI()
    check(api.init(base.absolutePath, "ben+eng"))
    val text = StringBuilder()
    try {
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r ->
                for (n in 0 until r.pageCount) r.openPage(n).use { p ->
                    val bmp = Bitmap.createBitmap(1800, 1800 * p.height / p.width, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    Progress.set(n, r.pageCount)
                    api.setImage(bmp)
                    text.appendLine(api.utF8Text)
                    bmp.recycle()
                }
            }
        }
    } finally { api.recycle() }
    return text.toString().trim()
}
