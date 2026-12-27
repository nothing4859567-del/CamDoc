package com.example.docscan

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

private val kinds = mapOf(
    "ID" to listOf("national id", "passport", "driving licen", "জাতীয় পরিচয়"),
    "Result" to listOf("marksheet", "mark sheet", "transcript", "gpa", "নম্বরপত্র"),
    "Bill" to listOf("invoice", "bill no", "amount due", "meter no", "বিল"),
    "Receipt" to listOf("receipt", "cash memo", "subtotal", "রসিদ"))

class BatchActivity : ComponentActivity() {
    private var version by mutableStateOf(0)
    private var busy by mutableStateOf(false)
    private var undo by mutableStateOf(listOf<Pair<File, File>>())
    private val docs by lazy { File(filesDir, "docs").apply { mkdirs() } }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun plan(files: List<File>, prefix: String): List<Pair<File, File>> {
        val clean = prefix.replace(Regex("[\\\\/:*?\"<>|.]"), "_").trim().ifEmpty { "Doc" }
        val taken = docs.walk().filter { it.isFile }.map { it.nameWithoutExtension }.toMutableSet()
        var n = 1
        return files.sortedBy { it.lastModified() }.map { f ->
            val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(f.lastModified()))
            var name: String
            do { name = "${date}_${clean}_${n++}" } while (name in taken)
            taken.add(name)
            f to File(f.parentFile, "$name.pdf")
        }
    }

    private fun move(from: File, to: File): Boolean {
        if (to.exists() || !from.renameTo(to)) return false
        File(filesDir, "text/${from.nameWithoutExtension}.txt")
            .renameTo(File(filesDir, "text/${to.nameWithoutExtension}.txt"))
        val prefs = getSharedPreferences("pins", MODE_PRIVATE)
        val pins = prefs.getStringSet("p", emptySet())!!
        if (from.name in pins) prefs.edit().putStringSet("p", pins - from.name + to.name).apply()
        return true
    }

    private fun text(f: File): String {
        val full = File(filesDir, "text/${f.nameWithoutExtension}.txt")
        val saved = File(filesDir, "index/${f.lastModified()}_${f.length()}.txt")
        if (full.exists()) return full.readText()
        if (saved.exists()) return saved.readText()
        return ocr(this) { read -> pages(f) { n, b -> if (n == 0) read(b) } }
            .also { saved.parentFile!!.mkdirs(); saved.writeText(it) }
    }

    private fun tag(files: List<File>) {
        busy = true
        thread {
            val meta = getSharedPreferences("meta", MODE_PRIVATE)
            var done = 0
            files.forEach { f ->
                runCatching {
                    val t = text(f).lowercase()
                    val found = kinds.filter { (_, words) -> words.any { it in t } }.keys
                    if (found.isNotEmpty()) {
                        val key = "t_${f.lastModified()}_${f.length()}"
                        val old = meta.getString(key, "")!!.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                        meta.edit().putString(key, (old + found).distinct().joinToString(", ")).apply()
                        done++
                    }
                }
            }
            runOnUiThread { busy = false; version++; toast("$done of ${files.size} files tagged") }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = camColors) {
                CamSurface("Batch rename & tag") {
                    var prefix by remember { mutableStateOf("") }
                    var selected by remember { mutableStateOf(setOf<File>()) }
                    var preview by remember { mutableStateOf(listOf<Pair<File, File>>()) }
                    val files = remember(version) {
                        docs.walk().filter { it.isFile && it.extension == "pdf" }.toList()
                            .sortedByDescending { it.lastModified() }
                    }
                    LazyColumn(Modifier.padding(horizontal = 16.dp).navigationBarsPadding().imePadding(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            OutlinedTextField(prefix, { prefix = it }, Modifier.fillMaxWidth(), singleLine = true,
                                label = { Text("Name, e.g. Office") })
                        }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button({ preview = plan(selected.toList(), prefix) },
                                    enabled = selected.isNotEmpty() && !busy) { Text("Rename") }
                                OutlinedButton({ tag(selected.toList()) },
                                    enabled = selected.isNotEmpty() && !busy) { Text("Auto tag") }
                                TextButton({ selected = if (selected.size == files.size) emptySet() else files.toSet() }) {
                                    Text("All") }
                            }
                            if (undo.isNotEmpty()) TextButton({
                                undo.forEach { (old, new) -> move(new, old) }
                                undo = emptyList(); selected = emptySet(); version++
                            }) { Text("Undo rename") }
                        }
                        items(files, key = { it.path }) { f ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(f in selected, { on -> selected = if (on) selected + f else selected - f })
                                Text(f.nameWithoutExtension)
                            }
                        }
                    }
                    if (preview.isNotEmpty()) AlertDialog(onDismissRequest = { preview = emptyList() },
                        title = { Text("Rename ${preview.size} files?") },
                        text = { LazyColumn(Modifier.heightIn(max = 320.dp)) {
                            items(preview) { (old, new) ->
                                Text("${old.nameWithoutExtension}\n→ ${new.nameWithoutExtension}\n") }
                        } },
                        confirmButton = { TextButton({
                            undo = preview.filter { (old, new) -> move(old, new) }
                            preview = emptyList(); selected = emptySet(); version++
                        }) { Text("Rename") } },
                        dismissButton = { TextButton({ preview = emptyList() }) { Text("Cancel") } })
                    if (busy) Busy()
                }
            }
        }
    }
}
