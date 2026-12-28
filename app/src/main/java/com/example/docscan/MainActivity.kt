package com.example.docscan

import android.content.*
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.*
import android.print.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.google.mlkit.vision.documentscanner.*
import java.io.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.concurrent.thread
import kotlinx.coroutines.*

private val brand: Color get() = camColors.primary

class MainActivity : ComponentActivity() {
    companion object { var unlocked = false }
    private val dir by lazy { File(filesDir, "docs").apply { mkdirs() } }
    private var docs by mutableStateOf(listOf<File>())
    private var recent by mutableStateOf(listOf<String>())
    private var folder by mutableStateOf("")
    private var deletingFolder by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var result by mutableStateOf<String?>(null)

    private fun prefs() = getSharedPreferences("pins", MODE_PRIVATE)
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun textFile(f: File) = File(File(filesDir, "text").apply { mkdirs() }, f.nameWithoutExtension + ".txt")
    private fun folders() = dir.listFiles()?.filter { it.isDirectory }?.map { it.name }?.sorted() ?: emptyList()

    private fun finger(ok: () -> Unit) {
        android.hardware.biometrics.BiometricPrompt.Builder(this).setTitle("Cam Doc")
            .setNegativeButton("PIN", mainExecutor) { _, _ -> }.build()
            .authenticate(CancellationSignal(), mainExecutor,
                object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(
                        result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) { ok() }
                })
    }

    private var quickScan = false

    private var grid by mutableStateOf(false)
    private var selected by mutableStateOf(setOf<File>())

    private fun refresh() {
        grid = getSharedPreferences("look", 0).getBoolean("grid", false)
        val pins = prefs().getStringSet("p", emptySet())!!
        docs = dir.walk().filter { it.isFile && it.extension == "pdf" }.toList()
            .sortedWith(compareByDescending<File> { it.name in pins }.thenByDescending { it.lastModified() })
        recent = getSharedPreferences("recent", MODE_PRIVATE).getString("r", "")!!.lines()
        selected = selected.filter { it.exists() }.toSet()
    }
    override fun onResume() { super.onResume(); refresh(); autoBackup(this) }

    private val scanned = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val uri = GmsDocumentScanningResult.fromActivityResultIntent(r.data)?.pdf?.uri
        if (uri != null) try {
            contentResolver.openInputStream(uri)!!.use { i ->
                File(File(dir, folder), "Scan_${stamp()}.pdf").outputStream().use { i.copyTo(it) } }
            refresh()
        } catch (e: Exception) { toast("Could not save") }
    }

    private val smart = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == 2) classicScan() }
    private fun scan() = classicScan()

    private fun classicScan() {
        val options = GmsDocumentScannerOptions.Builder().setGalleryImportAllowed(true)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).build()
        GmsDocumentScanning.getClient(options).getStartScanIntent(this)
            .addOnSuccessListener { scanned.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener { toast("Using the Cam Doc camera"); smart.launch(Intent(this, SmartCamActivity::class.java).putExtra("folder", folder)) }
    }

    private fun send(f: File, action: String) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
        val i = Intent(action).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (action == Intent.ACTION_SEND) i.setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
        else i.setDataAndType(uri, "application/pdf")
        try { startActivity(Intent.createChooser(i, f.name)) } catch (e: Exception) { toast("No app found") }
    }

    private fun open(f: File) {
        val list = (listOf(f.path) + recent.filter { it != f.path }).take(6)
        getSharedPreferences("recent", MODE_PRIVATE).edit().putString("r", list.joinToString("\n")).apply()
        startActivity(Intent(this, ViewerActivity::class.java).putExtra("path", f.path))
    }

    private fun printPdf(f: File) {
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

    private fun read(f: File) {
        busy = true
        thread {
            val r = runCatching { ocr(applicationContext, f).also { textFile(f).writeText(it) } }
            runOnUiThread { busy = false; r.onSuccess { result = it }.onFailure { toast("OCR failed") } }
        }
    }

    private fun thumb(f: File): ImageBitmap? = synchronized(MainActivity::class.java) { runCatching {
        ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r -> r.openPage(0).use { p ->
                val b = Bitmap.createBitmap(360, 480, Bitmap.Config.ARGB_8888)
                b.eraseColor(android.graphics.Color.WHITE)
                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                b.asImageBitmap()
            } }
        }
    }.getOrNull() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        quickScan = savedInstanceState == null && intent.action == "com.example.docscan.SCAN"
        val log = applicationContext.getSharedPreferences("log", MODE_PRIVATE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            log.edit().putString("lastCrash", e.stackTraceToString().take(2000)).commit()
            previous?.uncaughtException(t, e)
        }
        log.getString("lastCrash", null)?.let { error ->
            log.edit().remove("lastCrash").apply()
            android.app.AlertDialog.Builder(this).setTitle("The app crashed").setMessage(error)
                .setPositiveButton("Copy") { _, _ ->
                    getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("crash", error))
                }.setNegativeButton("Close", null).show()
        }
        setContent { CamTheme {
            var unlockedNow by remember { mutableStateOf(true) }
            if (unlockedNow) App() else Column(Modifier.fillMaxSize().padding(32.dp),
                Arrangement.Center, Alignment.CenterHorizontally) {
                var pin by remember { mutableStateOf("") }
                Icon(Icons.Rounded.Lock, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                OutlinedTextField(pin, { pin = it }, singleLine = true, label = { Text("PIN") },
                    visualTransformation = PasswordVisualTransformation())
                Button({
                    if (pin == prefs().getString("pin", "")) { unlocked = true; unlockedNow = true }
                    else toast("Wrong PIN")
                }) { Text("Unlock") }
                if (Build.VERSION.SDK_INT >= 28) TextButton({ finger { unlocked = true; unlockedNow = true } }) { Text("Fingerprint") }
            }
        } }
    }

    @Composable
    private fun App() {
        var tab by remember { mutableStateOf(0) }
        Splash()
        LaunchedEffect(Unit) { if (quickScan) { quickScan = false; scan() } }
        Welcome()
        Scaffold(bottomBar = {
            Surface(shadowElevation = 12.dp, color = MaterialTheme.colorScheme.surfaceVariant) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp, 8.dp),
                    Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Nav(Icons.Rounded.Home, "Home", tab == 0) { tab = 0 }
                    Button({ scan() }, Modifier.height(56.dp).width(160.dp).press(),
                        shape = MaterialTheme.shapes.large) {
                        Icon(Icons.Rounded.CameraAlt, null)
                        Text("Scan", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleMedium)
                    }
                    Nav(Icons.Rounded.GridView, "Tools", tab == 1) { tab = 1 }
                }
            }
        }) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                AnimatedContent(tab, label = "tab", transitionSpec = {
                    (fadeIn(androidx.compose.animation.core.tween(240, 60)) +
                        scaleIn(androidx.compose.animation.core.tween(240, 60), initialScale = 0.96f)) togetherWith
                        fadeOut(androidx.compose.animation.core.tween(90))
                }) { if (it == 0) Files() else FlowTools() }
            }
        }
    }

    @Composable
    private fun Nav(icon: ImageVector, label: String, on: Boolean, click: () -> Unit) {
        val color by animateColorAsState(
            if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, label = "color")
        val pill by animateColorAsState(
            if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent, label = "pill")
        val width by androidx.compose.animation.core.animateDpAsState(if (on) 64.dp else 40.dp,
            androidx.compose.animation.core.spring(dampingRatio = 0.6f), label = "width")
        Column(Modifier.press().clip(RoundedCornerShape(16.dp)).clickable(onClick = click).padding(12.dp, 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(width, 30.dp).clip(CircleShape).background(pill), Alignment.Center) {
                Icon(icon, null, tint = color)
            }
            Text(label, color = color, style = MaterialTheme.typography.labelSmall)
        }
    }

    @OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
    @Composable
    private fun Files() {
        var query by remember { mutableStateOf("") }
        var sheet by remember { mutableStateOf<File?>(null) }
        var renaming by remember { mutableStateOf<File?>(null) }
        var moving by remember { mutableStateOf<File?>(null) }
        var newFolder by remember { mutableStateOf<String?>(null) }
        var newPin by remember { mutableStateOf<String?>(null) }
        var sort by remember { mutableStateOf(getSharedPreferences("look", 0).getInt("sort", 0)) }
        val shown = remember(docs, folder, query, sort) {
            val found = docs.filter { (folder.isEmpty() || it.parentFile?.name == folder) &&
                (it.name.contains(query, true) || (query.isNotEmpty() &&
                    textFile(it).let { t -> t.exists() && t.readText().contains(query, true) })) }
            when (sort) {
                1 -> found.sortedBy { it.name.lowercase() }
                2 -> found.sortedByDescending { it.length() }
                else -> found
            }
        }
        val last = recent.mapNotNull { p -> docs.find { it.path == p } }

        val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
        val columns = if (grid) maxOf(2, wide / 200) else maxOf(1, wide / 420)

        LazyColumn(contentPadding = PaddingValues(20.dp, 16.dp, 20.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Cam Doc", style = MaterialTheme.typography.headlineMedium)
                        Text("${docs.size} documents", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton({ startActivity(Intent(this@MainActivity, MoreActivity::class.java)) }) {
                        Icon(Icons.Rounded.Inventory2, "Manage") }
                    IconButton({ startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }) {
                        Icon(Icons.Rounded.Settings, "Settings") }
                }
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(top = 16.dp),
                    singleLine = true, shape = MaterialTheme.shapes.large,
                    leadingIcon = { Icon(Icons.Rounded.Search, null) }, placeholder = { Text("Search documents") })
            }
            if (selected.isNotEmpty()) stickyHeader {
                SelectBar(selected.toList()) { selected = emptySet(); refresh() }
            }
            if (query.isEmpty() && folder.isEmpty() && last.isNotEmpty()) item {
                Text("Recent", style = MaterialTheme.typography.titleLarge)
                LazyRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(last, key = { it.path }) { f ->
                        val image by produceState<ImageBitmap?>(null, f.path, f.lastModified()) {
                            value = withContext(Dispatchers.IO) { thumb(f) } }
                        Column(Modifier.width(146.dp).appear(1).press().clickable { open(f) }) {
                            Surface(Modifier.fillMaxWidth().height(194.dp), shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceVariant, shadowElevation = 4.dp,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                                Box(contentAlignment = Alignment.Center) {
                                    image?.let { Image(it, null, Modifier.fillMaxSize(),
                                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                        alignment = Alignment.TopCenter) }
                                        ?: Icon(Icons.Rounded.PictureAsPdf, null)
                                }
                            }
                            Text(f.nameWithoutExtension, Modifier.padding(top = 8.dp), maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleSmall)
                            Text(SimpleDateFormat("dd MMM", Locale.US).format(Date(f.lastModified())),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            item {
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("All documents", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton({ sort = (sort + 1) % 3; getSharedPreferences("look", 0).edit().putInt("sort", sort).apply() }) {
                        Text(listOf("Newest", "Name", "Size")[sort]) }
                    IconButton({
                        grid = !grid
                        getSharedPreferences("look", 0).edit().putBoolean("grid", grid).apply()
                    }) { Icon(if (grid) Icons.Rounded.ViewList else Icons.Rounded.GridView, "Change view") }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("") + folders()) { n ->
                        FilterChip(folder == n, { folder = n }, { Text(n.ifEmpty { "All" }) }) }
                    if (folder.isNotEmpty()) item { AssistChip({ deletingFolder = true }, { Text("Delete folder") }) }
                    item { AssistChip({ newFolder = "" }, { Text("New folder") }) }
                }
            }
            if (shown.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (query.isEmpty()) "Your desk is empty" else "No match",
                        style = MaterialTheme.typography.headlineSmall)
                    Text(if (query.isEmpty()) "Scan a page to start" else "Try another word",
                        Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(shown.chunked(columns), key = { it[0].path }) { row ->
                Row(Modifier.animateItem(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { f ->
                        fun toggle() { selected = if (f in selected) selected - f else selected + f }
                        key(f.path) {
                            Swipe(!grid && selected.isEmpty(), Modifier.weight(1f), { send(f, Intent.ACTION_SEND) },
                                { trash(this@MainActivity, f); refresh(); toast("Moved to Recycle bin") }) {
                                DocCard(f, grid, f in selected, Modifier.fillMaxWidth(),
                                    { if (selected.isEmpty()) open(f) else toggle() }, { toggle() }, { sheet = f })
                            }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        sheet?.let { f ->
            ModalBottomSheet({ sheet = null }, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Text(f.nameWithoutExtension, Modifier.padding(24.dp, 0.dp, 24.dp, 8.dp),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                listOf("Fill" to Icons.Rounded.BorderColor, "Mark" to Icons.Rounded.Draw, "Edit" to Icons.Rounded.Edit, "OCR" to Icons.Rounded.TextSnippet,
                    "Share" to Icons.Rounded.Share, "Print" to Icons.Rounded.Print,
                    "Rename" to Icons.Rounded.DriveFileRenameOutline, "Move" to Icons.Rounded.DriveFileMove,
                    "Delete" to Icons.Rounded.Delete).forEach { (a, icon) ->
                    Row(Modifier.fillMaxWidth().clickable {
                        sheet = null
                        when (a) {
                            "Edit" -> startActivity(Intent(this@MainActivity, EditActivity::class.java).putExtra("path", f.path))
                            "Mark" -> startActivity(Intent(this@MainActivity, MarkActivity::class.java).putExtra("path", f.path))
                            "Fill" -> startActivity(Intent(this@MainActivity, FillActivity::class.java).putExtra("path", f.path))
                            "OCR" -> read(f)
                            "Share" -> send(f, Intent.ACTION_SEND)
                            "Print" -> printPdf(f)
                            "Rename" -> renaming = f
                            "Move" -> moving = f
                            else -> { trash(this@MainActivity, f); refresh(); toast("Moved to Recycle bin") }
                        }
                    }.padding(24.dp, 14.dp)) { Icon(icon, null); Text(a, Modifier.padding(start = 18.dp)) }
                }
            }
        }
        if (deletingFolder) AlertDialog(onDismissRequest = { deletingFolder = false },
            title = { Text("Delete folder?") },
            text = { Text("Files inside will move to All. They will not be deleted.") },
            confirmButton = { TextButton({
                val old = File(dir, folder)
                old.listFiles()?.forEach {
                    var target = File(dir, it.name)
                    if (target.exists()) target = File(dir, "${it.nameWithoutExtension}_${stamp()}.pdf")
                    it.renameTo(target)
                }
                old.delete()
                folder = ""
                deletingFolder = false
                refresh()
            }) { Text("Delete") } },
            dismissButton = { TextButton({ deletingFolder = false }) { Text("Cancel") } })
        if (busy) Busy()
        result?.let { text ->
            AlertDialog({ result = null }, { TextButton({
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("OCR", text))
                result = null
            }) { Text("Copy") } }, text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                Text(text.ifEmpty { "No text found" }) } })
        }
        moving?.let { f ->
            AlertDialog({ moving = null }, {}, title = { Text("Move to") }, text = {
                Column { (listOf("") + folders()).forEach { n -> TextButton({
                    val target = File(File(dir, n), f.name)
                    if (target.exists()) toast("A file with this name is already there") else f.renameTo(target)
                    refresh(); moving = null
                }) { Text(n.ifEmpty { "No folder" }) } } } })
        }
        renaming?.let { f -> Ask("Rename", f.nameWithoutExtension, { renaming = null }) { name ->
            val target = File(f.parentFile, "${name.replace("/", "_")}.pdf")
            if (name.isEmpty() || target.exists() || !f.renameTo(target)) toast("This name cannot be used")
            else {
                textFile(f).renameTo(textFile(target))
                val p = prefs().getStringSet("p", emptySet())!!
                if (f.name in p) prefs().edit().putStringSet("p", p - f.name + target.name).apply()
            }
            refresh()
        } }
        newFolder?.let { Ask("New folder", "", { newFolder = null }) { name ->
            val clean = name.replace("/", "_").replace(".", "_")
            if (clean.isNotEmpty()) { File(dir, clean).mkdirs(); folder = clean }
        } }
        newPin?.let { Ask("New PIN (empty = lock off)", "", { newPin = null }) { pin ->
            prefs().edit().putString("pin", pin).apply(); unlocked = true
        } }
    }

    @Composable
    private fun Ask(title: String, start: String, close: () -> Unit, done: (String) -> Unit) {
        var value by remember { mutableStateOf(start) }
        AlertDialog(close, { TextButton({ done(value.trim()); close() }) { Text("Save") } },
            title = { Text(title) }, text = { OutlinedTextField(value, { value = it }, singleLine = true) })
    }
}
