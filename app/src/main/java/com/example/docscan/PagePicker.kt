package com.example.docscan

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun PagePicker(uri: Uri, tool: String, close: () -> Unit, done: (String) -> Unit) {
    val context = LocalContext.current
    val lock = remember { Any() }
    val renderer = remember(uri) {
        runCatching {
            val f = File(context.cacheDir, "picker.pdf")
            context.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
            PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY))
        }.getOrNull()
    }
    var closed by remember(uri) { mutableStateOf(false) }
    DisposableEffect(uri) { onDispose { synchronized(lock) { closed = true; renderer?.close() } } }
    var chosen by remember(uri) { mutableStateOf(listOf<Int>()) }

    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                Text(tool, style = MaterialTheme.typography.titleLarge)
                Text(when (tool) {
                    "Delete pages" -> "Tap the pages to delete"
                    "Rotate" -> "Tap pages to rotate, or none for all"
                    else -> "Tap pages in the new order"
                }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (renderer == null) Text("Cannot open this PDF. It may be locked.", Modifier.weight(1f))
                else LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.weight(1f).padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(renderer.pageCount) { n ->
                        val image by produceState<ImageBitmap?>(null, n) {
                            value = withContext(Dispatchers.IO) {
                                synchronized(lock) {
                                    if (closed) null else renderer.openPage(n).use { p ->
                                        val b = Bitmap.createBitmap(300, 300 * p.height / p.width, Bitmap.Config.ARGB_8888)
                                        b.eraseColor(android.graphics.Color.WHITE)
                                        p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                        b.asImageBitmap()
                                    }
                                }
                            }
                        }
                        val order = chosen.indexOf(n)
                        Surface(Modifier.clickable { chosen = if (order >= 0) chosen - n else chosen + n },
                            shape = MaterialTheme.shapes.small, shadowElevation = 3.dp,
                            border = if (order >= 0) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else null) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.fillMaxWidth().height(140.dp), Alignment.Center) {
                                    image?.let { Image(it, "Page ${n + 1}", Modifier.fillMaxSize()) }
                                }
                                Text(if (order >= 0) "Page ${n + 1}  •  #${order + 1}" else "Page ${n + 1}",
                                    Modifier.padding(6.dp), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(close, Modifier.weight(1f)) { Text("Cancel") }
                    Button({ done(chosen.joinToString(",") { "${it + 1}" }) }, Modifier.weight(1f),
                        enabled = renderer != null && (chosen.isNotEmpty() || tool == "Rotate")) { Text("Apply") }
                }
            }
        }
    }
}
