package com.example.docscan

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import java.io.File
import kotlin.concurrent.thread
import kotlinx.coroutines.*

private fun preview(f: File): ImageBitmap? = synchronized(MainActivity::class.java) { runCatching {
    ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { r -> r.openPage(0).use { p ->
            val b = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
            b.eraseColor(android.graphics.Color.WHITE)
            p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            b.asImageBitmap()
        } }
    }
}.getOrNull() }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DocCard(f: File, grid: Boolean, selected: Boolean, modifier: Modifier,
            click: () -> Unit, hold: () -> Unit, menu: () -> Unit) {
    val image by produceState<ImageBitmap?>(null, f.path, f.lastModified()) {
        value = withContext(Dispatchers.IO) { preview(f) } }
    val picture: @Composable (Modifier) -> Unit = { m ->
        Box(m, Alignment.Center) {
            image?.let { Image(it, null, Modifier.fillMaxSize()) } ?: Icon(Icons.Rounded.PictureAsPdf, null)
        }
    }
    CamCard(modifier.combinedClickable(onClick = click, onLongClick = hold), elevation = CardDefaults.cardElevation(6.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null) {
        if (grid) Column(Modifier.padding(10.dp)) {
            picture(Modifier.fillMaxWidth().height(150.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(f.nameWithoutExtension, Modifier.weight(1f), maxLines = 2)
                IconButton(menu) { Icon(Icons.Rounded.MoreVert, "Menu") }
            }
        } else Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            picture(Modifier.size(56.dp, 74.dp))
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(f.nameWithoutExtension, maxLines = 2)
                Text("${f.length() / 1024} KB", style = MaterialTheme.typography.bodySmall)
            }
            IconButton(menu) { Icon(Icons.Rounded.MoreVert, "Menu") }
        }
    }
}

@Composable
fun SelectBar(files: List<File>, done: () -> Unit) {
    val context = LocalContext.current as Activity
    var busy by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${files.size} selected", Modifier.weight(1f))
            TextButton({
                val uris = ArrayList(files.map {
                    FileProvider.getUriForFile(context, "${context.packageName}.files", it) })
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND_MULTIPLE)
                    .setType("application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris), "Share"))
            }) { Text("Share") }
            TextButton({
                busy = true
                thread {
                    PDFBoxResourceLoader.init(context.applicationContext)
                    val out = File(context.filesDir, "docs/Merged_${stamp()}.pdf")
                    val r = runCatching {
                        PDFMergerUtility().apply {
                            files.forEach { addSource(it) }
                            destinationFileName = out.path
                            mergeDocuments(MemoryUsageSetting.setupMainMemoryOnly())
                        }
                    }
                    context.runOnUiThread {
                        busy = false
                        if (r.isFailure) out.delete()
                        Toast.makeText(context, if (r.isSuccess) "Merged" else "Merge failed", Toast.LENGTH_SHORT).show()
                        done()
                    }
                }
            }, enabled = files.size > 1 && !busy) { Text("Merge") }
            TextButton({ files.forEach { trash(context, it) }; done() }) { Text("Delete") }
            TextButton(done) { Text("Cancel") }
        }
    }
    if (busy) Busy()
}

class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val look = getSharedPreferences("look", 0)
        val pins = getSharedPreferences("pins", 0)
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        setContent {
            CamTheme {
                CamSurface("Settings") {
                    var mode by remember { mutableStateOf(look.getInt("mode", 0)) }
                    var pin by remember { mutableStateOf("") }
                    var locked by remember { mutableStateOf(pins.getString("pin", "") != "") }
                    Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding()
                        .padding(20.dp), Arrangement.spacedBy(12.dp)) {
                        Text("Appearance", style = MaterialTheme.typography.titleLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("System", "Light", "Dark").forEachIndexed { n, name ->
                                FilterChip(mode == n, {
                                    mode = n
                                    look.edit().putInt("mode", n).apply()
                                    Look.paint(this@SettingsActivity)
                                }, { Text(name) })
                            }
                        }
                        HorizontalDivider()
                        Text("Security", style = MaterialTheme.typography.titleLarge)
                        OutlinedTextField(pin, { pin = it }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text(if (locked) "New PIN (empty = lock off)" else "Set PIN") })
                        Button({
                            pins.edit().putString("pin", pin.trim()).apply()
                            locked = pin.isNotBlank()
                            AppLock.ok = true
                            pin = ""
                            Toast.makeText(this@SettingsActivity, "Saved", Toast.LENGTH_SHORT).show()
                        }) { Text("Save PIN") }
                        HorizontalDivider()
                        Text("Backup", style = MaterialTheme.typography.titleLarge)
                        listOf("Auto backup" to PlusActivity::class.java,
                            "Secure backup" to VaultActivity::class.java).forEach { (name, screen) ->
                            OutlinedButton({
                                startActivity(Intent(this@SettingsActivity, screen).putExtra("tool", name))
                            }, Modifier.fillMaxWidth()) { Text(name) }
                        }
                        Text("Cam Doc $version, created by MUSK", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
