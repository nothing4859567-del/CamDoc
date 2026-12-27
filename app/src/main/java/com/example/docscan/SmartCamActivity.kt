package com.example.docscan

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.os.*
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.math.hypot
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.imgproc.Imgproc
import org.opencv.core.Point as Pt
import org.opencv.core.Size as CvSize
import androidx.compose.ui.graphics.Color as Ui

private fun findQuad(b: Bitmap): List<PointF>? {
    val mats = mutableListOf<Mat>()
    fun <T : Mat> keep(m: T): T { mats.add(m); return m }
    try {
        val src = keep(Mat())
        Utils.bitmapToMat(b, src)
        val s = keep(Mat())
        Imgproc.resize(src, s, CvSize(500.0, src.rows() * 500.0 / src.cols()))
        Imgproc.cvtColor(s, s, Imgproc.COLOR_RGBA2GRAY)
        Imgproc.GaussianBlur(s, s, CvSize(5.0, 5.0), 0.0)
        Imgproc.Canny(s, s, 40.0, 130.0)
        Imgproc.dilate(s, s, keep(Mat.ones(3, 3, 0)))
        val found = ArrayList<MatOfPoint>()
        Imgproc.findContours(s, found, keep(Mat()), Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
        found.forEach { keep(it) }
        val min = s.cols() * s.rows() * 0.15
        for (c in found.sortedByDescending { Imgproc.contourArea(it) }) {
            if (Imgproc.contourArea(c) < min) break
            val curve = keep(MatOfPoint2f(*c.toArray()))
            val out = keep(MatOfPoint2f())
            Imgproc.approxPolyDP(curve, out, 0.02 * Imgproc.arcLength(curve, true), true)
            val p = out.toArray()
            if (p.size == 4 && Imgproc.isContourConvex(keep(MatOfPoint(*p)))) {
                val order = listOf(p.minBy { it.x + it.y }, p.minBy { it.y - it.x },
                    p.maxBy { it.x + it.y }, p.maxBy { it.y - it.x })
                return order.map { PointF((it.x / s.cols()).toFloat(), (it.y / s.rows()).toFloat()) }
            }
        }
        return null
    } finally { mats.forEach { it.release() } }
}

private fun flatten(b: Bitmap, q: List<PointF>): Bitmap {
    val p = q.map { Pt(it.x * b.width.toDouble(), it.y * b.height.toDouble()) }
    fun d(i: Int, j: Int) = hypot(p[i].x - p[j].x, p[i].y - p[j].y)
    val w = maxOf(d(0, 1), d(3, 2)).toInt()
    val h = maxOf(d(0, 3), d(1, 2)).toInt()
    val from = MatOfPoint2f(*p.toTypedArray())
    val to = MatOfPoint2f(Pt(0.0, 0.0), Pt(w.toDouble(), 0.0), Pt(w.toDouble(), h.toDouble()), Pt(0.0, h.toDouble()))
    val t = Imgproc.getPerspectiveTransform(from, to)
    val src = Mat()
    Utils.bitmapToMat(b, src)
    val out = Mat()
    Imgproc.warpPerspective(src, out, t, CvSize(w.toDouble(), h.toDouble()), Imgproc.INTER_CUBIC)
    val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    Utils.matToBitmap(out, result)
    listOf(from, to, t, src, out).forEach { it.release() }
    return result
}

private fun enhance(b: Bitmap): Bitmap {
    val src = Mat()
    Utils.bitmapToMat(b, src)
    Imgproc.cvtColor(src, src, Imgproc.COLOR_RGBA2RGB)
    val bg = Mat()
    val kernel = Mat.ones(5, 5, 0)
    Imgproc.resize(src, bg, CvSize(src.cols() / 8.0, src.rows() / 8.0))
    Imgproc.dilate(bg, bg, kernel)
    Imgproc.GaussianBlur(bg, bg, CvSize(21.0, 21.0), 0.0)
    Imgproc.resize(bg, bg, src.size())
    Core.divide(src, bg, src, 255.0)
    src.convertTo(src, -1, 1.25, -55.0)
    val result = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
    Utils.matToBitmap(src, result)
    listOf(src, bg, kernel).forEach { it.release() }
    return result
}

private fun upright(p: ImageProxy): Bitmap {
    val b = p.toBitmap()
    val m = Matrix().apply { postRotate(p.imageInfo.rotationDegrees.toFloat()) }
    val s = minOf(1f, 3200f / maxOf(b.width, b.height))
    m.postScale(s, s)
    return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
}

class SmartCamActivity : ComponentActivity() {
    private var id = false
    private var quad by mutableStateOf<List<PointF>?>(null)
    private var ratio by mutableStateOf(0.75f)
    private var count by mutableStateOf(0)
    private var auto by mutableStateOf(true)
    private var clean by mutableStateOf(true)
    private var busy by mutableStateOf(false)
    private var saving by mutableStateOf(false)
    private var pages by mutableStateOf(listOf<File>())
    private var last: List<PointF>? = null
    private var steady = 0
    private var lost = 0
    private var armed = true
    private var shot: List<PointF>? = null
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val capture = ImageCapture.Builder()
        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()

    private val tick: Runnable = object : Runnable {
        override fun run() {
            count--
            if (count > 0) main.postDelayed(this, 800) else take()
        }
    }

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) recreate() else finish()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun far(a: List<PointF>, b: List<PointF>) = a.indices.maxOf { hypot(a[it].x - b[it].x, a[it].y - b[it].y) }
    private fun cancelCount() { main.removeCallbacks(tick); count = 0; steady = 0 }

    private fun track(q: List<PointF>?) {
        if (q == null) {
            if (++lost > 4) { quad = null; last = null; armed = true; cancelCount() }
            return
        }
        lost = 0
        quad = q
        val move = last?.let { far(it, q) } ?: 1f
        last = q
        if (!armed) { if (shot?.let { far(it, q) > 0.12f } != false) armed = true; return }
        if (move > 0.05f) cancelCount() else if (move < 0.02f) steady++
        if (auto && !busy && !saving && count == 0 && steady >= 8 && !(id && pages.size >= 2)) {
            count = 3
            main.postDelayed(tick, 800)
        }
    }

    private fun take() {
        if (busy || (id && pages.size >= 2)) return
        cancelCount()
        busy = true
        armed = false
        shot = quad
        capture.takePicture(worker, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val r = runCatching {
                    val full = upright(image)
                    val q = findQuad(full)
                    var page = if (q != null) flatten(full, q) else full
                    if (clean && !id) page = enhance(page)
                    val f = File(cacheDir, "page_${System.nanoTime()}.jpg")
                    f.outputStream().use { page.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                    f to (q != null)
                }
                image.close()
                runOnUiThread {
                    busy = false
                    r.onSuccess { (f, cropped) ->
                        pages = pages + f
                        if (!cropped) toast("Edges not found, full photo kept")
                        if (id && pages.size == 2) saving = true else if (id) toast("Now turn the card over")
                    }.onFailure { toast("Capture failed") }
                }
            }
            override fun onError(e: ImageCaptureException) {
                runOnUiThread { busy = false; toast("Capture failed") }
            }
        })
    }

    private fun sheet(list: List<Bitmap>): Bitmap {
        val out = Bitmap.createBitmap(1654, 2339, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        list.forEachIndexed { n, b ->
            val s = minOf(1000f / b.width, 850f / b.height)
            val w = b.width * s
            val h = b.height * s
            val top = 200f + n * 1000
            c.drawBitmap(b, null, RectF((1654 - w) / 2, top, (1654 + w) / 2, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return out
    }

    private fun gallery(b: Bitmap, name: String) {
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$name.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CamDoc")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)!!
        contentResolver.openOutputStream(uri)!!.use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    }

    private fun save(pdf: Boolean, image: Boolean) {
        saving = false
        busy = true
        val files = pages
        thread {
            val r = runCatching {
                val name = (if (id) "ID_" else "Scan_") + stamp()
                fun read(f: File) = BitmapFactory.decodeFile(f.path)
                val merged = if (id) sheet(files.map { read(it) }) else null
                if (pdf) {
                    val doc = PdfDocument()
                    val count = if (merged != null) 1 else files.size
                    for (n in 0 until count) {
                        val b = merged ?: read(files[n])
                        val h = 595 * b.height / b.width
                        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, h, n + 1).create())
                        page.canvas.drawBitmap(b, null, RectF(0f, 0f, 595f, h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                        doc.finishPage(page)
                    }
                    val dir = File(File(filesDir, "docs"), intent.getStringExtra("folder") ?: "").apply { mkdirs() }
                    File(dir, "$name.pdf").outputStream().use { doc.writeTo(it) }
                    doc.close()
                }
                if (image) {
                    if (merged != null) gallery(merged, name)
                    else files.forEachIndexed { n, f -> gallery(read(f), "${name}_${n + 1}") }
                }
            }
            runOnUiThread {
                busy = false
                r.onSuccess {
                    files.forEach { it.delete() }
                    toast(if (image) "Saved (images are in Pictures/CamDoc)" else "Saved")
                    finish()
                }.onFailure { toast("Could not save") }
            }
        }
    }

    private fun start(view: PreviewView) {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
            val analysis = ImageAnalysis.Builder().build()
            analysis.setAnalyzer(worker) { p ->
                val r = runCatching { val b = upright(p); findQuad(b) to b.width.toFloat() / b.height }
                p.close()
                r.onSuccess { (q, a) -> main.post { ratio = a; track(q) } }
            }
            provider.unbindAll()
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture, analysis)
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent.getBooleanExtra("id", false)
        if (!OpenCVLoader.initLocal()) { toast("Scanner engine failed"); finish(); return }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            if (savedInstanceState == null) permission.launch(Manifest.permission.CAMERA)
            return
        }
        setContent { CamTheme { Column(Modifier.fillMaxSize().background(Ui.Black).safeDrawingPadding()) {
            Text(if (!id) "Pages: ${pages.size}" else if (pages.isEmpty()) "ID card: front side" else "ID card: back side",
                Modifier.padding(16.dp), color = Ui.White)
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                AndroidView({ c -> PreviewView(c).also {
                    it.scaleType = PreviewView.ScaleType.FIT_CENTER
                    it.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    start(it)
                } }, Modifier.fillMaxSize())
                Canvas(Modifier.fillMaxSize()) {
                    val q = quad ?: return@Canvas
                    val w = minOf(size.width, size.height * ratio)
                    val h = w / ratio
                    val p = q.map { Offset((size.width - w) / 2 + it.x * w, (size.height - h) / 2 + it.y * h) }
                    for (i in 0..3) drawLine(Ui(0xFF5EEAD4), p[i], p[(i + 1) % 4], 8f)
                    p.forEach { drawCircle(Ui.White, 14f, it) }
                }
                if (count > 0) Text("$count", color = Ui.White, fontSize = 120.sp)
                if (busy) CircularProgressIndicator()
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                TextButton({ auto = !auto; cancelCount() }) { Text(if (auto) "Auto on" else "Auto off") }
                if (!id) TextButton({ clean = !clean }) { Text(if (clean) "Enhance on" else "Enhance off") }
                if (!id && callingActivity != null) TextButton({ setResult(2); finish() }) { Text("Classic") }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                TextButton({ pages.last().delete(); pages = pages.dropLast(1); armed = true },
                    enabled = pages.isNotEmpty() && !busy) { Text("Retake") }
                Button({ take() }, enabled = !busy) { Text("Capture") }
                TextButton({ cancelCount(); saving = true }, enabled = pages.isNotEmpty() && !busy) { Text("Done") }
            }
            var leaving by remember { mutableStateOf(false) }
            androidx.activity.compose.BackHandler(pages.isNotEmpty()) { leaving = true }
            if (leaving) AlertDialog({ leaving = false }, title = { Text("Discard ${pages.size} page(s)?") },
                confirmButton = { TextButton({ pages.forEach { it.delete() }; finish() }) { Text("Discard") } },
                dismissButton = { TextButton({ leaving = false }) { Text("Keep") } })
            if (saving) AlertDialog({ saving = false }, title = { Text("Save as") },
                text = { Column {
                    TextButton({ save(false, true) }) { Text("Image (JPG)") }
                    TextButton({ save(true, false) }) { Text("PDF") }
                    TextButton({ save(true, true) }) { Text("Both") }
                } }, confirmButton = {})
        } } }
    }

    override fun onDestroy() {
        main.removeCallbacks(tick)
        worker.shutdown()
        super.onDestroy()
    }
}
