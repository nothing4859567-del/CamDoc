package com.example.docscan

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.*
import android.print.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.animation.*
import androidx.compose.ui.text.input.PasswordVisualTransformation
import android.content.ClipData
import android.content.ClipboardManager
import kotlin.concurrent.thread
import androidx.core.content.FileProvider
import com.google.mlkit.vision.documentscanner.*
import java.io.*
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.*

class Tool(val icon: String, val name: String, val screen: Class<*>)

class MainActivity : ComponentActivity() {
    companion object { var unlocked = false }
    private var folder by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var result by mutableStateOf<String?>(null)
    private fun textFile(f: File) = File(File(filesDir, "text").apply { mkdirs() }, f.nameWithoutExtension + ".txt")
    private fun folders() = dir.listFiles()?.filter { it.isDirectory }?.map { it.name }?.sorted() ?: emptyList()
    private fun prefs() = getSharedPreferences("pins", MODE_PRIVATE)

    private fun read(f: File) {
        busy = true
        thread {
            val r = runCatching { ocr(applicationContext, f).also { textFile(f).writeText(it) } }
            runOnUiThread {
                busy = false
                r.onSuccess { result = it }.onFailure { toast("OCR hoy ni") }
            }
        }
    }

    private val dir by lazy { File(filesDir, "docs").apply { mkdirs() } }
    private var docs by mutableStateOf(listOf<File>())

    private fun refresh() {
        docs = dir.walk().filter { it.isFile && it.extension == "pdf" }
            .toList().let { all ->
                val pins = prefs().getStringSet("p", emptySet())!!
                all.sortedWith(compareByDescending<File> { it.name in pins }.thenByDescending { it.lastModified() })
            }
    }
    private var recent by mutableStateOf(listOf<String>())
    private fun recentPrefs() = getSharedPreferences("recent", MODE_PRIVATE)
    private fun open(f: File) {
        recent = (listOf(f.path) + recent.filter { it != f.path }).take(6)
        recentPrefs().edit().putString("r", recent.joinToString("\n")).apply()
        send(f, Intent.ACTION_VIEW)
    }
    override fun onResume() {
        super.onResume(); refresh()
        recent = recentPrefs().getString("r", "")!!.lines()
    }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private val scanned = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val uri = GmsDocumentScanningResult.fromActivityResultIntent(r.data)?.pdf?.uri
        if (uri != null) try {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            contentResolver.openInputStream(uri)!!.use { i ->
                File(File(dir, folder), "Scan_$stamp.pdf").outputStream().use { i.copyTo(it) } }
            refresh()
        } catch (e: Exception) { toast("Save hoy ni") }
    }

    private fun scan() {
        val options = GmsDocumentScannerOptions.Builder().setGalleryImportAllowed(true)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).build()
        GmsDocumentScanning.getClient(options).getStartScanIntent(this)
            .addOnSuccessListener { scanned.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener { toast("Scanner chalu hoy ni") }
    }

    private fun send(f: File, action: String) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
        val i = Intent(action).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (action == Intent.ACTION_SEND) i.setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
        else i.setDataAndType(uri, "application/pdf")
        try { startActivity(Intent.createChooser(i, f.name)) } catch (e: Exception) { toast("App paoa jay ni") }
    }

    private fun print(f: File) {
        getSystemService(PrintManager::class.java).print(f.name, object : PrintDocumentAdapter() {
            override fun onLayout(a: PrintAttributes?, b: PrintAttributes?, c: CancellationSignal?,
                                  done: PrintDocumentAdapter.LayoutResultCallback, x: Bundle?) {
                done.onLayoutFinished(PrintDocumentInfo.Builder(f.name).build(), true)
            }
            override fun onWrite(r: Array<out PageRange>?, out: ParcelFileDescriptor, c: CancellationSignal?,
                                 done: PrintDocumentAdapter.WriteResultCallback) {
                try {
                    FileOutputStream(out.fileDescriptor).use { o -> f.inputStream().use { it.copyTo(o) } }
                    done.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) { done.onWriteFailed(e.message) }
            }
        }, null)
    }

    private fun thumb(f: File): ImageBitmap? = runCatching {
        ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r -> r.openPage(0).use { p ->
                val b = Bitmap.createBitmap(150, 200, Bitmap.Config.ARGB_8888)
                b.eraseColor(android.graphics.Color.WHITE)
                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                b.asImageBitmap()
            } }
        }
    }.getOrNull()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = camColors) {
            var open by remember { mutableStateOf(unlocked || prefs().getString("pin", "") == "") }
            if (open) App() else Surface(Modifier.fillMaxSize()) {
                var pin by remember { mutableStateOf("") }
                Column(Modifier.padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                    OutlinedTextField(pin, { pin = it }, singleLine = true, label = { Text("PIN") },
                        visualTransformation = PasswordVisualTransformation())
                    Button({
                        if (pin == prefs().getString("pin", "")) { unlocked = true; open = true }
                        else toast("Bhul PIN")
                    }) { Text("Unlock") }
                }
            }
        } }
    }

    @Composable
    private fun App() {
        Splash()
        var tab by remember { mutableStateOf(0) }
        Scaffold(bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.Home, null) }, label = { Text("Files") })
                NavigationBarItem(false, { scan() }, { Icon(Icons.Default.Add, null) }, label = { Text("Scan") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.Build, null) }, label = { Text("Tools") })
            }
        }) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) { AnimatedContent(tab, transitionSpec = { (fadeIn() + slideInHorizontally { if (targetState > initialState) it / 4 else -it / 4 }) togetherWith fadeOut() }, label = "tab") { if (it == 0) Files() else FlowTools() } }
        }
    }

    @Composable
    private fun Files() {
        var query by remember { mutableStateOf("") }
        var renaming by remember { mutableStateOf<File?>(null) }
        var moving by remember { mutableStateOf<File?>(null) }
        var newFolder by remember { mutableStateOf<String?>(null) }
        var newPin by remember { mutableStateOf<String?>(null) }
        val shown = docs.filter {
            (folder.isEmpty() || it.parentFile?.name == folder) &&
                (it.name.contains(query, true) ||
                    textFile(it).let { t -> t.exists() && t.readText().contains(query, true) })
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Cam Doc", Modifier.weight(1f).padding(vertical = 12.dp),
                    style = MaterialTheme.typography.headlineMedium)
                TextButton({ startActivity(Intent(this@MainActivity, MoreActivity::class.java)) }) { Text("Manage") }
            }
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                shape = RoundedCornerShape(28.dp), placeholder = { Text("Search") })
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("") + folders()) { n ->
                    FilterChip(folder == n, { folder = n }, { Text(n.ifEmpty { "Shob" }) })
                }
                item { AssistChip({ newFolder = "" }, { Text("+ Folder") }) }
                item { AssistChip({ newPin = "" }, { Text("PIN lock") }) }
            }
            val last = recent.mapNotNull { path -> docs.find { it.path == path } }
            if (query.isEmpty() && last.isNotEmpty()) {
                Text("Recent", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    last.forEach { f ->
                        ElevatedCard(Modifier.width(130.dp).pop().clickable { open(f) }) {
                            Text(f.nameWithoutExtension, Modifier.padding(10.dp), maxLines = 2)
                        }
                    }
                }
            }
            if (shown.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) {
                Text("Kono document nei\nNiche Scan chapun", textAlign = TextAlign.Center)
            }
            LazyColumn(contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(shown, key = { it.path }) { f ->
                    var menu by remember { mutableStateOf(false) }
                    val image by produceState<ImageBitmap?>(null, f.path, f.lastModified()) {
                        value = withContext(Dispatchers.IO) { thumb(f) }
                    }
                    Card(Modifier.animateItem().fillMaxWidth().clickable { open(f) }) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(54.dp, 72.dp).clip(RoundedCornerShape(6.dp)), Alignment.Center) {
                                image?.let { Image(it, null, Modifier.fillMaxSize()) } ?: Text("PDF")
                            }
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(f.nameWithoutExtension, maxLines = 2)
                                Text("${f.length() / 1024} KB", style = MaterialTheme.typography.bodySmall)
                            }
                            Box {
                                TextButton({ menu = true }) { Icon(Icons.Default.MoreVert, "Menu") }
                                DropdownMenu(menu, { menu = false }) {
                                    listOf("Edit", "OCR", "Share", "Print", "Rename", "Move", "Delete").forEach { a ->
                                        DropdownMenuItem({ Text(a) }, {
                                            menu = false
                                            when (a) {
                                                "Edit" -> startActivity(Intent(this@MainActivity, EditActivity::class.java).putExtra("path", f.path))
                                                "OCR" -> read(f)
                                                "Move" -> moving = f
                                                "Share" -> send(f, Intent.ACTION_SEND)
                                                "Print" -> print(f)
                                                "Rename" -> renaming = f
                                                else -> { trash(this@MainActivity, f); refresh(); toast("Recycle bin e gelo") }
                                            }
                                        })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (busy) AlertDialog(onDismissRequest = {}, confirmButton = {},
            title = { Text("Lekha porchi...") }, text = { LinearProgressIndicator() })
        result?.let { text ->
            AlertDialog(onDismissRequest = { result = null },
                text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text(text.ifEmpty { "Kono lekha paoa jay ni" }) } },
                confirmButton = { TextButton({
                    getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("OCR", text))
                    result = null
                }) { Text("Copy") } })
        }
        moving?.let { f ->
            AlertDialog(onDismissRequest = { moving = null }, confirmButton = {},
                title = { Text("Kothay niben?") },
                text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                    (listOf("") + folders()).forEach { n ->
                        TextButton({
                            val target = File(File(dir, n), f.name)
                            if (!target.exists()) f.renameTo(target)
                            refresh(); moving = null
                        }) { Text(n.ifEmpty { "Kono folder na" }) }
                    }
                } })
        }
        newFolder?.let { name ->
            AlertDialog(onDismissRequest = { newFolder = null }, title = { Text("Notun folder") },
                text = { OutlinedTextField(name, { newFolder = it }, singleLine = true) },
                confirmButton = { TextButton({
                    val clean = name.replace("/", "_").replace(".", "_").trim()
                    if (clean.isNotEmpty()) { File(dir, clean).mkdirs(); folder = clean }
                    newFolder = null
                }) { Text("Create") } })
        }
        newPin?.let { pin ->
            AlertDialog(onDismissRequest = { newPin = null },
                title = { Text("Notun PIN (khali = lock bondho)") },
                text = { OutlinedTextField(pin, { newPin = it }, singleLine = true) },
                confirmButton = { TextButton({
                    prefs().edit().putString("pin", pin.trim()).apply()
                    unlocked = true; newPin = null
                }) { Text("Save") } })
        }
        renaming?.let { f ->
            var name by remember(f) { mutableStateOf(f.nameWithoutExtension) }
            AlertDialog(onDismissRequest = { renaming = null }, title = { Text("Rename") },
                text = { OutlinedTextField(name, { name = it }, singleLine = true) },
                confirmButton = { TextButton({
                    val clean = name.replace("/", "_").trim()
                    val target = File(f.parentFile, "$clean.pdf")
                    if (clean.isEmpty() || target.exists() || !f.renameTo(target)) toast("Ei naam deya jabe na")
                    else textFile(f).renameTo(textFile(target))
                    refresh(); renaming = null
                }) { Text("Save") } })
        }
    }

    @Composable
    private fun Tools() {
        val c = ToolsActivity::class.java
        val p = PdfToolsActivity::class.java
        val m = MoreActivity::class.java
        val e = ExtraActivity::class.java
        fun t(screen: Class<*>, vararg x: String) = x.map { Tool(it.substringBefore(" "), it.substringAfter(" "), screen) }
        val groups = listOf(
            "Scan & enhance" to t(m, "✨ Magic Color", "⬜ Grayscale", "⚫ B&W", "🪪 ID card", "👤 Business card") +
                t(c, "🩹 Blur repair") + t(StudioActivity::class.java, "🎨 Photo Editor", "🔳 QR banao", "📜 PDF → Long image"),
            "Convert" to t(c, "🖼 Image → PDF", "🖼 Image → JPG", "🖼 Image → PNG", "🖼 Image → WEBP", "🔤 Image → Text",
                "📝 Image → Word", "📤 PDF → JPG", "📃 PDF → Text", "📘 PDF → Word", "📕 Word/PPT → PDF") + t(e, "📄 Text → PDF"),
            "PDF" to t(p, "➕ Merge", "🔀 Reorder / Extract", "🗑 Delete pages", "✂ Split", "🔄 Rotate", "🗜 Compress",
                "🔒 Lock", "🔓 Unlock", "🔢 Page number", "💧 Watermark") + t(e, "✍ Signature boshao"),
            "Smart" to t(e, "🔳 QR / Barcode", "🛂 Passport MRZ", "🧾 Receipt jog koro", "📊 Expense CSV export",
                "💾 Backup", "♻ Restore"))
        LazyVerticalGrid(GridCells.Fixed(3), contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            groups.forEach { (title, list) ->
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(title, style = MaterialTheme.typography.titleMedium) }
                items(list) { tool ->
                    Card(Modifier.height(96.dp).pop().clickable {
                        startActivity(Intent(this@MainActivity, tool.screen).putExtra("tool", tool.name)) }) {
                        Column(Modifier.fillMaxSize().padding(6.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                            Text(tool.icon, fontSize = 26.sp)
                            Text(tool.name, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}
