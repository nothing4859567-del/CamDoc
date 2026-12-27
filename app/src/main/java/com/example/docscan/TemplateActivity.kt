package com.example.docscan

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.Locale

private val forms = mapOf(
    "Invoice" to listOf("Your business name", "Customer name", "Items (one per line: name, quantity, price)", "Note"),
    "Resume" to listOf("Full name", "Phone and email", "Address", "Career objective", "Education", "Experience", "Skills"),
    "Study note" to listOf("Subject", "Topic", "Key points (one per line)", "Questions", "Summary"))

private fun money(n: Double) = String.format(Locale.US, "%.2f", n)

private fun build(kind: String, v: List<String>): String {
    if (kind == "Resume") {
        val heads = listOf("CAREER OBJECTIVE", "EDUCATION", "EXPERIENCE", "SKILLS")
        val body = heads.indices.filter { v[it + 3].isNotBlank() }
            .joinToString("") { "\n${heads[it]}\n${v[it + 3]}\n" }
        return "${v[0].uppercase()}\n${v[1]}\n${v[2]}\n$body"
    }
    if (kind == "Study note") {
        val points = v[2].lines().filter { it.isNotBlank() }.joinToString("\n") { "• $it" }
        return "${v[0]}\nTopic: ${v[1]}\nDate: ${stamp().take(10)}\n\nKEY POINTS\n$points\n\nQUESTIONS\n${v[3]}\n\nSUMMARY\n${v[4]}"
    }
    var total = 0.0
    val rows = v[2].lines().filter { it.isNotBlank() }.mapIndexed { n, line ->
        val p = line.split(",").map { it.trim() }
        require(p.size >= 3) { "Line ${n + 1}: write name, quantity, price" }
        val quantity = requireNotNull(p[p.size - 2].toDoubleOrNull()) { "Line ${n + 1}: wrong quantity" }
        val price = requireNotNull(p.last().toDoubleOrNull()) { "Line ${n + 1}: wrong price" }
        total += quantity * price
        "${n + 1}. ${p.dropLast(2).joinToString(", ")}\n    ${p[p.size - 2]} x ${money(price)} = ${money(quantity * price)}"
    }
    require(rows.isNotEmpty()) { "Add at least one item" }
    return "INVOICE\n${v[0]}\nDate: ${stamp().take(10)}\nBill to: ${v[1]}\n\n" +
        rows.joinToString("\n") + "\n\nTOTAL: ${money(total)}\n\n${v[3]}"
}

class TemplateActivity : ComponentActivity() {
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun create(kind: String, values: List<String>) {
        try {
            require(values[0].isNotBlank()) { "Fill the first box" }
            val docs = File(filesDir, "docs").apply { mkdirs() }
            textPdf(build(kind, values), File(docs, "${kind.replace(' ', '_')}_${stamp()}.pdf"))
            toast("Saved to Files")
            finish()
        } catch (e: Exception) { toast(e.message ?: "Failed") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("templates", MODE_PRIVATE)
        setContent {
            MaterialTheme(colorScheme = camColors) {
                CamSurface("Templates") {
                    var kind by remember { mutableStateOf("Invoice") }
                    Column(Modifier.padding(16.dp).navigationBarsPadding().imePadding()
                        .verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            forms.keys.forEach { name -> FilterChip(kind == name, { kind = name }, { Text(name) }) }
                        }
                        key(kind) {
                            val labels = forms.getValue(kind)
                            val values = remember {
                                mutableStateListOf(*labels.indices.map { prefs.getString("$kind$it", "")!! }.toTypedArray())
                            }
                            labels.forEachIndexed { i, label ->
                                OutlinedTextField(values[i], {
                                    values[i] = it
                                    prefs.edit().putString("$kind$i", it).apply()
                                }, Modifier.fillMaxWidth(), label = { Text(label) })
                            }
                            Button({ create(kind, values.toList()) }, Modifier.fillMaxWidth()) { Text("Create PDF") }
                            TextButton({
                                labels.indices.forEach { values[it] = ""; prefs.edit().remove("$kind$it").apply() }
                            }) { Text("Clear") }
                        }
                    }
                }
            }
        }
    }
}
