package com.example.docscan

import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.documentscanner.*
import java.io.File
import kotlin.concurrent.thread

class ModeActivity : ComponentActivity() {
    private var tool = ""
    private var busy by mutableStateOf(false)
    private var version by mutableStateOf(0)
    private var suggestion by mutableStateOf<Pair<File, String>?>(null)
    private val docs by lazy { File(filesDir, "docs").apply { mkdirs() } }

    private val scanned = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val list = GmsDocumentScanningResult.fromActivityResultIntent(r.data)?.pages?.map { it.imageUri }
        if (list.isNullOrEmpty()) finish() else build(list)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun scan() {
        val options = GmsDocumentScannerOptions.Builder().setGalleryImportAllowed(true)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
        if (tool == "ID both sides") options.setPageLimit(2)
        GmsDocumentScanning.getClient(options.build()).getStartScanIntent(this)
            .addOnSuccessListener { scanned.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener { toast("Could not start the scanner") }
    }

    private fun load(u: Uri): Bitmap {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(u)!!.use { BitmapFactory.decodeStream(it, null, o) }
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / sample > 2400) sample *= 2
        return contentResolver.openInputStream(u)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })!!
        }
    }

    private fun clean(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val tiny = Bitmap.createScaledBitmap(src, maxOf(1, w / 40), maxOf(1, h / 40), true)
        val back = Bitmap.createScaledBitmap(tiny, w, h, true)
        val a = IntArray(w * h).also { src.getPixels(it, 0, w, 0, 0, w, h) }
        val b = IntArray(w * h).also { back.getPixels(it, 0, w, 0, 0, w, h) }
        for (i in a.indices) {
            fun ch(s: Int): Int {
                val flat = ((a[i] shr s) and 255) * 255 / maxOf(1, (b[i] shr s) and 255)
                return (255 - (255 - minOf(flat, 255)) * 1.6f).toInt().coerceIn(0, 255)
            }
            a[i] = Color.rgb(ch(16), ch(8), ch(0))
        }
        return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun build(list: List<Uri>) {
        busy = true
        thread {
            val r = runCatching {
                val doc = PdfDocument()
                val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                var number = 1
                fun add(b: Bitmap) {
                    val h = 595 * b.height / b.width
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(595, h, number++).create())
                    page.canvas.drawBitmap(b, null, RectF(0f, 0f, 595f, h.toFloat()), paint)
                    doc.finishPage(page)
                }
                when (tool) {
                    "ID both sides" -> {
                        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
                        list.take(2).forEachIndexed { n, u ->
                            val b = load(u)
                            val s = minOf(300f / b.width, 300f / b.height)
                            val w = b.width * s
                            val h = b.height * s
                            val top = 60f + n * 360
                            page.canvas.drawBitmap(b, null, RectF((595 - w) / 2, top, (595 + w) / 2, top + h), paint)
                        }
                        doc.finishPage(page)
                    }
                    "Book" -> list.forEach { u ->
                        val b = load(u)
                        if (b.width > b.height) {
                            val half = b.width / 2
                            add(Bitmap.createBitmap(b, 0, 0, half, b.height))
                            add(Bitmap.createBitmap(b, half, 0, b.width - half, b.height))
                        } else add(b)
                    }
                    else -> list.forEach { add(clean(load(it))) }
                }
                File(docs, "${tool.substringBefore(' ')}_${stamp()}.pdf").outputStream().use { doc.writeTo(it) }
                doc.close()
            }
            runOnUiThread {
                busy = false
                r.onSuccess { toast("Saved to Files"); finish() }
                    .onFailure { toast("Failed: ${it.message}") }
            }
        }
    }

    private fun suggest(f: File) {
        busy = true
        thread {
            val r = runCatching {
                val text = ocr(this) { read ->
                    ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                        PdfRenderer(fd).use { pdf -> pdf.openPage(0).use { p ->
                            val b = Bitmap.createBitmap(1600, 1600 * p.height / p.width, Bitmap.Config.ARGB_8888)
                            b.eraseColor(Color.WHITE)
                            p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            read(b)
                        } }
                    }
                }
                text.lines().map { it.replace(Regex("[\\\\/:*?\"<>|.]"), " ").trim() }
                    .firstOrNull { line -> line.count { it.isLetter() } >= 4 }?.take(40)?.trim()
                    ?: error("No suitable text for a name")
            }
            runOnUiThread {
                busy = false
                r.onSuccess { suggestion = f to it }.onFailure { toast("Failed: ${it.message}") }
            }
        }
    }

    private fun rename(f: File, name: String) {
        val target = File(f.parentFile, "$name.pdf")
        if (name.isEmpty() || '/' in name || target.exists() || !f.renameTo(target)) toast("This name cannot be used")
        else {
            File(filesDir, "text/${f.nameWithoutExtension}.txt").renameTo(File(filesDir, "text/$name.txt"))
            version++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tool = intent.getStringExtra("tool") ?: "Book"
        if (tool == "ID both sides") {
            startActivity(android.content.Intent(this, SmartCamActivity::class.java).putExtra("id", true))
            finish()
            return
        }
        if (tool != "Auto name" && savedInstanceState == null) scan()
        setContent {
            CamTheme {
                CamSurface(tool) {
                    if (tool == "Auto name") {
                        val files = remember(version) {
                            docs.walk().filter { it.isFile && it.extension == "pdf" }.toList()
                                .sortedByDescending { it.lastModified() }
                        }
                        LazyColumn(Modifier.padding(16.dp).navigationBarsPadding(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(files, key = { it.path }) { f ->
                                CamCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(f.nameWithoutExtension)
                                        TextButton({ suggest(f) }, enabled = !busy) { Text("Suggest name") }
                                    }
                                }
                            }
                        }
                    } else Column(Modifier.padding(16.dp)) {
                        if (!busy) Button({ scan() }) { Text("Scan") }
                    }
                    suggestion?.let { (f, first) ->
                        var name by remember(f) { mutableStateOf(first) }
                        AlertDialog(onDismissRequest = { suggestion = null },
                            title = { Text("New name") },
                            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
                            confirmButton = { TextButton({ rename(f, name.trim()); suggestion = null }) {
                                Text("Rename") } })
                    }
                    if (busy) Busy()
                }
            }
        }
    }
}
