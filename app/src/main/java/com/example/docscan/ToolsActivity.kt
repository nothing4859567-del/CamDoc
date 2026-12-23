package com.example.docscan

import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.*
import java.util.zip.*
import kotlin.concurrent.thread

class ToolsActivity : ComponentActivity() {
    private var busy by mutableStateOf(false)
    private var useScan by mutableStateOf(false)
    private var tool = ""
    private var result: File? = null

    private val pick = registerForActivityResult(GalleryPick()) {
        if (it.isNotEmpty()) run(it)
    }
    private val save = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) try {
            contentResolver.openOutputStream(uri)!!.use { o -> result!!.inputStream().use { it.copyTo(o) } }
            toast("Save hoyeche")
        } catch (e: Exception) { toast("Save hoy ni") }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun image(u: Uri): Bitmap {
        val b = if (Build.VERSION.SDK_INT >= 28)
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, u)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val s = info.size
                val m = maxOf(s.width, s.height)
                if (m > 2500) d.setTargetSize(s.width * 2500 / m, s.height * 2500 / m)
            }
        else contentResolver.openInputStream(u)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 })!!
        }
        val white = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        Canvas(white).apply { drawColor(Color.WHITE); drawBitmap(b, 0f, 0f, null) }
        return white
    }

    private fun bytes(b: Bitmap, f: Bitmap.CompressFormat) =
        ByteArrayOutputStream().also { b.compress(f, 92, it) }.toByteArray()

    private fun convert(uris: List<Uri>): File {
        val dir = File(cacheDir, "out").apply { deleteRecursively(); mkdirs() }
        val input = File(cacheDir, "input")
        fun load() = contentResolver.openInputStream(uris[0])!!.use { i -> input.outputStream().use { i.copyTo(it) } }
        fun out(ext: String) = File(dir, "CamDoc_${System.currentTimeMillis()}.$ext")
        fun words(text: String) = if (tool.endsWith("Word")) out("docx").also { docx(text, it) }
            else out("txt").also { it.writeText(text) }
        return when {
            tool == "Image → PDF" -> out("pdf").also { file ->
                val doc = PdfDocument()
                uris.forEachIndexed { n, u ->
                    val b = image(u)
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(b.width, b.height, n + 1).create())
                    page.canvas.drawBitmap(b, 0f, 0f, null)
                    doc.finishPage(page)
                }
                file.outputStream().use { doc.writeTo(it) }
                doc.close()
            }
            tool == "Blur repair" -> out("jpg").also {
                it.writeBytes(bytes(sharpen(image(uris[0])), Bitmap.CompressFormat.JPEG))
            }
            tool.startsWith("Image → T") || tool.startsWith("Image → W") && !tool.endsWith("WEBP") ->
                words(ocr(this) { read -> uris.forEach { read(image(it)) } })
            tool.startsWith("Image") -> {
                val (ext, format) = when (tool.substringAfter("→ ")) {
                    "PNG" -> "png" to Bitmap.CompressFormat.PNG
                    "WEBP" -> "webp" to Bitmap.CompressFormat.WEBP
                    else -> "jpg" to Bitmap.CompressFormat.JPEG
                }
                if (uris.size == 1) out(ext).also { it.writeBytes(bytes(image(uris[0]), format)) }
                else out("zip").also { file -> ZipOutputStream(file.outputStream()).use { z ->
                    uris.forEachIndexed { n, u ->
                        z.putNextEntry(ZipEntry("image_${n + 1}.$ext")); z.write(bytes(image(u), format))
                    }
                } }
            }
            else -> {
                if (uris.isEmpty()) {
                    val last = File(filesDir, "docs").walk().filter { it.extension == "pdf" }
                        .maxByOrNull { it.lastModified() } ?: error("Kono scan nei")
                    last.copyTo(input, true)
                } else load()
                when (tool) {
                    "PDF → JPG" -> out("zip").also { file -> ZipOutputStream(file.outputStream()).use { z ->
                        pages(input) { n, b ->
                            z.putNextEntry(ZipEntry("page_${n + 1}.jpg")); z.write(bytes(b, Bitmap.CompressFormat.JPEG))
                        }
                    } }
                    "Word/PPT → PDF" -> out("pdf").also { textPdf(officeText(input), it) }
                    else -> words(ocr(this) { read -> pages(input) { _, b -> read(b) } })
                }
            }
        }
    }

    private fun run(uris: List<Uri>) {
        busy = true
        thread {
            val r = runCatching { convert(uris) }
            runOnUiThread {
                busy = false
                r.onSuccess { deliver(it) }
                    .onFailure { toast("Convert hoy ni: ${it.message}") }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val direct = intent.getStringExtra("tool")
        if (savedInstanceState == null && direct != null && !intent.hasExtra("uris")) {
            tool = direct
            val office = "application/vnd.openxmlformats-officedocument."
            pick.launch(if (direct.startsWith("PDF")) arrayOf("application/pdf")
                else if (direct.startsWith("Word")) arrayOf(office + "wordprocessingml.document", office + "presentationml.presentation")
                else arrayOf("image/*"))
        }
        if (savedInstanceState == null) intent.getParcelableArrayListExtra<Uri>("uris")?.let { tool = intent.getStringExtra("tool")!!; run(it) }
        val tools = intent.getStringExtra("tool")?.let { listOf(it) } ?: listOf("Image → PDF", "Image → JPG", "Image → PNG", "Image → WEBP", "Image → Text",
            "Image → Word", "Blur repair", "PDF → JPG", "PDF → Text", "PDF → Word", "Word/PPT → PDF")
        val office = "application/vnd.openxmlformats-officedocument."
        setContent {
            MaterialTheme(colorScheme = camColors) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        Text("Tools 2.0-test", style = MaterialTheme.typography.headlineSmall)
                        Row { Checkbox(useScan, { useScan = it }); Text("PDF tool e shesh scan nao", Modifier.padding(top = 12.dp)) }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        tools.forEach { name ->
                            Button({
                                tool = name
                                if (name.startsWith("PDF") && useScan) run(emptyList())
                                else pick.launch(when {
                                    name.startsWith("PDF") -> arrayOf("application/pdf")
                                    name.startsWith("Word") -> arrayOf(office + "wordprocessingml.document",
                                        office + "presentationml.presentation")
                                    else -> arrayOf("image/*")
                                })
                            }, Modifier.fillMaxWidth(), enabled = !busy) { Text(name) }
                        }
                    }
                }
            }
        }
    }
}
