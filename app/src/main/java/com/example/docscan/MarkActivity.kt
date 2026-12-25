package com.example.docscan

import android.graphics.*
import android.os.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import java.io.File
import kotlin.concurrent.thread

private data class Mark(val type: String, val points: List<Offset>, val text: String = "")

class MarkActivity : ComponentActivity() {
    private var file by mutableStateOf<File?>(null)
    private var total = 0
    private var index by mutableStateOf(0)
    private var busy by mutableStateOf(false)
    private val marks = mutableStateMapOf<Int, List<Mark>>()

    private val pick = registerForActivityResult(GalleryPick()) { list ->
        val uri = list.firstOrNull()
        if (uri == null) finish() else attempt {
            val f = File(cacheDir, "mark_in.pdf")
            contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
            open(f)
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun attempt(block: () -> Unit) {
        try { block() } catch (e: Exception) { toast("Hoy ni: ${e.message}") }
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
            p.render(b, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
            b
        }
    }

    private fun draw(b: Bitmap, list: List<Mark>) {
        val canvas = Canvas(b)
        val w = b.width.toFloat()
        val h = b.height.toFloat()
        list.forEach { m ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val a = m.points.first()
            val z = m.points.last()
            when (m.type) {
                "Highlight", "Eraser" -> {
                    paint.style = Paint.Style.STROKE
                    paint.strokeCap = Paint.Cap.ROUND
                    paint.strokeJoin = Paint.Join.ROUND
                    paint.strokeWidth = w * 0.028f
                    paint.color = if (m.type == "Eraser") Color.WHITE else 0x66FFEB3B
                    val path = Path().apply {
                        moveTo(a.x * w, a.y * h)
                        m.points.forEach { lineTo(it.x * w, it.y * h) }
                    }
                    canvas.drawPath(path, paint)
                }
                "Hide" -> {
                    paint.color = Color.BLACK
                    canvas.drawRect(minOf(a.x, z.x) * w, minOf(a.y, z.y) * h,
                        maxOf(a.x, z.x) * w, maxOf(a.y, z.y) * h, paint)
                }
                else -> {
                    paint.color = Color.RED
                    paint.textSize = w * 0.04f
                    paint.typeface = Typeface.DEFAULT_BOLD
                    val width = paint.measureText(m.text)
                    canvas.drawText(m.text, a.x * w, a.y * h, paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = w * 0.004f
                    canvas.drawRect(a.x * w - 12, a.y * h - paint.textSize - 8,
                        a.x * w + width + 12, a.y * h + 16, paint)
                }
            }
        }
    }

    private fun save(f: File) {
        busy = true
        thread {
            val r = runCatching {
                val docs = File(filesDir, "docs").apply { mkdirs() }
                PDDocument.load(f).use { src -> PDDocument().use { out ->
                    for (i in 0 until total) {
                        val list = marks[i].orEmpty()
                        if (list.isEmpty()) out.importPage(src.getPage(i)).annotations = emptyList()
                        else {
                            val b = page(f, i)
                            draw(b, list)
                            val height = 595f * b.height / b.width
                            val p = PDPage(PDRectangle(595f, height))
                            out.addPage(p)
                            val image = JPEGFactory.createFromImage(out, b, 0.9f)
                            PDPageContentStream(out, p).use { it.drawImage(image, 0f, 0f, 595f, height) }
                            b.recycle()
                        }
                    }
                    out.save(File(docs, "Marked_${stamp()}.pdf"))
                } }
            }
            runOnUiThread {
                busy = false
                r.onSuccess { toast("Files e notun copy save hoyeche"); finish() }
                    .onFailure { toast("Save hoy ni: ${it.message}") }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        val path = intent.getStringExtra("path")
        if (path != null) attempt { open(File(path)) }
        else if (savedInstanceState == null) pick.launch(arrayOf("application/pdf"))

        setContent {
            MaterialTheme(colorScheme = camColors) {
                CamSurface("Mark & hide") {
                    var mode by remember { mutableStateOf("Highlight") }
                    var label by remember { mutableStateOf("APPROVED") }
                    file?.let { f ->
                        val base = remember(index) { page(f, index) }
                        val list = marks[index].orEmpty()
                        val shown = remember(base, list) {
                            base.copy(Bitmap.Config.ARGB_8888, true).also { draw(it, list) }
                        }
                        Column(Modifier.padding(horizontal = 12.dp).navigationBarsPadding()) {
                            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                                Image(shown.asImageBitmap(), null,
                                    Modifier.aspectRatio(base.width.toFloat() / base.height)
                                        .pointerInput(index, mode, label) {
                                            fun norm(o: Offset) = Offset(o.x / size.width, o.y / size.height)
                                            fun add(m: Mark) { marks[index] = marks[index].orEmpty() + m }
                                            if (mode == "Stamp" || mode == "Date") detectTapGestures { at ->
                                                val text = if (mode == "Date") stamp().substring(0, 10) else label
                                                add(Mark(mode, listOf(norm(at)), text))
                                            } else detectDragGestures(
                                                onDragStart = { add(Mark(mode, listOf(norm(it)))) }
                                            ) { change, _ ->
                                                change.consume()
                                                val all = marks[index].orEmpty()
                                                val last = all.last()
                                                marks[index] = all.dropLast(1) +
                                                    last.copy(points = last.points + norm(change.position))
                                            }
                                        })
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(listOf("Highlight", "Eraser", "Hide", "Stamp", "Date")) { name ->
                                    FilterChip(mode == name, { mode = name }, { Text(name) })
                                }
                            }
                            if (mode == "Stamp") OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(),
                                singleLine = true, label = { Text("Stamp er lekha, tarpor page e tap") })
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton({ index-- }, enabled = index > 0) { Text("Prev") }
                                Text("${index + 1}/$total")
                                TextButton({ index++ }, enabled = index < total - 1) { Text("Next") }
                                TextButton({ marks[index] = list.dropLast(1) }, enabled = list.isNotEmpty()) {
                                    Text("Undo") }
                                Spacer(Modifier.weight(1f))
                                Button({ save(f) }, enabled = !busy && marks.values.any { it.isNotEmpty() }) {
                                    Text("Save") }
                            }
                        }
                    }
                    if (busy) Busy()
                }
            }
        }
    }
}
