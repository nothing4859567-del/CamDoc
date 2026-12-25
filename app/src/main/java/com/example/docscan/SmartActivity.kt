package com.example.docscan

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

private val rules = listOf(
    "ID" to listOf("national id", "passport", "driving licen", "date of birth", "জাতীয় পরিচয়"),
    "Result" to listOf("marksheet", "mark sheet", "transcript", "gpa", "examination", "নম্বরপত্র"),
    "Bill" to listOf("invoice", "bill no", "electricity", "amount due", "meter no", "বিল"),
    "Receipt" to listOf("receipt", "cash memo", "subtotal", "রসিদ"))

private fun category(text: String): String {
    val t = text.lowercase()
    return rules.firstOrNull { (_, words) -> words.any { it in t } }?.first ?: "Other"
}

class SmartActivity : ComponentActivity() {
    private var texts by mutableStateOf(mapOf<String, String>())
    private var status by mutableStateOf("")

    private fun firstPage(f: File) = ocr(applicationContext) { read ->
        ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r -> r.openPage(0).use { p ->
                val b = Bitmap.createBitmap(1500, 1500 * p.height / p.width, Bitmap.Config.ARGB_8888)
                b.eraseColor(android.graphics.Color.WHITE)
                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                read(b)
                b.recycle()
            } }
        }
    }

    private fun index(files: List<File>) = thread {
        val cache = File(filesDir, "index").apply { mkdirs() }
        files.forEachIndexed { n, f ->
            if (isDestroyed) return@thread
            runOnUiThread { status = "Reading ${n + 1}/${files.size}" }
            val text = runCatching {
                val full = File(filesDir, "text/${f.nameWithoutExtension}.txt")
                val saved = File(cache, "${f.lastModified()}_${f.length()}.txt")
                when {
                    full.exists() -> full.readText()
                    saved.exists() -> saved.readText()
                    else -> firstPage(f).also { saved.writeText(it) }
                }
            }.getOrDefault("")
            runOnUiThread { texts = texts + (f.path to text) }
        }
        runOnUiThread { status = "" }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val files = File(filesDir, "docs").walk().filter { it.isFile && it.extension == "pdf" }
            .toList().sortedByDescending { it.lastModified() }
        index(files)
        setContent {
            MaterialTheme(colorScheme = camColors) {
                CamSurface("Smart search") {
                    var query by remember { mutableStateOf("") }
                    var kind by remember { mutableStateOf("All") }
                    var days by remember { mutableStateOf(0) }
                    val since = if (days == 0) 0L else System.currentTimeMillis() - days * 86400000L
                    val shown = files.filter { f ->
                        val text = texts[f.path]
                        f.lastModified() >= since &&
                            (kind == "All" || text != null && category(text) == kind) &&
                            (f.name.contains(query, true) || text?.contains(query, true) == true)
                    }
                    LazyColumn(Modifier.padding(horizontal = 16.dp).navigationBarsPadding(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(),
                                singleLine = true, label = { Text("Search inside documents") })
                        }
                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(listOf("All", "ID", "Result", "Bill", "Receipt", "Other")) { name ->
                                    FilterChip(kind == name, { kind = name }, { Text(name) })
                                }
                            }
                        }
                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(listOf(0 to "Any time", 1 to "24 hours", 7 to "7 days", 30 to "30 days")) { (n, name) ->
                                    FilterChip(days == n, { days = n }, { Text(name) })
                                }
                            }
                        }
                        item { Text(status.ifEmpty { "${shown.size} documents" }) }
                        items(shown, key = { it.path }) { f ->
                            Card(Modifier.fillMaxWidth().clickable {
                                startActivity(Intent(this@SmartActivity, ViewerActivity::class.java)
                                    .putExtra("path", f.path))
                            }) {
                                Column(Modifier.padding(14.dp)) {
                                    Text(f.nameWithoutExtension)
                                    Text((texts[f.path]?.let { category(it) } ?: "...") + "  •  " +
                                        SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date(f.lastModified())),
                                        style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
