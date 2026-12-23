package com.example.docscan

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.google.mlkit.vision.documentscanner.*
import java.io.File
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    private val dir by lazy { File(filesDir, "docs").apply { mkdirs() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xFF4DD8C0))
                         else lightColorScheme(primary = Color(0xFF006B5B))
            MaterialTheme(colorScheme = colors) { Home() }
        }
    }

    private fun load() = dir.walk().filter { it.isFile && it.extension == "pdf" }
        .sortedByDescending { it.lastModified() }.toList()

    private fun folders() = dir.listFiles()?.filter { it.isDirectory }?.map { it.name }?.sorted() ?: emptyList()

    private fun textFile(f: File) = File(File(filesDir, "text").apply { mkdirs() }, f.nameWithoutExtension + ".txt")

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun send(file: File, action: String) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val intent = Intent(action).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (action == Intent.ACTION_SEND)
            intent.setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
        else intent.setDataAndType(uri, "application/pdf")
        try { startActivity(Intent.createChooser(intent, file.name)) }
        catch (e: Exception) { toast("PDF app paoa jay ni") }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Home() {
        var docs by remember { mutableStateOf(load()) }
        var query by remember { mutableStateOf("") }
        var renaming by remember { mutableStateOf<File?>(null) }
        var deleting by remember { mutableStateOf<File?>(null) }
        val scope = rememberCoroutineScope()
        var folder by remember { mutableStateOf("") }
        var newFolder by remember { mutableStateOf<String?>(null) }
        var moving by remember { mutableStateOf<File?>(null) }
        var result by remember { mutableStateOf<String?>(null) }
        var busy by remember { mutableStateOf(false) }

        val launcher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartIntentSenderForResult()
        ) { result ->
            val uri = GmsDocumentScanningResult
                .fromActivityResultIntent(result.data)?.pdf?.uri
            if (uri != null) scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                        contentResolver.openInputStream(uri)!!.use { input ->
                            File(File(dir, folder), "Scan_$stamp.pdf").outputStream().use { input.copyTo(it) }
                        }
                    }
                    docs = load()
                } catch (e: Exception) { toast("Save hoy ni") }
            }
        }

        fun scan() {
            val options = GmsDocumentScannerOptions.Builder()
                .setGalleryImportAllowed(true)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .build()
            GmsDocumentScanning.getClient(options).getStartScanIntent(this)
                .addOnSuccessListener { launcher.launch(IntentSenderRequest.Builder(it).build()) }
                .addOnFailureListener { toast("Scanner chalu hoy ni: ${it.message}") }
        }

        Scaffold(
            topBar = { TopAppBar(title = { Text("CamDoc") }, actions = { TextButton({ startActivity(Intent(this@MainActivity, PdfToolsActivity::class.java)) }) { Text("PDF") }; TextButton({ startActivity(Intent(this@MainActivity, ToolsActivity::class.java)) }) { Text("Tools") } }) },
            floatingActionButton = {
                ExtendedFloatingActionButton(onClick = { scan() }) { Text("+  Scan") }
            }
        ) { pad ->
            Column(Modifier.padding(pad).fillMaxSize()) {
                OutlinedTextField(query, { query = it }, singleLine = true,
                    label = { Text("Search") },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                LazyRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("") + folders()) { f ->
                        FilterChip(folder == f, { folder = f }, { Text(f.ifEmpty { "Shob" }) })
                    }
                    item { AssistChip({ newFolder = "" }, { Text("+ Folder") }) }
                }
                val shown = docs.filter {
                    (folder.isEmpty() || it.parentFile?.name == folder) &&
                    (it.name.contains(query, true) ||
                        textFile(it).let { t -> t.exists() && t.readText().contains(query, true) })
                }
                if (shown.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Text("Kono document nei")
                }
                LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(shown, key = { it.path }) { file ->
                        ElevatedCard(Modifier.fillMaxWidth()
                            .clickable { send(file, Intent.ACTION_VIEW) }) {
                            Column(Modifier.padding(16.dp, 12.dp)) {
                                Text(file.nameWithoutExtension,
                                    style = MaterialTheme.typography.titleMedium)
                                Text("${file.length() / 1024} KB",
                                    style = MaterialTheme.typography.bodySmall)
                                Row {
                                    TextButton({ send(file, Intent.ACTION_SEND) }) { Text("Share") }
                                    TextButton({
                                        busy = true
                                        scope.launch {
                                            try {
                                                result = withContext(Dispatchers.IO) {
                                                    ocr(applicationContext, file).also { textFile(file).writeText(it) }
                                                }
                                            } catch (e: Exception) { toast("OCR hoy ni") }
                                            busy = false
                                        }
                                    }) { Text("OCR") }
                                    TextButton({ renaming = file }) { Text("Rename") }
                                    TextButton({ moving = file }) { Text("Move") }
                                    TextButton({ deleting = file }) { Text("Delete") }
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
            AlertDialog(
                onDismissRequest = { result = null },
                title = { Text("OCR") },
                text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text(text.ifEmpty { "Kono lekha paoa jay ni" }) } },
                confirmButton = { TextButton({
                    getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("OCR", text))
                    toast("Copy hoyeche")
                }) { Text("Copy") } },
                dismissButton = { TextButton({
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND)
                        .setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share"))
                }) { Text("Share") } }
            )
        }

        newFolder?.let { name ->
            AlertDialog(
                onDismissRequest = { newFolder = null },
                title = { Text("Notun folder") },
                text = { OutlinedTextField(name, { newFolder = it }, singleLine = true) },
                confirmButton = { TextButton({
                    val clean = name.replace("/", "_").replace(".", "_").trim()
                    if (clean.isNotEmpty()) { File(dir, clean).mkdirs(); folder = clean }
                    newFolder = null
                }) { Text("Create") } }
            )
        }

        moving?.let { file ->
            AlertDialog(
                onDismissRequest = { moving = null }, confirmButton = {},
                title = { Text("Kothay niben?") },
                text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                    (listOf("") + folders()).forEach { f ->
                        TextButton({
                            file.renameTo(File(File(dir, f), file.name))
                            docs = load(); moving = null
                        }) { Text(f.ifEmpty { "Kono folder na" }) }
                    }
                } }
            )
        }

        renaming?.let { file ->
            var name by remember(file) { mutableStateOf(file.nameWithoutExtension) }
            AlertDialog(
                onDismissRequest = { renaming = null },
                title = { Text("Rename") },
                text = { OutlinedTextField(name, { name = it }, singleLine = true) },
                confirmButton = { TextButton({
                    val clean = name.replace("/", "_").trim()
                    val target = File(file.parentFile, "$clean.pdf")
                    val oldText = textFile(file)
                    if (clean.isEmpty() || load().any { it.nameWithoutExtension == clean } || !file.renameTo(target))
                        toast("Ei naam deya jabe na")
                    else oldText.renameTo(textFile(target))
                    docs = load(); renaming = null
                }) { Text("Save") } }
            )
        }

        deleting?.let { file ->
            AlertDialog(
                onDismissRequest = { deleting = null },
                title = { Text("Delete korben?") },
                text = { Text(file.name) },
                confirmButton = { TextButton({
                    textFile(file).delete(); file.delete(); docs = load(); deleting = null
                }) { Text("Delete") } },
                dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } }
            )
        }
    }
}
