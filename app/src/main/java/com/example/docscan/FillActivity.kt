package com.example.docscan

import android.graphics.*
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import kotlin.concurrent.thread

private data class FillItem(val type: String, val at: Offset, val text: String, val scale: Float)

class FillActivity : ComponentActivity() {
    private var file by mutableStateOf<File?>(null)
    private var total = 0
    private var index by mutableStateOf(0)
    private var busy by mutableStateOf(false)
    private var signature by mutableStateOf<Bitmap?>(null)
    private val items = mutableStateMapOf<Int, List<FillItem>>()
    private val signFile by lazy { File(filesDir, "signature.png") }

    private val pick = registerForActivityResult(GalleryPick()) { list ->
        val uri = list.firstOrNull()
        if (uri == null) finish() else attempt {
            val f = File(cacheDir, "fill_in.pdf")
            contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
            open(f)
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun attempt(block: () -> Unit) {
        try { block() } catch (e: Exception) { toast("Failed: ${e.message}") }
    }

    private fun <T> renderer(f: File, block: (android.graphics.pdf.PdfRenderer) -> T): T =
        ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            android.graphics.pdf.PdfRenderer(fd).use { block(it) }
        }

    private fun open(f: File) {
        total = renderer(f) { it.pageCount }
        file = f
    }

    private fun page(f: File, n: Int): Bitmap = renderer(f) { r ->
        r.openPage(n).use { p ->
            val b = Bitmap.createBitmap(1400, 1400 * p.height / p.width, Bitmap.Config.ARGB_8888)
            b.eraseColor(Color.WHITE)
            p.render(b, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            b
        }
    }

    private fun draw(canvas: Canvas, w: Float, h: Float, list: List<FillItem>) {
        list.forEach { item ->
            val x = item.at.x * w
            val y = item.at.y * h
            val unit = w * 0.03f * item.scale
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK; textSize = unit; strokeWidth = unit * 0.15f }
            when (item.type) {
                "Tick" -> {
                    canvas.drawLine(x - unit * 0.5f, y, x - unit * 0.1f, y + unit * 0.4f, paint)
                    canvas.drawLine(x - unit * 0.1f, y + unit * 0.4f, x + unit * 0.6f, y - unit * 0.5f, paint)
                }
                "Sign" -> signature?.let {
                    val width = unit * 8
                    val height = width * it.height / it.width
                    canvas.drawBitmap(it, null, RectF(x - width / 2, y - height / 2, x + width / 2, y + height / 2),
                        Paint(Paint.FILTER_BITMAP_FLAG))
                }
                else -> canvas.drawText(item.text, x, y, paint)
            }
        }
    }

    private fun save(f: File) {
        busy = true
        thread {
            val r = runCatching {
                val docs = File(filesDir, "docs").apply { mkdirs() }
                PDDocument.load(f).use { doc ->
                    items.filterValues { it.isNotEmpty() }.forEach { (n, list) ->
                        val page = doc.getPage(n)
                        val box = page.cropBox
                        val turn = ((page.rotation % 360) + 360) % 360
                        val sideways = turn == 90 || turn == 270
                        val w = if (sideways) box.height else box.width
                        val h = if (sideways) box.width else box.height
                        val overlay = Bitmap.createBitmap(1600, (1600 * h / w).toInt(), Bitmap.Config.ARGB_8888)
                        draw(Canvas(overlay), overlay.width.toFloat(), overlay.height.toFloat(), list)
                        val x = box.lowerLeftX
                        val y = box.lowerLeftY
                        val matrix = when (turn) {
                            90 -> Matrix(0f, 1f, -1f, 0f, x + box.width, y)
                            180 -> Matrix(-1f, 0f, 0f, -1f, x + box.width, y + box.height)
                            270 -> Matrix(0f, -1f, 1f, 0f, x, y + box.height)
                            else -> Matrix(1f, 0f, 0f, 1f, x, y)
                        }
                        val image = LosslessFactory.createFromImage(doc, overlay)
                        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use {
                            it.saveGraphicsState()
                            it.transform(matrix)
                            it.drawImage(image, 0f, 0f, w, h)
                            it.restoreGraphicsState()
                        }
                        overlay.recycle()
                    }
                    doc.save(File(docs, "Filled_${stamp()}.pdf"))
                }
            }
            runOnUiThread {
                busy = false
                r.onSuccess { toast("New copy saved to Files"); finish() }
                    .onFailure { toast("Could not save: ${it.message}") }
            }
        }
    }

    @Composable
    private fun SignPad(close: () -> Unit) {
        val lines = remember { mutableStateListOf<Pair<Offset, Offset>>() }
        AlertDialog(onDismissRequest = close, title = { Text("Draw your signature") },
            text = {
                androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().aspectRatio(2.5f)
                    .background(androidx.compose.ui.graphics.Color.White)
                    .pointerInput(Unit) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            fun norm(o: Offset) = Offset(o.x / size.width, o.y / size.height)
                            lines.add(norm(change.position - drag) to norm(change.position))
                        }
                    }) {
                    lines.forEach { (a, b) ->
                        drawLine(androidx.compose.ui.graphics.Color.Black,
                            Offset(a.x * size.width, a.y * size.height),
                            Offset(b.x * size.width, b.y * size.height), 5f)
                    }
                }
            },
            confirmButton = { TextButton({
                val bitmap = Bitmap.createBitmap(1000, 400, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK; strokeWidth = 9f; strokeCap = Paint.Cap.ROUND }
                lines.forEach { (a, b) -> canvas.drawLine(a.x * 1000, a.y * 400, b.x * 1000, b.y * 400, pen) }
                attempt { signFile.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                signature = bitmap
                close()
            }, enabled = lines.isNotEmpty()) { Text("Save") } },
            dismissButton = { TextButton({ lines.clear() }) { Text("Clear") } })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        if (signFile.exists()) signature = BitmapFactory.decodeFile(signFile.path)
        val path = intent.getStringExtra("path")
        if (path != null) attempt { open(File(path)) }
        else if (savedInstanceState == null) pick.launch(arrayOf("application/pdf"))

        setContent {
            MaterialTheme(colorScheme = camColors) {
                CamSurface("Fill & sign") {
                    var mode by remember { mutableStateOf("Text") }
                    var value by remember { mutableStateOf("") }
                    var scale by remember { mutableStateOf(1f) }
                    var pad by remember { mutableStateOf(false) }
                    file?.let { f ->
                        val base = remember(index) { page(f, index) }
                        val list = items[index].orEmpty()
                        val shown = remember(base, list, signature) {
                            base.copy(Bitmap.Config.ARGB_8888, true).also {
                                draw(Canvas(it), it.width.toFloat(), it.height.toFloat(), list)
                            }
                        }
                        Column(Modifier.padding(horizontal = 12.dp).navigationBarsPadding().imePadding()) {
                            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                                Image(shown.asImageBitmap(), null,
                                    Modifier.aspectRatio(base.width.toFloat() / base.height)
                                        .pointerInput(index, mode, value, scale) {
                                            detectTapGestures { o ->
                                                val text = if (mode == "Date") stamp().substring(0, 10) else value
                                                if (mode == "Text" && text.isBlank()) toast("Type the text first")
                                                else if (mode == "Sign" && signature == null) pad = true
                                                else items[index] = items[index].orEmpty() +
                                                    FillItem(mode, Offset(o.x / size.width, o.y / size.height), text, scale)
                                            }
                                        })
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("Text", "Tick", "Sign", "Date").forEach { name ->
                                    FilterChip(mode == name, {
                                        mode = name
                                        if (name == "Sign" && signature == null) pad = true
                                    }, { Text(name) })
                                }
                            }
                            if (mode == "Text") OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(),
                                singleLine = true, label = { Text("Type, then tap the page") })
                            if (mode == "Sign") TextButton({ pad = true }) { Text("Draw new signature") }
                            Slider(scale, { scale = it }, valueRange = 0.6f..2.5f)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton({ index-- }, enabled = index > 0) { Text("Prev") }
                                Text("${index + 1}/$total")
                                TextButton({ index++ }, enabled = index < total - 1) { Text("Next") }
                                TextButton({ items[index] = list.dropLast(1) }, enabled = list.isNotEmpty()) {
                                    Text("Undo") }
                                Spacer(Modifier.weight(1f))
                                Button({ save(f) }, enabled = !busy && items.values.any { it.isNotEmpty() }) {
                                    Text("Save") }
                            }
                        }
                    }
                    if (pad) SignPad { pad = false }
                    if (busy) Busy()
                }
            }
        }
    }
}
