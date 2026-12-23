package com.example.docscan

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.*
import androidx.compose.animation.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
private fun Tile(label: String, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().pop().clickable(onClick = onClick), shape = RoundedCornerShape(22.dp)) {
        Text(label, Modifier.padding(20.dp), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun FlowTools() {
    val context = LocalContext.current
    var uris by remember { mutableStateOf(listOf<Uri>()) }
    var chosen by remember { mutableStateOf<String?>(null) }
    var value by remember { mutableStateOf("") }
    var more by remember { mutableStateOf(false) }
    val got: (List<Uri>) -> Unit = { if (it.isNotEmpty()) { uris = it; chosen = null; value = "" } }
    val photos = rememberLauncherForActivityResult(GalleryPick(), got)
    val files = rememberLauncherForActivityResult(GalleryPick(), got)
    val step = if (uris.isEmpty()) 1 else if (chosen == null) 2 else 3
    fun back() { if (chosen != null) chosen = null else uris = emptyList() }
    BackHandler(step > 1) { back() }

    fun start(screen: Class<*>, tool: String) = context.startActivity(Intent(context, screen)
        .putExtra("tool", tool).putExtra("value", value)
        .putParcelableArrayListExtra("uris", ArrayList(uris)))

    fun related(): List<Pair<String, Class<*>>> {
        val c = ToolsActivity::class.java
        val m = MoreActivity::class.java
        val p = PdfToolsActivity::class.java
        val type = uris.firstOrNull()?.let { context.contentResolver.getType(it) } ?: ""
        fun of(screen: Class<*>, vararg names: String) = names.map { it to screen }
        return when {
            type.startsWith("image/") ->
                of(c, "Image → PDF", "Image → Word", "Image → Text", "Image → JPG", "Image → PNG", "Image → WEBP") +
                    (if (uris.size == 1) of(c, "Blur repair") + of(m, "Magic Color", "Grayscale", "B&W", "Business card")
                    else emptyList()) + (if (uris.size == 2) of(m, "ID card") else emptyList())
            type == "application/pdf" ->
                if (uris.size > 1) of(p, "Merge")
                else of(p, "Compress", "Reorder / Extract", "Delete pages", "Split", "Rotate", "Lock", "Unlock",
                    "Page number", "Watermark") + of(c, "PDF → Word", "PDF → Text", "PDF → JPG")
            else -> of(c, "Word/PPT → PDF")
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text(listOf("1  File nin", "2  Ki korben?", "3  Option")[step - 1],
            style = MaterialTheme.typography.headlineSmall)
        LinearProgressIndicator({ step / 3f }, Modifier.fillMaxWidth().padding(vertical = 12.dp))
        if (step > 1) TextButton({ back() }) { Text("‹ Back  (${uris.size} file)") }
        AnimatedContent(step, label = "step",
            transitionSpec = { (slideInHorizontally { it / 3 } + fadeIn()) togetherWith fadeOut() }) { s ->
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                when (s) {
                    1 -> {
                        Tile("Photo (Gallery)") { photos.launch(arrayOf("image/*")) }
                        val office = "application/vnd.openxmlformats-officedocument."
                        Tile("PDF / Word / PPT") { files.launch(arrayOf("application/pdf",
                            office + "wordprocessingml.document", office + "presentationml.presentation")) }
                        TextButton({ more = !more }) { Text(if (more) "Kom dekhao" else "Aro tool") }
                        if (more) {
                            val e = ExtraActivity::class.java
                            val st = StudioActivity::class.java
                            (listOf("Photo Editor", "QR banao", "PDF → Long image").map { it to st } +
                                listOf("QR / Barcode", "Signature boshao", "Passport MRZ", "Receipt jog koro",
                                    "Expense CSV export", "Text → PDF", "Backup", "Restore").map { it to e })
                                .forEach { (name, screen) -> Tile(name) {
                                    context.startActivity(Intent(context, screen).putExtra("tool", name)) } }
                        }
                    }
                    2 -> related().forEach { (name, _) -> Tile(name) { chosen = name } }
                    else -> {
                        val name = chosen ?: ""
                        Text(name, style = MaterialTheme.typography.titleLarge)
                        if (name in listOf("Reorder / Extract", "Delete pages", "Rotate", "Lock", "Unlock", "Watermark"))
                            OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), singleLine = true,
                                label = { Text("Page (3,1,5-7) / password / watermark") })
                        Button({ related().find { it.first == name }?.let { start(it.second, name) } },
                            Modifier.fillMaxWidth()) { Text("Shuru koro") }
                    }
                }
            }
        }
    }
}
