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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.Image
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
        val small = keep(Mat())
        Imgproc.resize(src, small, CvSize(600.0, src.rows() * 600.0 / src.cols()))
        val gray = keep(Mat())
        Imgproc.cvtColor(small, gray, Imgproc.COLOR_RGBA2GRAY)
        Imgproc.GaussianBlur(gray, gray, CvSize(5.0, 5.0), 0.0)
        val kernel = keep(Mat.ones(9, 9, 0))

        val edges = keep(Mat())
        Imgproc.Canny(gray, edges, 25.0, 80.0)
        Imgproc.dilate(edges, edges, keep(Mat.ones(3, 3, 0)))
        val bright = keep(Mat())
        Imgproc.threshold(gray, bright, 0.0, 255.0, Imgproc.THRESH_BINARY or Imgproc.THRESH_OTSU)
        Imgproc.morphologyEx(bright, bright, Imgproc.MORPH_CLOSE, kernel)
        val rgb = keep(Mat())
        Imgproc.cvtColor(small, rgb, Imgproc.COLOR_RGBA2RGB)
        Imgproc.cvtColor(rgb, rgb, Imgproc.COLOR_RGB2HSV)
        val plain = keep(Mat())
        Core.extractChannel(rgb, plain, 1)
        Imgproc.threshold(plain, plain, 0.0, 255.0, Imgproc.THRESH_BINARY_INV or Imgproc.THRESH_OTSU)
        Imgproc.morphologyEx(plain, plain, Imgproc.MORPH_CLOSE, kernel)

        val frame = (small.cols() * small.rows()).toDouble()
        var best: Array<Pt>? = null
        var bestArea = frame * 0.12
        for (mask in listOf(edges, bright, plain)) {
            val found = ArrayList<MatOfPoint>()
            Imgproc.findContours(mask, found, keep(Mat()), Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
            found.forEach { keep(it) }
            for (c in found) {
                if (Imgproc.contourArea(c) < frame * 0.05 && mask !== edges) continue
                val index = keep(org.opencv.core.MatOfInt())
                Imgproc.convexHull(c, index)
                val points = c.toArray()
                val hull = keep(MatOfPoint2f(*index.toArray().map { points[it] }.toTypedArray()))
                val area = Imgproc.contourArea(hull)
                if (area <= bestArea || area > frame * 0.97) continue
                if (mask !== edges && Imgproc.contourArea(c) < area * 0.8) continue
                val length = Imgproc.arcLength(hull, true)
                for (e in listOf(0.02, 0.035, 0.05)) {
                    val out = keep(MatOfPoint2f())
                    Imgproc.approxPolyDP(hull, out, e * length, true)
                    val q = out.toArray()
                    if (q.size == 4 && Imgproc.contourArea(out) > area * 0.85) {
                        best = q; bestArea = area
                        break
                    }
                }
            }
        }
        val q = best ?: return null
        val order = listOf(q.minBy { it.x + it.y }, q.minBy { it.y - it.x },
            q.maxBy { it.x + it.y }, q.maxBy { it.y - it.x })
        if (order.distinct().size < 4) return null
        return order.map { PointF((it.x / small.cols()).toFloat(), (it.y / small.rows()).toFloat()) }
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

private class Shot(val image: Bitmap, val quad: List<PointF>)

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
    private var adjust by mutableStateOf(false)
    private var editing by mutableStateOf<Shot?>(null)
    private var lost = 0
    private var armed = true
    private var shot: List<PointF>? = null
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val shooter = Executors.newSingleThreadExecutor()
    private fun size(w: Int, h: Int) = androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
        .setResolutionStrategy(androidx.camera.core.resolutionselector.ResolutionStrategy(android.util.Size(w, h),
            androidx.camera.core.resolutionselector.ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
        .build()
    private val capture = ImageCapture.Builder().setResolutionSelector(size(3264, 2448))
        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()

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
        if (move > 0.08f) cancelCount() else if (move < 0.035f) steady++
        if (auto && !busy && !saving && editing == null && count == 0 && steady >= 6 && !(id && pages.size >= 2)) {
            count = 3
            main.postDelayed(tick, 800)
        }
    }

    private fun take() {
        if (busy || editing != null || (id && pages.size >= 2)) return
        cancelCount()
        busy = true
        armed = false
        shot = quad
        capture.takePicture(shooter, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val r = runCatching {
                    val full = upright(image)
                    val q = findQuad(full)
                    if (adjust || q == null) null to Shot(full, q ?: listOf(PointF(0.08f, 0.08f),
                        PointF(0.92f, 0.08f), PointF(0.92f, 0.92f), PointF(0.08f, 0.92f)))
                    else makePage(full, q) to null
                }
                image.close()
                runOnUiThread {
                    busy = false
                    r.onSuccess { (f, shotToFix) -> if (f != null) add(f) else editing = shotToFix }
                        .onFailure { toast("Capture failed: ${it.message}") }
                }
            }
            override fun onError(e: ImageCaptureException) {
                runOnUiThread { busy = false; toast("Capture failed: ${e.message}") }
            }
        })
    }

    private fun makePage(full: Bitmap, q: List<PointF>): File {
        var page = flatten(full, q)
        if (clean && !id) page = enhance(page)
        val f = File(cacheDir, "page_${System.nanoTime()}.jpg")
        f.outputStream().use { page.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        return f
    }

    private fun add(f: File) {
        pages = pages + f
        if (id && pages.size == 2) saving = true else if (id) toast("Now turn the card over")
    }

    private fun use(shot: Shot, q: List<PointF>) {
        editing = null
        busy = true
        thread {
            val r = runCatching { makePage(shot.image, q) }
            runOnUiThread {
                busy = false
                r.onSuccess { add(it) }.onFailure { editing = shot; toast("Check the four corners") }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun CropScreen(shot: Shot) {
        var points by remember(shot) { mutableStateOf(shot.quad.map { Offset(it.x, it.y) }) }
        val picture = remember(shot) { shot.image.asImageBitmap() }
        androidx.compose.ui.window.Dialog({ editing = null },
            androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            Column(Modifier.fillMaxSize().background(Ui.Black).safeDrawingPadding().padding(16.dp)) {
                Text("Drag the dots to the corners", color = Ui.White)
                Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), Alignment.Center) {
                    Box(Modifier.aspectRatio(shot.image.width.toFloat() / shot.image.height)) {
                        Image(picture, null, Modifier.fillMaxSize())
                        Canvas(Modifier.fillMaxSize().pointerInput(shot) {
                            var held = 0
                            detectDragGestures(onDragStart = { at ->
                                held = points.indices.minBy {
                                    (Offset(points[it].x * size.width, points[it].y * size.height) - at).getDistance() }
                            }) { change, drag ->
                                change.consume()
                                val old = points[held]
                                points = points.toMutableList().also {
                                    it[held] = Offset((old.x + drag.x / size.width).coerceIn(0f, 1f),
                                        (old.y + drag.y / size.height).coerceIn(0f, 1f))
                                }
                            }
                        }) {
                            val q = points.map { Offset(it.x * size.width, it.y * size.height) }
                            for (i in 0..3) drawLine(Ui(0xFF8FCBA8), q[i], q[(i + 1) % 4], 6f)
                            q.forEach { drawCircle(Ui(0xFF8FCBA8), 26f, it); drawCircle(Ui.White, 12f, it) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                    TextButton({ editing = null }) { Text("Retake") }
                    TextButton({ points = listOf(Offset(0f, 0f), Offset(1f, 0f), Offset(1f, 1f), Offset(0f, 1f)) }) {
                        Text("Full photo") }
                    Button({ use(shot, points.map { PointF(it.x, it.y) }) }) { Text("Use") }
                }
            }
        }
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
            val analysis = ImageAnalysis.Builder().setResolutionSelector(size(1280, 960)).build()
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
                    for (i in 0..3) drawLine(Ui(0xFF8FCBA8), p[i], p[(i + 1) % 4], 8f)
                    p.forEach { drawCircle(Ui.White, 14f, it) }
                }
                if (count > 0) Text("$count", color = Ui.White, fontSize = 120.sp)
                if (busy) CircularProgressIndicator()
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                TextButton({ adjust = !adjust }) { Text(if (adjust) "Adjust on" else "Adjust off") }
                TextButton({ auto = !auto; cancelCount() }) { Text(if (auto) "Auto on" else "Auto off") }
                if (!id) TextButton({ clean = !clean }) { Text(if (clean) "Enhance on" else "Enhance off") }
                if (!id && callingActivity != null) TextButton({ setResult(2); finish() }) { Text("Classic") }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                TextButton({ pages.last().delete(); pages = pages.dropLast(1); armed = true },
                    enabled = pages.isNotEmpty() && !busy) { Text("Retake") }
                Box(Modifier.size(76.dp).press().background(Ui.White, androidx.compose.foundation.shape.CircleShape).padding(5.dp).background(Ui.Black, androidx.compose.foundation.shape.CircleShape).padding(4.dp).background(Ui.White, androidx.compose.foundation.shape.CircleShape).clickable(enabled = !busy, onClickLabel = "Capture") { take() })
                TextButton({ cancelCount(); saving = true }, enabled = pages.isNotEmpty() && !busy) { Text("Done") }
            }
            var leaving by remember { mutableStateOf(false) }
            androidx.activity.compose.BackHandler(pages.isNotEmpty()) { leaving = true }
            if (leaving) AlertDialog({ leaving = false }, title = { Text("Discard ${pages.size} page(s)?") },
                confirmButton = { TextButton({ pages.forEach { it.delete() }; finish() }) { Text("Discard") } },
                dismissButton = { TextButton({ leaving = false }) { Text("Keep") } })
            editing?.let { CropScreen(it) }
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
        shooter.shutdown()
        super.onDestroy()
    }
}
