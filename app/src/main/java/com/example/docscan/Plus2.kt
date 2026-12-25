package com.example.docscan

import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.*
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import kotlin.concurrent.thread

class Plus2Activity : ComponentActivity() {
    private var busy by mutableStateOf(false)
    private var note by mutableStateOf("")
    private var tool = ""
    private var tts: TextToSpeech? = null

    private val pick = registerForActivityResult(GalleryPick()) { list ->
        if (list.isEmpty()) finish() else run(list[0])
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun copy(u: Uri) = File(cacheDir, "plus2_in.pdf").also { f ->
        contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
    }

    private fun image(u: Uri): Bitmap {
        if (Build.VERSION.SDK_INT >= 28)
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, u)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val s = info.size
                val m = maxOf(s.width, s.height)
                if (m > 1600) d.setTargetSize(s.width * 1600 / m, s.height * 1600 / m)
            }
        return contentResolver.openInputStream(u)!!.use { BitmapFactory.decodeStream(it)!! }
    }

    private fun write(doc: PdfDocument): File {
        val f = File(cacheDir, "plus2.pdf")
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        return f
    }

    private fun sheet(u: Uri): File {
        val src = image(u)
        val w = 113.4f
        val h = 141.7f
        val cw = minOf(src.width, src.height * 4 / 5)
        val ch = minOf(src.height, src.width * 5 / 4)
        val from = Rect((src.width - cw) / 2, (src.height - ch) / 2, (src.width + cw) / 2, (src.height + ch) / 2)
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        val line = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 0.5f; color = Color.GRAY }
        for (i in 0 until 8) {
            val x = 45f + (i % 4) * (w + 17)
            val y = 45f + (i / 4) * (h + 17)
            val to = RectF(x, y, x + w, y + h)
            page.canvas.drawBitmap(src, from, to, Paint(Paint.FILTER_BITMAP_FLAG))
            page.canvas.drawRect(to, line)
        }
        doc.finishPage(page)
        return write(doc)
    }

    private fun twoUp(u: Uri): File {
        val doc = PdfDocument()
        var page: PdfDocument.Page? = null
        pages(copy(u)) { n, b ->
            if (n % 2 == 0) page = doc.startPage(PdfDocument.PageInfo.Builder(842, 595, n / 2 + 1).create())
            val s = minOf(401f / b.width, 575f / b.height)
            val cx = if (n % 2 == 0) 210.5f else 631.5f
            page!!.canvas.drawBitmap(b, null, RectF(cx - b.width * s / 2, 297.5f - b.height * s / 2,
                cx + b.width * s / 2, 297.5f + b.height * s / 2), Paint(Paint.FILTER_BITMAP_FLAG))
            if (n % 2 == 1) { doc.finishPage(page); page = null }
        }
        page?.let { doc.finishPage(it) }
        return write(doc)
    }

    private fun reverse(u: Uri): File {
        val out = File(cacheDir, "plus2.pdf")
        PDDocument.load(copy(u)).use { src -> PDDocument().use { new ->
            for (i in src.numberOfPages - 1 downTo 0) new.importPage(src.getPage(i))
            new.save(out)
        } }
        return out
    }

    private fun speak(text: String) {
        tts?.shutdown()
        tts = TextToSpeech(this) { status ->
            val t = tts
            val lang = if (text.any { it in '\u0980'..'\u09FF' }) Locale("bn", "BD") else Locale.US
            if (status != TextToSpeech.SUCCESS || t == null || t.setLanguage(lang) < 0)
                toast("No voice for this language on the phone")
            else text.chunked(3500).forEach { t.speak(it, TextToSpeech.QUEUE_ADD, null, "c") }
        }
    }

    private fun clean(): String {
        val seen = mutableSetOf<String>()
        var moved = 0
        File(filesDir, "docs").walk().filter { it.isFile }.toList().sortedBy { it.lastModified() }.forEach { f ->
            val hash = MessageDigest.getInstance("MD5").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
            if (!seen.add(hash)) { trash(this, f); moved++ }
        }
        val freed = cacheDir.walk().filter { it.isFile }.sumOf { it.length() } / 1048576
        cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        return "$moved duplicates moved to Recycle bin\n$freed MB of cache cleared"
    }

    private fun run(u: Uri?) {
        busy = true
        thread {
            val r = runCatching<() -> Unit> {
                when (tool) {
                    "Read aloud" -> {
                        val input = copy(u!!)
                        val text = ocr(this) { read -> pages(input) { _, b -> read(b) } }
                        val next = { note = text; speak(text) }
                        next
                    }
                    "Cleaner" -> { val info = clean(); { note = info } }
                    else -> {
                        val f = when (tool) {
                            "Photo sheet" -> sheet(u!!)
                            "2 page in 1" -> twoUp(u!!)
                            else -> reverse(u!!)
                        }
                        val next = { deliver(f); finish() }
                        next
                    }
                }
            }
            runOnUiThread {
                busy = false
                if (!isDestroyed) r.mapCatching { it() }.onFailure { toast("Failed: ${it.message}") }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        tool = intent.getStringExtra("tool") ?: ""
        if (tool != "Cleaner" && savedInstanceState == null)
            pick.launch(arrayOf(if (tool == "Photo sheet") "image/*" else "application/pdf"))
        setContent {
            MaterialTheme(colorScheme = camColors) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().padding(20.dp)) {
                        Text(tool, style = MaterialTheme.typography.headlineSmall)
                        if (tool == "Cleaner") Button({ run(null) }, enabled = !busy) { Text("Clean") }
                        if (tool == "Read aloud") TextButton({ tts?.stop() }) { Text("Stop") }
                        Text(note, maxLines = 25)
                        if (busy) Busy()
                    }
                }
            }
        }
    }

    override fun onDestroy() { tts?.shutdown(); super.onDestroy() }
}
