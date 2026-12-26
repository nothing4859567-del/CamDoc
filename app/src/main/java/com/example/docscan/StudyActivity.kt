package com.example.docscan

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.concurrent.thread
import org.json.JSONArray

private fun summarize(text: String): String {
    val sentences = text.split(Regex("\n\\s*\n|(?<=[.!?।])\\s+"))
        .map { it.replace('\n', ' ').trim() }.filter { it.length > 25 }
    fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.length > 3 }
    val count = sentences.flatMap { words(it) }.groupingBy { it }.eachCount()
    val best = sentences.indices.sortedByDescending { i ->
        val w = words(sentences[i])
        if (w.isEmpty()) 0.0 else w.sumOf { count[it] ?: 0 }.toDouble() / w.size
    }.take(10).sorted()
    return best.joinToString("\n\n") { "• " + sentences[it] }
}

private fun cardsFrom(text: String) = text.lines().mapNotNull { line ->
    val parts = line.split(Regex(":| - | – "), limit = 2).map { it.trim() }
    if (parts.size == 2 && parts[0].length in 2..60 && parts[1].length > 3) parts[0] to parts[1] else null
}

class StudyActivity : ComponentActivity() {
    private var busy by mutableStateOf(false)
    private var summary by mutableStateOf("")
    private var cards by mutableStateOf(listOf<Pair<String, String>>())
    private val prefs by lazy { getSharedPreferences("study", MODE_PRIVATE) }

    private val pick = registerForActivityResult(GalleryPick()) { list ->
        list.firstOrNull()?.let { read(it) }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun store(list: List<Pair<String, String>>) {
        cards = list
        val json = JSONArray()
        list.forEach { json.put(JSONArray().put(it.first).put(it.second)) }
        prefs.edit().putString("cards", json.toString()).apply()
    }

    private fun read(uri: Uri) {
        busy = true
        thread {
            val r = runCatching {
                val input = File(cacheDir, "study.pdf")
                contentResolver.openInputStream(uri)!!.use { i -> input.outputStream().use { i.copyTo(it) } }
                ocr(this) { feed -> pages(input) { _, b -> feed(b) } }
            }
            runOnUiThread {
                busy = false
                r.onSuccess { text ->
                    summary = summarize(text)
                    prefs.edit().putString("summary", summary).apply()
                    val found = cardsFrom(text)
                    store((cards + found).distinct())
                    toast("${found.size} cards found")
                }.onFailure { toast("Failed: ${it.message}") }
            }
        }
    }

    private fun export() {
        try {
            val f = File(cacheDir, "summary.pdf")
            textPdf(summary, f)
            deliver(f)
        } catch (e: Exception) { toast("Failed: ${e.message}") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        summary = prefs.getString("summary", "")!!
        val json = JSONArray(prefs.getString("cards", "[]"))
        cards = (0 until json.length()).map { json.getJSONArray(it).let { c -> c.getString(0) to c.getString(1) } }

        setContent {
            MaterialTheme(colorScheme = camColors) {
                CamSurface("Study mode") {
                    var tab by remember { mutableStateOf(0) }
                    var index by remember { mutableStateOf(0) }
                    var back by remember { mutableStateOf(false) }
                    var adding by remember { mutableStateOf(false) }
                    Column(Modifier.padding(16.dp).navigationBarsPadding()) {
                        Button({ pick.launch(arrayOf("application/pdf")) }, Modifier.fillMaxWidth(),
                            enabled = !busy) { Text("Choose note PDF") }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(tab == 0, { tab = 0 }, { Text("Summary") })
                            FilterChip(tab == 1, { tab = 1 }, { Text("Flashcards (${cards.size})") })
                        }
                        if (tab == 0) {
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                                Text(summary.ifEmpty { "No summary yet" })
                            }
                            if (summary.isNotEmpty()) Button({ export() }) { Text("Save as PDF") }
                        } else {
                            val i = index.coerceIn(0, maxOf(0, cards.lastIndex))
                            val card = cards.getOrNull(i)
                            Card(Modifier.weight(1f).fillMaxWidth().clickable { back = !back }) {
                                Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
                                    Text(card?.let { if (back) it.second else it.first } ?: "No cards yet",
                                        textAlign = TextAlign.Center,
                                        style = MaterialTheme.typography.headlineSmall)
                                }
                            }
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                                TextButton({ index = i - 1; back = false }, enabled = i > 0) { Text("Prev") }
                                TextButton({ index = i + 1; back = false }, enabled = i < cards.lastIndex) { Text("Next") }
                                TextButton({ adding = true }) { Text("Add") }
                                TextButton({ store(cards.filterIndexed { n, _ -> n != i }); back = false },
                                    enabled = card != null) { Text("Delete") }
                            }
                        }
                    }
                    if (adding) {
                        var question by remember { mutableStateOf("") }
                        var answer by remember { mutableStateOf("") }
                        AlertDialog(onDismissRequest = { adding = false },
                            title = { Text("New card") },
                            text = { Column {
                                OutlinedTextField(question, { question = it }, label = { Text("Question") })
                                OutlinedTextField(answer, { answer = it }, label = { Text("Answer") })
                            } },
                            confirmButton = { TextButton({
                                store(cards + (question.trim() to answer.trim()))
                                index = cards.lastIndex
                                adding = false
                            }, enabled = question.isNotBlank() && answer.isNotBlank()) { Text("Save") } })
                    }
                    if (busy) Busy()
                }
            }
        }
    }
}
