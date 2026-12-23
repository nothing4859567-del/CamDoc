package com.example.docscan

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.net.Uri
import android.os.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.*
import kotlin.concurrent.thread

class ExtraActivity : ComponentActivity() {
    private var tool = ""
    private var busy by mutableStateOf(false)
    private var message by mutableStateOf<String?>(null)
    private var expense by mutableStateOf<String?>(null)
    private val lines = mutableStateListOf<Pair<Offset, Offset>>()
    private var pad = IntSize.Zero
    private var output: File? = null

    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run(uri)
    }
    private val save = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) try {
            contentResolver.openOutputStream(uri)!!.use { o -> output!!.inputStream().use { it.copyTo(o) } }
            toast("Save hoyeche")
        } catch (e: Exception) { toast("Save hoy ni") }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun export(f: File) { output = f; save.launch(f.name) }

    private fun image(u: Uri): Bitmap {
        if (Build.VERSION.SDK_INT >= 28)
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, u)) { d, _, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        return contentResolver.openInputStream(u)!!.use { BitmapFactory.decodeStream(it)!! }
    }

    private fun mrz(text: String): String {
        val rows = text.lines().map { it.replace(" ", "") }.filter { it.length >= 40 && '<' in it }
        require(rows.size >= 2) { "MRZ pora jay ni, porishkar chobi din" }
        val (a, b) = rows.takeLast(2)
        val name = a.drop(5).replace('<', ' ').trim().replace(Regex(" +"), " ")
        return "Name: $name\nPassport: ${b.substring(0, 9).replace("<", "")}\n" +
            "Nationality: ${b.substring(10, 13)}\nBirth (YYMMDD): ${b.substring(13, 19)}\n" +
            "Expiry (YYMMDD): ${b.substring(21, 27)}"
    }

    private fun receipt(text: String): String {
        val number = Regex("\\d[\\d,]*(\\.\\d{1,2})?")
        val total = text.lines().lastOrNull { it.contains("total", true) && number.containsMatchIn(it) }
        val amount = total?.let { number.findAll(it).last().value.replace(",", "") } ?: ""
        val shop = text.lines().firstOrNull { it.isNotBlank() }?.replace(",", " ")?.trim() ?: ""
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        return "$date,$shop,$amount"
    }

    private fun sign(uri: Uri): File {
        val bmp = Bitmap.createBitmap(pad.width, pad.height, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { color = android.graphics.Color.BLACK; strokeWidth = 6f; isAntiAlias = true }
        val canvas = android.graphics.Canvas(bmp)
        lines.forEach { (s, e) -> canvas.drawLine(s.x, s.y, e.x, e.y, paint) }
        val out = File(cacheDir, "Signed_${System.currentTimeMillis()}.pdf")
        contentResolver.openInputStream(uri)!!.use { input ->
            PDDocument.load(input).use { doc ->
                val page = doc.getPage(doc.numberOfPages - 1)
                val box = page.cropBox
                val w = box.width * 0.3f
                val img = LosslessFactory.createFromImage(doc, bmp)
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use {
                    it.drawImage(img, box.upperRightX - w - 30, box.lowerLeftY + 40, w, w * pad.height / pad.width)
                }
                doc.save(out)
            }
        }
        return out
    }

    private fun backup(): File {
        val out = File(cacheDir, "CamDoc_backup.zip")
        val docs = File(filesDir, "docs")
        ZipOutputStream(out.outputStream()).use { z ->
            docs.walk().filter { it.isFile }.forEach { f ->
                z.putNextEntry(ZipEntry(f.relativeTo(docs).path))
                f.inputStream().use { it.copyTo(z) }
            }
        }
        return out
    }

    private fun restore(uri: Uri): Int {
        val docs = File(filesDir, "docs").apply { mkdirs() }
        var count = 0
        ZipInputStream(contentResolver.openInputStream(uri)!!).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val f = File(docs, e.name)
                require(f.canonicalPath.startsWith(docs.canonicalPath + File.separator)) { "Kharap ZIP" }
                if (!e.isDirectory && f.extension == "pdf" && !f.exists()) {
                    f.parentFile!!.mkdirs()
                    f.outputStream().use { z.copyTo(it) }
                    count++
                }
            }
        }
        return count
    }

    private fun run(uri: Uri) {
        busy = true
        thread {
            val r = runCatching<() -> Unit> {
                when (tool) {
                    "sign" -> { val f = sign(uri); { export(f) } }
                    "restore" -> { val n = restore(uri); { toast("$n ta file fire eshche") } }
                    "text" -> {
                        val text = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                        val f = File(cacheDir, "Text_${System.currentTimeMillis()}.pdf")
                        textPdf(text, f)
                        val next = { export(f) }
                        next
                    }
                    else -> {
                        val text = ocr(this) { read -> read(image(uri)) }
                        if (tool == "mrz") { val info = mrz(text); { message = info } }
                        else { val row = receipt(text); { expense = row } }
                    }
                }
            }
            runOnUiThread {
                busy = false
                r.mapCatching { it() }.onFailure { toast("Hoy ni: ${it.message}") }
            }
        }
    }

    private fun open(name: String, type: String) { tool = name; pick.launch(arrayOf(type)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        val csv = File(filesDir, "expense.csv")
        val only = intent.getStringExtra("tool")
        setContent {
            MaterialTheme(colorScheme = camColors) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (only == null || only == "Signature boshao") {
                            Text("Niche sign korun")
                            Canvas(Modifier.fillMaxWidth().height(160.dp).background(Color.White).clipToBounds()
                                .onSizeChanged { pad = it }
                                .pointerInput(Unit) {
                                    detectDragGestures { change, drag ->
                                        change.consume()
                                        lines.add(change.position - drag to change.position)
                                    }
                                }) {
                                lines.forEach { (s, e) -> drawLine(Color.Black, s, e, 6f) }
                            }
                            TextButton({ lines.clear() }) { Text("Clear") }
                        }
                        @Composable fun item(label: String, action: () -> Unit) {
                            if (only == null || label == only)
                                Button(action, Modifier.fillMaxWidth(), enabled = !busy) { Text(label) }
                        }
                        item("Signature boshao") {
                            if (lines.isEmpty()) toast("Age sign korun") else open("sign", "application/pdf")
                        }
                        item("QR / Barcode") {
                            GmsBarcodeScanning.getClient(this@ExtraActivity).startScan()
                                .addOnSuccessListener { message = it.rawValue ?: "Kichu paoa jay ni" }
                                .addOnFailureListener { toast("Scan hoy ni: ${it.message}") }
                        }
                        item("Passport MRZ") { open("mrz", "image/*") }
                        item("Receipt jog koro") { open("receipt", "image/*") }
                        item("Expense CSV export") {
                            if (csv.exists()) export(csv) else toast("Kono expense nei")
                        }
                        item("Text → PDF") { open("text", "text/plain") }
                        item("Backup") { export(backup()) }
                        item("Restore") { open("restore", "application/zip") }
                    }
                }
                message?.let { text ->
                    AlertDialog(onDismissRequest = { message = null },
                        text = { Text(text) },
                        confirmButton = { TextButton({
                            getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("CamDoc", text))
                            message = null
                        }) { Text("Copy") } })
                }
                expense?.let { row ->
                    AlertDialog(onDismissRequest = { expense = null },
                        title = { Text("Date, dokan, taka") },
                        text = { OutlinedTextField(row, { expense = it }) },
                        confirmButton = { TextButton({
                            if (!csv.exists()) csv.writeText("\uFEFFDate,Shop,Amount\n")
                            csv.appendText(row.replace("\n", " ") + "\n")
                            expense = null
                        }) { Text("Add") } })
                }
            }
        }
    }
}
