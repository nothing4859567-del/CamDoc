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

    private fun load() = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()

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
                            File(dir, "Scan_$stamp.pdf").outputStream().use { input.copyTo(it) }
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
            topBar = { TopAppBar(title = { Text("CamDoc") }) },
            floatingActionButton = {
                ExtendedFloatingActionButton(onClick = { scan() }) { Text("+  Scan") }
            }
        ) { pad ->
            Column(Modifier.padding(pad).fillMaxSize()) {
                OutlinedTextField(query, { query = it }, singleLine = true,
                    label = { Text("Search") },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                val shown = docs.filter { it.name.contains(query, ignoreCase = true) }
                if (shown.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Text("Kono document nei")
                }
                LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(shown, key = { it.name }) { file ->
                        ElevatedCard(Modifier.fillMaxWidth()
                            .clickable { send(file, Intent.ACTION_VIEW) }) {
                            Column(Modifier.padding(16.dp, 12.dp)) {
                                Text(file.nameWithoutExtension,
                                    style = MaterialTheme.typography.titleMedium)
                                Text("${file.length() / 1024} KB",
                                    style = MaterialTheme.typography.bodySmall)
                                Row {
                                    TextButton({ send(file, Intent.ACTION_SEND) }) { Text("Share") }
                                    TextButton({ renaming = file }) { Text("Rename") }
                                    TextButton({ deleting = file }) { Text("Delete") }
                                }
                            }
                        }
                    }
                }
            }
        }

        renaming?.let { file ->
            var name by remember(file) { mutableStateOf(file.nameWithoutExtension) }
            AlertDialog(
                onDismissRequest = { renaming = null },
                title = { Text("Rename") },
                text = { OutlinedTextField(name, { name = it }, singleLine = true) },
                confirmButton = { TextButton({
                    val clean = name.replace("/", "_").trim()
                    val target = File(dir, "$clean.pdf")
                    if (clean.isEmpty() || target.exists() || !file.renameTo(target))
                        toast("Ei naam deya jabe na")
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
                    file.delete(); docs = load(); deleting = null
                }) { Text("Delete") } },
                dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } }
            )
        }
    }
}
