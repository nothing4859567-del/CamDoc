package com.example.docscan

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import java.util.zip.ZipFile
import kotlinx.coroutines.*

class PreviewActivity : ComponentActivity() {
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun allowed() = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun ask() {
        if (Build.VERSION.SDK_INT >= 30) startActivity(Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        else requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
        toast("Allow access, then tap Save again")
    }

    private fun save(file: File, folder: String) {
        if (!allowed()) return ask()
        val name = folder.trim().trim('/').replace("..", "_").ifEmpty { "CamDoc" }
        try {
            val dir = File(Environment.getExternalStorageDirectory(), name).apply { mkdirs() }
            var target = File(dir, file.name)
            var n = 2
            while (target.exists()) target = File(dir, "${file.nameWithoutExtension}_${n++}.${file.extension}")
            file.copyTo(target)
            MediaScannerConnection.scanFile(this, arrayOf(target.path), null, null)
            getSharedPreferences("out", MODE_PRIVATE).edit().putString("folder", name).apply()
            toast("Save: $name/${target.name}")
        } catch (e: Exception) { toast("Could not save: ${e.message}") }
    }

    private fun send(file: File, action: String) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val type = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension) ?: "*/*"
        val i = Intent(action).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (action == Intent.ACTION_SEND) i.setType(type).putExtra(Intent.EXTRA_STREAM, uri)
        else i.setDataAndType(uri, type)
        try { startActivity(Intent.createChooser(i, file.name)) } catch (e: Exception) { toast("No app found") }
    }

    private fun preview(f: File): Pair<List<Bitmap>, String> = runCatching {
        when (f.extension) {
            "jpg", "png", "webp" -> listOf(BitmapFactory.decodeFile(f.path,
                BitmapFactory.Options().apply { inSampleSize = 2 })!!) to ""
            "pdf" -> ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { r ->
                    (0 until minOf(r.pageCount, 5)).map { n -> r.openPage(n).use { p ->
                        val b = Bitmap.createBitmap(800, 800 * p.height / p.width, Bitmap.Config.ARGB_8888)
                        b.eraseColor(Color.WHITE)
                        p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        b
                    } } to "Total ${r.pageCount} page"
                }
            }
            "txt", "csv" -> emptyList<Bitmap>() to f.readText().take(3000)
            "docx" -> emptyList<Bitmap>() to officeText(f).take(3000)
            "zip" -> emptyList<Bitmap>() to ZipFile(f).use { z ->
                z.entries().asSequence().joinToString("\n") { it.name } }
            else -> emptyList<Bitmap>() to "No preview"
        }
    }.getOrElse { emptyList<Bitmap>() to "No preview (file may be locked)" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val file = File(intent.getStringExtra("path")!!)
        val saved = getSharedPreferences("out", MODE_PRIVATE).getString("folder", "CamDoc")!!
        setContent {
            CamTheme {
                CamSurface(intent.getStringExtra("tool") ?: "Preview") {
                    var folder by remember { mutableStateOf(saved) }
                    val data by produceState(emptyList<Bitmap>() to "Loading...") {
                        value = withContext(Dispatchers.IO) { preview(file) }
                    }
                    Column(Modifier.fillMaxSize()) {
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                            if (data.second.isNotEmpty()) Text(data.second)
                            data.first.forEach {
                                Surface(Modifier.fillMaxWidth().padding(bottom = 16.dp), shadowElevation = 4.dp) {
                                    Image(it.asImageBitmap(), null, Modifier.fillMaxWidth(),
                                        contentScale = ContentScale.FillWidth)
                                }
                            }
                        }
                        Surface(shadowElevation = 12.dp, color = MaterialTheme.colorScheme.surfaceVariant) {
                            Column(Modifier.navigationBarsPadding().padding(20.dp), Arrangement.spacedBy(10.dp)) {
                                var name by remember { mutableStateOf(file.nameWithoutExtension) }
                                fun named(): File {
                                    val clean = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { file.nameWithoutExtension }
                                    val target = File(file.parentFile, "$clean.${file.extension}")
                                    if (target != file) file.copyTo(target, true)
                                    return target
                                }
                                Text("${maxOf(1, file.length() / 1024)} KB", style = MaterialTheme.typography.bodySmall)
                                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                                    label = { Text("File name") })
                                OutlinedTextField(folder, { folder = it }, Modifier.fillMaxWidth(), singleLine = true,
                                    label = { Text("Save folder") })
                                Button({ save(named(), folder) }, Modifier.fillMaxWidth().height(52.dp)) { Text("Save") }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedButton({ send(named(), Intent.ACTION_SEND) }, Modifier.weight(1f)) { Text("Share") }
                                    OutlinedButton({ send(file, Intent.ACTION_VIEW) }, Modifier.weight(1f)) { Text("Open") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
