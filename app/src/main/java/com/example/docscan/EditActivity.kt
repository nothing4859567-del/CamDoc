package com.example.docscan

import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.os.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File

data class Page(val index: Int, val turn: Int, val image: Bitmap)

class EditActivity : ComponentActivity() {
    private val list = mutableStateListOf<Page>()

    private fun save(file: File) {
        try {
            val target = File(file.parentFile, "${file.nameWithoutExtension}_edit_${stamp()}.pdf")
            PDDocument.load(file).use { src -> PDDocument().use { out ->
                list.forEach {
                    val p = out.importPage(src.getPage(it.index))
                    p.rotation = (p.rotation + it.turn) % 360
                }
                out.save(target)
            } }
            Toast.makeText(this, "Notun copy save hoyeche", Toast.LENGTH_LONG).show()
            finish()
        } catch (e: Exception) { Toast.makeText(this, "Save hoy ni", Toast.LENGTH_LONG).show() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        val file = File(intent.getStringExtra("path")!!)
        runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { r ->
                    for (n in 0 until r.pageCount) r.openPage(n).use { p ->
                        val b = Bitmap.createBitmap(300, 300 * p.height / p.width, Bitmap.Config.ARGB_8888)
                        b.eraseColor(android.graphics.Color.WHITE)
                        p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        list.add(Page(n, 0, b))
                    }
                }
            }
        }
        setContent {
            MaterialTheme(colorScheme = camColors) {
                CamSurface(intent.getStringExtra("tool") ?: "Edit") {
                    Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            itemsIndexed(list, key = { _, p -> p.index }) { i, page ->
                                val angle by animateFloatAsState(page.turn.toFloat(), label = "turn")
                                Card(Modifier.animateItem().fillMaxWidth()) {
                                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Image(page.image.asImageBitmap(), null, Modifier.size(100.dp).rotate(angle))
                                        TextButton({ if (i > 0) list.add(i - 1, list.removeAt(i)) }) { Text("↑") }
                                        TextButton({ if (i < list.lastIndex) list.add(i + 1, list.removeAt(i)) }) { Text("↓") }
                                        TextButton({ list[i] = page.copy(turn = page.turn + 90) }) { Text("⟳") }
                                        TextButton({ if (list.size > 1) list.removeAt(i) }) { Text("Delete") }
                                    }
                                }
                            }
                        }
                        Button({ save(file) }, Modifier.fillMaxWidth(), enabled = list.isNotEmpty()) { Text("Save") }
                    }
                }
            }
        }
    }
}
