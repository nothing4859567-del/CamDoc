package com.example.docscan

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.*
import kotlin.concurrent.thread

@Composable
fun Busy() {
    AlertDialog({}, {}, title = { Text("Kaj cholche...") }, text = { LinearProgressIndicator() })
}

private val backing = AtomicBoolean(false)

fun canWrite(c: Context) = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
    else c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

fun autoBackup(c: Context) {
    if (!c.getSharedPreferences("auto", 0).getBoolean("on", false) || !canWrite(c)) return
    val docs = File(c.filesDir, "docs")
    val files = docs.walk().filter { it.isFile }.toList()
    if (files.isEmpty() || !backing.compareAndSet(false, true)) return
    val id = "auto_" + c.packageManager.getPackageInfo(c.packageName, 0).firstInstallTime
    thread {
        runCatching {
            val dir = File(Environment.getExternalStorageDirectory(), "CamDoc/Backup").apply { mkdirs() }
            val tmp = File(dir, "$id.tmp")
            ZipOutputStream(tmp.outputStream()).use { z ->
                files.forEach { f ->
                    z.putNextEntry(ZipEntry(f.relativeTo(docs).path))
                    f.inputStream().use { it.copyTo(z) }
                }
            }
            val out = File(dir, "${id}_${stamp().substring(0, 10)}.zip")
            out.delete()
            tmp.renameTo(out)
            dir.listFiles()!!.filter { it.name.startsWith(id) && it.extension == "zip" }
                .sortedByDescending { it.name }.drop(5).forEach { it.delete() }
        }
        backing.set(false)
    }
}

class PlusActivity : ComponentActivity() {
    private var busy by mutableStateOf(false)
    private var tool = ""

    private val pick = registerForActivityResult(GalleryPick()) { list ->
        if (list.isEmpty()) finish() else run(list)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun image(u: Uri): Bitmap {
        if (Build.VERSION.SDK_INT >= 28)
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, u)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val s = info.size
                val m = maxOf(s.width, s.height)
                if (m > 1600) d.setTargetSize(s.width * 1600 / m, s.height * 1600 / m)
            }
        return contentResolver.openInputStream(u)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 })!!
        }
    }

    private fun sized(u: Uri, w: Int, h: Int, crop: Boolean): File {
        val src = image(u)
        val x = w.toFloat() / src.width
        val y = h.toFloat() / src.height
        val s = if (crop) maxOf(x, y) else minOf(x, y)
        val dw = src.width * s
        val dh = src.height * s
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            drawColor(Color.WHITE)
            drawBitmap(src, null, RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2),
                Paint(Paint.FILTER_BITMAP_FLAG))
        }
        var quality = 95
        var bytes: ByteArray
        do {
            bytes = ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
            quality -= 5
        } while (bytes.size > 100_000 && quality > 20)
        return File(cacheDir, "sized.jpg").apply { writeBytes(bytes) }
    }

    private fun collage(list: List<Uri>): File {
        val doc = PdfDocument()
        list.chunked(4).forEachIndexed { n, four ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, n + 1).create())
            four.forEachIndexed { i, u ->
                val b = image(u)
                val s = minOf(270f / b.width, 395f / b.height)
                val cx = 155f + (i % 2) * 285
                val cy = 215f + (i / 2) * 412
                page.canvas.drawBitmap(b, null, RectF(cx - b.width * s / 2, cy - b.height * s / 2,
                    cx + b.width * s / 2, cy + b.height * s / 2), Paint(Paint.FILTER_BITMAP_FLAG))
            }
            doc.finishPage(page)
        }
        return write(doc)
    }

    private fun gray(u: Uri): File {
        val input = File(cacheDir, "gray_in.pdf")
        contentResolver.openInputStream(u)!!.use { i -> input.outputStream().use { i.copyTo(it) } }
        val doc = PdfDocument()
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) }
        pages(input) { n, b ->
            val h = 595 * b.height / b.width
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, h, n + 1).create())
            page.canvas.drawBitmap(b, null, RectF(0f, 0f, 595f, h.toFloat()), paint)
            doc.finishPage(page)
        }
        return write(doc)
    }

    private fun write(doc: PdfDocument): File {
        val f = File(cacheDir, "plus.pdf")
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        return f
    }

    private fun run(list: List<Uri>) {
        busy = true
        thread {
            val r = runCatching {
                when (tool) {
                    "Chakri photo" -> sized(list[0], 300, 300, true)
                    "Chakri signature" -> sized(list[0], 300, 80, false)
                    "Collage" -> collage(list)
                    else -> gray(list[0])
                }
            }
            runOnUiThread {
                busy = false
                r.onSuccess { deliver(it); finish() }.onFailure { toast("Hoy ni: ${it.message}") }
            }
        }
    }

    private fun allow() {
        if (Build.VERSION.SDK_INT >= 30) startActivity(Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        else requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tool = intent.getStringExtra("tool") ?: ""
        if (tool != "Auto backup" && savedInstanceState == null)
            pick.launch(arrayOf(if (tool == "PDF grayscale") "application/pdf" else "image/*"))
        val prefs = getSharedPreferences("auto", 0)
        setContent {
            MaterialTheme(colorScheme = camColors) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().padding(20.dp)) {
                        Text(tool, style = MaterialTheme.typography.headlineSmall)
                        if (tool == "Auto backup") {
                            var on by remember { mutableStateOf(prefs.getBoolean("on", false)) }
                            Switch(on, {
                                on = it
                                prefs.edit().putBoolean("on", it).apply()
                                if (it && !canWrite(this@PlusActivity)) allow() else autoBackup(this@PlusActivity)
                            })
                            Text("Backup jabe CamDoc/Backup folder e. Ei ZIP lock kora na.")
                        }
                        if (busy) Busy()
                    }
                }
            }
        }
    }
}
