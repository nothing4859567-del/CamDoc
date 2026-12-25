package com.example.docscan

import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.googlecode.leptonica.android.ReadFile
import com.googlecode.tesseract.android.TessBaseAPI
import com.googlecode.tesseract.android.TessPdfRenderer
import java.io.File
import kotlin.concurrent.thread

class OcrProActivity : ComponentActivity() {
    private var busy by mutableStateOf(false)
    private var text by mutableStateOf<String?>(null)
    private var status by mutableStateOf("")
    private var tool = ""

    private val pick = registerForActivityResult(GalleryPick()) { list ->
        if (list.isEmpty()) finish() else run(list[0])
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun engine(): TessBaseAPI {
        val base = File(filesDir, "tess_pro")
        val data = File(base, "tessdata").apply { mkdirs() }
        listOf("tessbest/ben.traineddata", "tessbest/pdf.ttf", "tessdata/eng.traineddata").forEach { asset ->
            val out = File(data, asset.substringAfter('/'))
            if (!out.exists()) {
                val tmp = File(data, out.name + ".tmp")
                assets.open(asset).use { i -> tmp.outputStream().use { i.copyTo(it) } }
                tmp.renameTo(out)
            }
        }
        val api = TessBaseAPI()
        check(api.init(base.absolutePath, "ben+eng")) { "OCR chalu hoy ni" }
        api.setVariable("user_defined_dpi", "200")
        return api
    }

    private fun copy(u: Uri) = File(cacheDir, "pro_in.pdf").also { f ->
        contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
    }

    private fun searchable(input: File): String {
        val docs = File(filesDir, "docs").apply { mkdirs() }
        val name = "Searchable_${stamp()}"
        val base = File(cacheDir, name)
        val image = File(cacheDir, "pro_page.jpg")
        val words = StringBuilder()
        val api = engine()
        try {
            val renderer = TessPdfRenderer(api, base.path)
            try {
                check(api.beginDocument(renderer, name))
                pages(input) { n, b ->
                    runOnUiThread { status = "Page ${n + 1}" }
                    image.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                    val pix = ReadFile.readFile(image)!!
                    try {
                        check(api.addPageToDocument(pix, image.path, renderer))
                        words.appendLine(api.utF8Text)
                    } finally { pix.recycle() }
                }
                check(api.endDocument(renderer))
            } finally { renderer.recycle() }
        } finally { api.recycle() }
        File(cacheDir, "$name.pdf").copyTo(File(docs, "$name.pdf"))
        File(filesDir, "text").apply { mkdirs() }.resolve("$name.txt").writeText(words.toString())
        return "Files e save hoyeche: $name"
    }

    private fun read(input: File): String {
        val api = engine()
        val words = StringBuilder()
        try {
            pages(input) { n, b ->
                runOnUiThread { status = "Page ${n + 1}" }
                api.setImage(b)
                words.appendLine(api.utF8Text)
            }
        } finally { api.recycle() }
        return words.toString().trim()
    }

    private fun run(uri: Uri) {
        busy = true
        thread {
            val r = runCatching {
                val input = copy(uri)
                if (tool == "Searchable PDF") searchable(input) else read(input)
            }
            runOnUiThread {
                busy = false
                r.onSuccess { if (tool == "Searchable PDF") status = it else { status = ""; text = it } }
                    .onFailure { toast("Hoy ni: ${it.message}") }
            }
        }
    }

    private fun export(type: String) {
        try {
            val f = File(cacheDir, "edited.$type")
            val value = text ?: return
            when (type) {
                "docx" -> docx(value, f)
                "pdf" -> textPdf(value, f)
                else -> f.writeText(value)
            }
            deliver(f)
        } catch (e: Exception) { toast("Hoy ni: ${e.message}") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tool = intent.getStringExtra("tool") ?: "OCR edit"
        if (savedInstanceState == null) pick.launch(arrayOf("application/pdf"))
        setContent {
            MaterialTheme(colorScheme = camColors) {
                CamSurface(tool) {
                    Column(Modifier.padding(16.dp).navigationBarsPadding().imePadding()) {
                        Text(status)
                        text?.let { value ->
                            OutlinedTextField(value, { text = it }, Modifier.weight(1f).fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button({ export("docx") }) { Text("Word") }
                                Button({ export("pdf") }) { Text("PDF") }
                                Button({ export("txt") }) { Text("TXT") }
                            }
                        }
                        if (!busy) TextButton({ pick.launch(arrayOf("application/pdf")) }) { Text("PDF bachun") }
                    }
                    if (busy) Busy()
                }
            }
        }
    }
}
