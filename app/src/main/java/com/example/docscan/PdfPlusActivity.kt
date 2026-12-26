package com.example.docscan

import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.*
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.concurrent.thread
import org.w3c.dom.Element

class PdfPlusActivity : ComponentActivity() {
    private var tool = ""
    private var busy by mutableStateOf(false)
    private var from by mutableStateOf("en")
    private var to by mutableStateOf("bn")
    private var margin by mutableStateOf(5f)
    private var web: WebView? = null

    private val pick = registerForActivityResult(GalleryPick()) { if (it.isNotEmpty()) work(it) }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun copy(u: Uri, name: String) = File(cacheDir, name).also { f ->
        contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
    }

    private fun Element.all(tag: String): List<Element> {
        val list = getElementsByTagName(tag)
        return (0 until list.length).map { list.item(it) as Element }
    }

    private fun excel(input: File): File = ZipFile(input).use { z ->
        fun xml(name: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(z.getInputStream(z.getEntry(name))).documentElement
        val shared = if (z.getEntry("xl/sharedStrings.xml") == null) emptyList()
            else xml("xl/sharedStrings.xml").all("si").map { it.textContent }
        val doc = PdfDocument()
        var number = 1
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f }
        val line = Paint().apply { style = Paint.Style.STROKE; color = Color.LTGRAY }
        z.entries().asSequence().map { it.name }.filter { it.matches(Regex("xl/worksheets/sheet\\d+\\.xml")) }
            .sortedBy { it.filter(Char::isDigit).toInt() }.toList().forEach { name ->
                val rows = xml(name).all("row").map { row ->
                    row.all("c").associate { c ->
                        val column = c.getAttribute("r").takeWhile { it.isLetter() }
                            .fold(0) { n, ch -> n * 26 + (ch - 'A' + 1) } - 1
                        val raw = c.all("v").firstOrNull()?.textContent ?: c.all("is").firstOrNull()?.textContent ?: ""
                        column to if (c.getAttribute("t") == "s") shared[raw.toInt()] else raw
                    }
                }
                val columns = (rows.flatMap { it.keys }.maxOrNull() ?: -1) + 1
                (0 until columns).chunked(8).forEach { group ->
                    rows.chunked(30).forEach { part ->
                        val page = doc.startPage(PdfDocument.PageInfo.Builder(842, 595, number++).create())
                        part.forEachIndexed { r, row ->
                            group.forEachIndexed { i, c ->
                                val x = 21f + i * 100
                                val y = 20f + r * 18
                                page.canvas.drawRect(x, y, x + 100, y + 18, line)
                                val value = row[c].orEmpty().replace('\n', ' ')
                                page.canvas.drawText(value, 0, text.breakText(value, true, 94f, null), x + 3, y + 12, text)
                            }
                        }
                        doc.finishPage(page)
                    }
                }
            }
        check(number > 1) { "The sheet is empty" }
        File(cacheDir, "excel.pdf").also { f -> f.outputStream().use { doc.writeTo(it) }; doc.close() }
    }

    private fun render(r: PdfRenderer, n: Int): Bitmap {
        val b = Bitmap.createBitmap(800, 1130, Bitmap.Config.ARGB_8888)
        b.eraseColor(Color.WHITE)
        if (n < r.pageCount) r.openPage(n).use { p ->
            val s = minOf(800f / p.width, 1130f / p.height)
            p.render(b, null, Matrix().apply { setScale(s, s) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
        return b
    }

    private fun compare(first: File, second: File): File {
        fun open(f: File) = PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY))
        val doc = PdfDocument()
        var changed = 0
        open(first).use { a -> open(second).use { b ->
            for (n in 0 until maxOf(a.pageCount, b.pageCount)) {
                val one = render(a, n)
                val two = render(b, n)
                val x = IntArray(800 * 1130).also { one.getPixels(it, 0, 800, 0, 0, 800, 1130) }
                val y = IntArray(800 * 1130).also { two.getPixels(it, 0, 800, 0, 0, 800, 1130) }
                var different = false
                for (i in x.indices) if (x[i] != y[i]) { x[i] = Color.RED; different = true }
                if (different) changed++
                one.setPixels(x, 0, 800, 0, 0, 800, 1130)
                val page = doc.startPage(PdfDocument.PageInfo.Builder(800, 1130, n + 1).create())
                page.canvas.drawBitmap(one, 0f, 0f, null)
                doc.finishPage(page)
            }
        } }
        runOnUiThread { toast("$changed page(s) differ") }
        return File(cacheDir, "compare.pdf").also { f -> f.outputStream().use { doc.writeTo(it) }; doc.close() }
    }

    private fun texts(input: File, scan: Boolean): List<String> {
        if (!scan) {
            val found = PDDocument.load(input).use { doc ->
                (1..doc.numberOfPages).map { n ->
                    PDFTextStripper().apply { startPage = n; endPage = n }.getText(doc).trim()
                }
            }
            if (found.any { it.isNotEmpty() }) return found
        }
        val list = mutableListOf<String>()
        pages(input) { _, b -> list.add(ocr(this) { read -> read(b) }) }
        return list
    }

    private fun translate(input: File): File {
        require(from != to) { "Choose two different languages" }
        val client = Translation.getClient(
            TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build())
        try {
            Tasks.await(client.downloadModelIfNeeded())
            val result = texts(input, from == "bn").joinToString("\n\n") { page ->
                page.split(Regex("\n\\s*\n")).filter { it.isNotBlank() }
                    .joinToString("\n\n") { Tasks.await(client.translate(it.replace('\n', ' '))) }
            }
            check(result.isNotBlank()) { "No text found" }
            return File(cacheDir, "translated.pdf").also { textPdf(result, it) }
        } finally { client.close() }
    }

    private fun repair(input: File): File {
        val out = File(cacheDir, "repaired.pdf")
        runCatching { PDDocument.load(input).use { it.save(out) } }.onFailure {
            val doc = PdfDocument()
            pages(input) { n, b ->
                val h = 595 * b.height / b.width
                val page = doc.startPage(PdfDocument.PageInfo.Builder(595, h, n + 1).create())
                page.canvas.drawBitmap(b, null, Rect(0, 0, 595, h), Paint(Paint.FILTER_BITMAP_FLAG))
                doc.finishPage(page)
            }
            out.outputStream().use { doc.writeTo(it) }
            doc.close()
        }
        return out
    }

    private fun crop(input: File): File {
        val out = File(cacheDir, "cropped.pdf")
        PDDocument.load(input).use { doc ->
            doc.pages.forEach { p ->
                val b = p.cropBox
                val x = b.width * margin / 100
                val y = b.height * margin / 100
                p.cropBox = PDRectangle(b.lowerLeftX + x, b.lowerLeftY + y, b.width - 2 * x, b.height - 2 * y)
            }
            doc.save(out)
        }
        return out
    }

    private fun work(uris: List<Uri>) {
        busy = true
        thread {
            val r = runCatching {
                val input = copy(uris[0], "plus_a")
                when (tool) {
                    "Excel to PDF" -> excel(input)
                    "Repair PDF" -> repair(input)
                    "Crop PDF" -> crop(input)
                    "Compare PDF" -> {
                        require(uris.size == 2) { "Select exactly 2 PDFs" }
                        compare(input, copy(uris[1], "plus_b"))
                    }
                    "Translate PDF" -> translate(input)
                    else -> File(cacheDir, "text.md").also { f ->
                        f.writeText(texts(input, false).mapIndexed { n, t -> "## Page ${n + 1}\n\n$t" }.joinToString("\n\n"))
                    }
                }
            }
            runOnUiThread {
                busy = false
                r.onSuccess { deliver(it) }.onFailure { toast("Failed: ${it.message}") }
            }
        }
    }

    private fun website(address: String) {
        if (!address.startsWith("https://")) return toast("Enter a link that starts with https://")
        busy = true
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            webViewClient = object : WebViewClient() {
                private var printed = false
                override fun onPageFinished(view: WebView, url: String) {
                    if (printed) return
                    printed = true
                    busy = false
                    getSystemService(PrintManager::class.java)
                        .print("CamDoc_web", view.createPrintDocumentAdapter("CamDoc_web"), null)
                }
            }
            loadUrl(address)
        }
    }

    private fun choose() = pick.launch(arrayOf(if (tool == "Excel to PDF")
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" else "application/pdf"))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        tool = intent.getStringExtra("tool") ?: "Repair PDF"
        val options = tool in listOf("HTML to PDF", "Crop PDF", "Translate PDF")
        if (!options && savedInstanceState == null) choose()
        setContent {
            MaterialTheme(colorScheme = camColors) {
                CamSurface(tool) {
                    var link by remember { mutableStateOf("https://") }
                    Column(Modifier.padding(20.dp), Arrangement.spacedBy(12.dp)) {
                        if (tool == "HTML to PDF") {
                            OutlinedTextField(link, { link = it }, Modifier.fillMaxWidth(), singleLine = true,
                                label = { Text("Web page link") })
                            Button({ website(link.trim()) }, enabled = !busy) { Text("Convert") }
                        } else {
                            if (tool == "Crop PDF") {
                                Text("Margin to cut: ${margin.toInt()}%")
                                Slider(margin, { margin = it }, valueRange = 1f..25f)
                            }
                            if (tool == "Translate PDF") listOf(true, false).forEach { source ->
                                Text(if (source) "From" else "To")
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("en" to "English", "bn" to "Bengali", "hi" to "Hindi", "ar" to "Arabic")
                                        .forEach { (code, name) ->
                                            FilterChip((if (source) from else to) == code,
                                                { if (source) from = code else to = code }, { Text(name) })
                                        }
                                }
                            }
                            Button({ choose() }, enabled = !busy) { Text("Choose file") }
                        }
                    }
                    if (busy) Busy()
                }
            }
        }
    }
}
