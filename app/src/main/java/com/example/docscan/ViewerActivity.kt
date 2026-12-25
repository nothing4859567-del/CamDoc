package com.example.docscan

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.*

class ViewerActivity : ComponentActivity() {
    private var renderer: PdfRenderer? = null
    private val lock = Any()

    private fun render(n: Int): ImageBitmap? = synchronized(lock) {
        renderer?.openPage(n)?.use { p ->
            val b = Bitmap.createBitmap(1600, 1600 * p.height / p.width, Bitmap.Config.ARGB_8888)
            b.eraseColor(android.graphics.Color.WHITE)
            p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            b.asImageBitmap()
        }
    }

    private fun external(file: File, action: String) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val i = Intent(action).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (action == Intent.ACTION_SEND) i.setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
        else i.setDataAndType(uri, "application/pdf")
        runCatching { startActivity(Intent.createChooser(i, file.name)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val file = File(intent.getStringExtra("path")!!)
        val ratios = runCatching {
            val r = PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))
            renderer = r
            (0 until r.pageCount).map { n -> r.openPage(n).use { it.width.toFloat() / it.height } }
        }.getOrDefault(emptyList())
        val prefs = getSharedPreferences("viewer", MODE_PRIVATE)
        val id = "${file.name}_${file.length()}"

        setContent {
            MaterialTheme(colorScheme = camColors) {
                CamSurface(file.nameWithoutExtension.take(24)) {
                    if (ratios.isEmpty()) Column(Modifier.padding(20.dp)) {
                        Text("Cannot show this PDF. It may be locked.")
                        Button({ external(file, Intent.ACTION_VIEW) }) { Text("Open with another app") }
                    } else {
                        var zoom by remember { mutableStateOf(1f) }
                        var night by remember { mutableStateOf(prefs.getBoolean("night", false)) }
                        var marks by remember { mutableStateOf(prefs.getStringSet("m_$id", emptySet())!!.toSet()) }
                        var list by remember { mutableStateOf(false) }
                        val state = rememberLazyListState(
                            prefs.getInt("p_$id", 0).coerceIn(0, ratios.lastIndex))
                        val scope = rememberCoroutineScope()
                        val page = state.firstVisibleItemIndex
                        LaunchedEffect(page) { prefs.edit().putInt("p_$id", page).apply() }
                        val invert = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
                            -1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f,
                            0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)))

                        Column(Modifier.navigationBarsPadding()) {
                            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                    do {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        if (event.changes.size > 1) {
                                            zoom = (zoom * event.calculateZoom()).coerceIn(1f, 4f)
                                            event.changes.forEach { it.consume() }
                                        }
                                    } while (event.changes.any { it.pressed })
                                }
                            }) {
                                val width = maxWidth * zoom
                                Box(Modifier.horizontalScroll(rememberScrollState())) {
                                    LazyColumn(Modifier.width(width).fillMaxHeight(), state,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(ratios.size) { n ->
                                            val image by produceState<ImageBitmap?>(null, n) {
                                                value = withContext(Dispatchers.IO) { render(n) }
                                            }
                                            Box(Modifier.fillMaxWidth().aspectRatio(ratios[n])
                                                .background(if (night) Color.Black else Color.White), Alignment.Center) {
                                                image?.let {
                                                    Image(it, "Page ${n + 1}", Modifier.fillMaxSize(),
                                                        contentScale = ContentScale.Fit,
                                                        colorFilter = if (night) invert else null)
                                                } ?: CircularProgressIndicator()
                                            }
                                        }
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                                Text("${page + 1}/${ratios.size}")
                                TextButton({
                                    val p = page.toString()
                                    marks = if (p in marks) marks - p else marks + p
                                    prefs.edit().putStringSet("m_$id", marks).apply()
                                }) { Text(if (page.toString() in marks) "★ Saved" else "☆ Mark") }
                                TextButton({ list = true }) { Text("Marks") }
                                TextButton({
                                    night = !night
                                    prefs.edit().putBoolean("night", night).apply()
                                }) { Text(if (night) "Day" else "Night") }
                                TextButton({ external(file, Intent.ACTION_SEND) }) { Text("Share") }
                            }
                        }
                        if (list) AlertDialog(onDismissRequest = { list = false },
                            title = { Text("Bookmarks") },
                            text = {
                                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                                    if (marks.isEmpty()) Text("No bookmarks yet")
                                    marks.map { it.toInt() }.filter { it < ratios.size }.sorted().forEach { n ->
                                        TextButton({
                                            list = false
                                            scope.launch { state.scrollToItem(n) }
                                        }) { Text("Page ${n + 1}") }
                                    }
                                }
                            },
                            confirmButton = { TextButton({ list = false }) { Text("Close") } })
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        synchronized(lock) { renderer?.close(); renderer = null }
        super.onDestroy()
    }
}
