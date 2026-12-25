package com.example.docscan

import android.graphics.*
import android.net.Uri
import android.os.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.google.zxing.*
import java.io.File

class StudioActivity : ComponentActivity() {
    private var base by mutableStateOf<Bitmap?>(null)
    private var bright by mutableStateOf(0f)
    private var contrast by mutableStateOf(1f)
    private var color by mutableStateOf(1f)
    private var tilt by mutableStateOf(0f)
    private var text by mutableStateOf("")
    private val lines = mutableStateListOf<Pair<Offset, Offset>>()

    private val pick = registerForActivityResult(GalleryPick()) { list ->
        val uri = list.firstOrNull()
        if (uri == null) finish() else attempt {
            if (intent.getStringExtra("tool") == "PDF → Long image") longImage(uri)
            else base = load(uri)
        }
    }

    private fun attempt(block: () -> Unit) {
        try { block() } catch (e: Throwable) {
            Toast.makeText(this, "Hoy ni: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun load(u: Uri): Bitmap =
        if (Build.VERSION.SDK_INT >= 28)
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, u)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val s = info.size
                val m = maxOf(s.width, s.height)
                if (m > 1600) d.setTargetSize(s.width * 1600 / m, s.height * 1600 / m)
            }
        else contentResolver.openInputStream(u)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 })!!
        }

    private fun export(b: Bitmap) {
        val f = File(cacheDir, "studio.jpg")
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        deliver(f)
    }

    private fun longImage(u: Uri) {
        val input = File(cacheDir, "long.pdf")
        contentResolver.openInputStream(u)!!.use { i -> input.outputStream().use { i.copyTo(it) } }
        val parts = mutableListOf<Bitmap>()
        pages(input) { n, b ->
            if (n < 15) parts.add(Bitmap.createScaledBitmap(b, 900, 900 * b.height / b.width, true))
        }
        val out = Bitmap.createBitmap(900, parts.sumOf { it.height }, Bitmap.Config.RGB_565)
        val canvas = Canvas(out)
        var y = 0f
        parts.forEach { canvas.drawBitmap(it, 0f, y, null); y += it.height }
        export(out)
        finish()
    }

    private fun render(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val t = 128f * (1 - contrast) + bright
        val m = ColorMatrix().apply { setSaturation(color) }
        m.postConcat(ColorMatrix(floatArrayOf(contrast, 0f, 0f, 0f, t, 0f, contrast, 0f, 0f, t,
            0f, 0f, contrast, 0f, t, 0f, 0f, 0f, 1f, 0f)))
        canvas.save()
        canvas.rotate(tilt, w / 2f, h / 2f)
        canvas.drawBitmap(src, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(m) })
        canvas.restore()
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.RED; strokeWidth = w / 150f; strokeCap = Paint.Cap.ROUND; textSize = w / 18f }
        lines.forEach { (a, b) -> canvas.drawLine(a.x * w, a.y * h, b.x * w, b.y * h, pen) }
        canvas.drawText(text, w * 0.05f, h * 0.95f, pen)
        return out
    }

    private fun qr(value: String): Bitmap {
        val bits = MultiFormatWriter().encode(value, BarcodeFormat.QR_CODE, 800, 800,
            mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
        val b = Bitmap.createBitmap(800, 800, Bitmap.Config.RGB_565)
        for (x in 0 until 800) for (y in 0 until 800) b.setPixel(x, y, if (bits[x, y]) Color.BLACK else Color.WHITE)
        return b
    }

    @Composable
    private fun Knob(label: String, value: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) {
        Text(label)
        Slider(value, set, valueRange = range)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tool = intent.getStringExtra("tool")
        if (tool != "QR banao" && savedInstanceState == null)
            pick.launch(arrayOf(if (tool == "Photo Editor") "image/*" else "application/pdf"))
        setContent {
            MaterialTheme(colorScheme = camColors) {
                CamSurface(intent.getStringExtra("tool") ?: "Studio") {
                    Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                        if (tool == "QR banao") {
                            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Lekha ba link") })
                            Button({ attempt { export(qr(text)) } }, enabled = text.isNotBlank()) { Text("QR banao") }
                        } else base?.let { src ->
                            val shown = remember(src, bright, contrast, color, tilt, text, lines.size) { render(src) }
                            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                                Image(shown.asImageBitmap(), null,
                                    Modifier.aspectRatio(src.width.toFloat() / src.height).pointerInput(src) {
                                        detectDragGestures { c, d ->
                                            c.consume()
                                            val a = c.position - d
                                            lines.add(Offset(a.x / size.width, a.y / size.height) to
                                                Offset(c.position.x / size.width, c.position.y / size.height))
                                        }
                                    })
                            }
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                                Row {
                                    TextButton({
                                        base = Bitmap.createBitmap(src, 0, 0, src.width, src.height,
                                            Matrix().apply { postRotate(90f) }, true)
                                        lines.clear()
                                    }) { Text("Rotate") }
                                    TextButton({ lines.clear() }) { Text("Pen muchho") }
                                    Button({ attempt { export(render(src)) } }) { Text("Done") }
                                }
                                Knob("Brightness", bright, -100f..100f) { bright = it }
                                Knob("Contrast", contrast, 0.5f..2f) { contrast = it }
                                Knob("Color", color, 0f..2f) { color = it }
                                Knob("Straighten", tilt, -15f..15f) { tilt = it }
                                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = true,
                                    label = { Text("Chobi te lekha") })
                            }
                        }
                    }
                }
            }
        }
    }
}
