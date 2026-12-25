package com.example.docscan

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import java.io.File
import kotlin.concurrent.thread

class OrganizeActivity : ComponentActivity() {
    private var version by mutableStateOf(0)
    private var busy by mutableStateOf(false)
    private val docs by lazy { File(filesDir, "docs").apply { mkdirs() } }
    private val meta by lazy { getSharedPreferences("meta", MODE_PRIVATE) }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private fun id(f: File) = "${f.lastModified()}_${f.length()}"
    private fun tags(f: File) = meta.getString("t_" + id(f), "")!!
    private fun note(f: File) = meta.getString("n_" + id(f), "")!!
    private fun size(dir: File) = "%.1f MB".format(
        dir.walk().filter { it.isFile }.sumOf { it.length() } / 1048576.0)

    private fun merge(list: List<File>) {
        busy = true
        thread {
            val out = File(docs, "Merged_${stamp()}.pdf")
            val r = runCatching {
                PDFMergerUtility().apply {
                    list.forEach { addSource(it) }
                    destinationFileName = out.path
                    mergeDocuments(MemoryUsageSetting.setupMainMemoryOnly())
                }
            }
            runOnUiThread {
                busy = false
                r.onSuccess { version++; toast("Merge hoyeche") }
                    .onFailure { out.delete(); toast("Merge hoy ni: ${it.message}") }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        setContent {
            MaterialTheme(colorScheme = camColors) {
                CamSurface("Organize") {
                    var query by remember { mutableStateOf("") }
                    var tag by remember { mutableStateOf("") }
                    var selected by remember { mutableStateOf(setOf<File>()) }
                    var editing by remember { mutableStateOf<File?>(null) }
                    var confirm by remember { mutableStateOf(false) }
                    val files = remember(version) {
                        docs.walk().filter { it.isFile && it.extension == "pdf" }.toList()
                            .sortedByDescending { it.lastModified() }
                    }
                    val all = remember(version) {
                        files.flatMap { tags(it).split(",") }.map { it.trim() }
                            .filter { it.isNotEmpty() }.distinct().sorted()
                    }
                    val shown = files.filter { f ->
                        (tag.isEmpty() || tags(f).split(",").any { it.trim() == tag }) &&
                            "${f.name} ${tags(f)} ${note(f)}".contains(query, true)
                    }
                    val trashDir = File(filesDir, "trash")

                    LazyColumn(Modifier.padding(horizontal = 16.dp).navigationBarsPadding(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp)) {
                                    Text("Scan: ${files.size} ta, ${size(docs)}")
                                    Text("Recycle bin: ${size(trashDir)}")
                                    Text("Cache: ${size(cacheDir)}")
                                    TextButton({ confirm = true }) { Text("Recycle bin khali koro") }
                                }
                            }
                        }
                        item {
                            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                                label = { Text("Naam, tag ba note khujun") })
                        }
                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(listOf("") + all) { t ->
                                    FilterChip(tag == t, { tag = t }, { Text(t.ifEmpty { "All" }) })
                                }
                            }
                        }
                        if (selected.size > 1) item {
                            Button({ merge(selected.toList()); selected = emptySet() },
                                Modifier.fillMaxWidth(), enabled = !busy) { Text("${selected.size} ta Merge") }
                        }
                        items(shown, key = { it.path }) { f ->
                            Card(Modifier.fillMaxWidth()) {
                                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(f in selected, { on ->
                                        selected = if (on) selected + f else selected - f })
                                    Column(Modifier.weight(1f)) {
                                        Text(f.nameWithoutExtension)
                                        val info = remember(version) { listOf(tags(f), note(f)) }
                                        info.filter { it.isNotEmpty() }.forEach {
                                            Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                                        }
                                    }
                                    TextButton({ editing = f }) { Text("Tag") }
                                }
                            }
                        }
                    }

                    editing?.let { f ->
                        var t by remember(f) { mutableStateOf(tags(f)) }
                        var n by remember(f) { mutableStateOf(note(f)) }
                        AlertDialog(onDismissRequest = { editing = null },
                            title = { Text("Tag ar note") },
                            text = { Column {
                                OutlinedTextField(t, { t = it }, singleLine = true,
                                    label = { Text("Tag (comma diye)") })
                                OutlinedTextField(n, { n = it }, label = { Text("Note") })
                            } },
                            confirmButton = { TextButton({
                                meta.edit().putString("t_" + id(f), t.trim())
                                    .putString("n_" + id(f), n.trim()).apply()
                                editing = null
                                version++
                            }) { Text("Save") } })
                    }
                    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
                        title = { Text("Chirotore muchhe jabe. Sure?") },
                        confirmButton = { TextButton({
                            trashDir.listFiles()?.forEach { it.delete() }
                            confirm = false
                            version++
                        }) { Text("Muchho") } },
                        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } })
                    if (busy) Busy()
                }
            }
        }
    }
}
