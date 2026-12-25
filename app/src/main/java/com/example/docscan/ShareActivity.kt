package com.example.docscan

import android.content.ClipData
import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.concurrent.thread

class ShareActivity : ComponentActivity() {
    private var busy by mutableStateOf(false)
    private var done by mutableStateOf("")
    private val docs by lazy { File(filesDir, "docs").apply { mkdirs() } }

    @Suppress("DEPRECATION")
    private fun incoming(): List<Uri> {
        val list = if (intent.action == Intent.ACTION_SEND_MULTIPLE)
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        else listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        return list.filter { it.scheme == "content" && it.authority?.startsWith(packageName) != true }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun image(u: Uri): Bitmap {
        if (Build.VERSION.SDK_INT >= 28)
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, u)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val s = info.size
                val m = maxOf(s.width, s.height)
                if (m > 2000) d.setTargetSize(s.width * 2000 / m, s.height * 2000 / m)
            }
        return contentResolver.openInputStream(u)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 })!!
        }
    }

    private fun save(uris: List<Uri>, pdf: Boolean) {
        busy = true
        thread {
            val r = runCatching {
                if (pdf) uris.forEachIndexed { n, u ->
                    contentResolver.openInputStream(u)!!.use { i ->
                        File(docs, "Shared_${stamp()}_${n + 1}.pdf").outputStream().use { i.copyTo(it) }
                    }
                } else {
                    val doc = PdfDocument()
                    uris.forEachIndexed { n, u ->
                        val b = image(u)
                        val h = 595 * b.height / b.width
                        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, h, n + 1).create())
                        page.canvas.drawBitmap(b, null, RectF(0f, 0f, 595f, h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                        doc.finishPage(page)
                    }
                    File(docs, "Shared_${stamp()}.pdf").outputStream().use { doc.writeTo(it) }
                    doc.close()
                }
            }
            runOnUiThread {
                busy = false
                r.onSuccess { done = "Saved to Files" }.onFailure { toast("Failed: ${it.message}") }
            }
        }
    }

    private fun forward(uris: List<Uri>, screen: Class<*>, tool: String) {
        val next = Intent(this, screen).putExtra("tool", tool)
            .putParcelableArrayListExtra("uris", ArrayList(uris))
        next.clipData = ClipData.newRawUri("shared", uris[0]).apply {
            uris.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        startActivity(next.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uris = incoming()
        val pdf = uris.isNotEmpty() && uris.all { contentResolver.getType(it) == "application/pdf" }
        val images = uris.isNotEmpty() && uris.all { contentResolver.getType(it)?.startsWith("image/") == true }
        setContent {
            MaterialTheme(colorScheme = camColors) {
                CamSurface("Add to Cam Doc") {
                    Column(Modifier.padding(20.dp).fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                        if (!pdf && !images) Text("Share only photos or only PDF files")
                        else {
                            Text("${uris.size} file(s)")
                            Button({ save(uris, pdf) }, Modifier.fillMaxWidth(), enabled = !busy) {
                                Text(if (pdf) "Save to Files" else "Make PDF and save")
                            }
                            if (images) OutlinedButton({ forward(uris, ToolsActivity::class.java, "Image → Word") },
                                Modifier.fillMaxWidth(), enabled = !busy) { Text("Image to Word") }
                            if (pdf && uris.size == 1) OutlinedButton(
                                { forward(uris, PdfToolsActivity::class.java, "Compress") },
                                Modifier.fillMaxWidth(), enabled = !busy) { Text("Compress") }
                            Text(done)
                        }
                    }
                    if (busy) Busy()
                }
            }
        }
    }
}
