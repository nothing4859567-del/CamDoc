package com.example.docscan

import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.*
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import kotlin.concurrent.thread

fun trash(c: Context, f: File) {
    val bin = File(c.filesDir, "trash").apply { mkdirs() }
    var target = File(bin, f.name)
    if (target.exists()) target = File(bin, "${f.nameWithoutExtension}_${System.currentTimeMillis()}.pdf")
    f.renameTo(target)
}

class MoreActivity : ComponentActivity() {
    private var tool = ""
    private var version by mutableStateOf(0)
    private var busy by mutableStateOf(false)
    private var output: File? = null
    private val docs by lazy { File(filesDir, "docs").apply { mkdirs() } }

    private val pick = registerForActivityResult(GalleryPick()) {
        if (it.isNotEmpty()) run(it)
    }
    private val save = registerForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { uri ->
        if (uri != null) try {
            contentResolver.openOutputStream(uri)!!.use { o -> output!!.inputStream().use { it.copyTo(o) } }
            toast("Save hoyeche")
        } catch (e: Exception) { toast("Save hoy ni") }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun image(u: Uri): Bitmap {
        if (Build.VERSION.SDK_INT >= 28)
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, u)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val s = info.size
                val m = maxOf(s.width, s.height)
                if (m > 2200) d.setTargetSize(s.width * 2200 / m, s.height * 2200 / m)
            }
        return contentResolver.openInputStream(u)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 })!!
        }
    }

    private fun filter(src: Bitmap, mode: String): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val matrix = ColorMatrix()
        if (mode == "Magic Color") {
            matrix.setSaturation(1.3f)
            matrix.postConcat(ColorMatrix(floatArrayOf(
                1.35f, 0f, 0f, 0f, -25f, 0f, 1.35f, 0f, 0f, -25f,
                0f, 0f, 1.35f, 0f, -25f, 0f, 0f, 0f, 1f, 0f)))
        } else matrix.setSaturation(0f)
        Canvas(out).apply {
            drawColor(Color.WHITE)
            drawBitmap(src, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) })
        }
        if (mode == "B&W") {
            val w = out.width
            val h = out.height
            val tiny = Bitmap.createScaledBitmap(out, maxOf(1, w / 32), maxOf(1, h / 32), true)
            val local = Bitmap.createScaledBitmap(tiny, w, h, true)
            val a = IntArray(w * h).also { out.getPixels(it, 0, w, 0, 0, w, h) }
            val b = IntArray(w * h).also { local.getPixels(it, 0, w, 0, 0, w, h) }
            for (i in a.indices)
                a[i] = if (Color.red(a[i]) < Color.red(b[i]) * 0.85) Color.BLACK else Color.WHITE
            out.setPixels(a, 0, w, 0, 0, w, h)
        }
        return out
    }

    private fun idCard(uris: List<Uri>) {
        require(uris.size == 2) { "Thik 2 ta chobi select korun" }
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        uris.forEachIndexed { n, u ->
            val b = image(u)
            val scale = minOf(300f / b.width, 300f / b.height)
            val w = b.width * scale
            val h = b.height * scale
            val x = (595 - w) / 2
            val y = 60f + n * 360
            page.canvas.drawBitmap(b, null, RectF(x, y, x + w, y + h), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        doc.finishPage(page)
        File(docs, "ID_${stamp()}.pdf").outputStream().use { doc.writeTo(it) }
        doc.close()
    }

    private fun contact(text: String) {
        val phone = Regex("\\+?[0-9][0-9 \\-]{8,16}[0-9]").find(text)?.value ?: ""
        val email = Regex("[\\w.+-]+@[\\w-]+\\.[\\w.]+").find(text)?.value ?: ""
        val name = text.lines().map { it.trim() }
            .firstOrNull { l -> l.length > 2 && '@' !in l && l.none { it.isDigit() } } ?: ""
        startActivity(Intent(ContactsContract.Intents.Insert.ACTION)
            .setType(ContactsContract.RawContacts.CONTENT_TYPE)
            .putExtra(ContactsContract.Intents.Insert.NAME, name)
            .putExtra(ContactsContract.Intents.Insert.PHONE, phone)
            .putExtra(ContactsContract.Intents.Insert.EMAIL, email))
    }

    private fun run(uris: List<Uri>) {
        busy = true
        thread {
            val r = runCatching<() -> Unit> {
                when (tool) {
                    "ID card" -> { idCard(uris); { version++; toast("ID PDF list e save hoyeche") } }
                    "Business card" -> {
                        val text = ocr(this) { read -> read(image(uris[0])) }
                        val next = { contact(text) }
                        next
                    }
                    else -> {
                        val f = File(cacheDir, "CamDoc_${System.currentTimeMillis()}.jpg")
                        f.outputStream().use { filter(image(uris[0]), tool).compress(Bitmap.CompressFormat.JPEG, 92, it) }
                        val next = { deliver(f) }
                        next
                    }
                }
            }
            runOnUiThread {
                busy = false
                r.mapCatching { it() }.onFailure { toast("Hoy ni: ${it.message}") }
            }
        }
    }

    private fun share(files: Set<File>) {
        val uris = ArrayList(files.map { FileProvider.getUriForFile(this, "$packageName.files", it) })
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).setType("application/pdf")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        startActivity(Intent.createChooser(intent, "Share"))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val direct = intent.getStringExtra("tool")
        if (savedInstanceState == null && direct != null && !intent.hasExtra("uris")) {
            tool = direct
            pick.launch(arrayOf("image/*"))
        }
        if (savedInstanceState == null) intent.getParcelableArrayListExtra<Uri>("uris")?.let { tool = intent.getStringExtra("tool")!!; run(it) }
        val prefs = getSharedPreferences("pins", MODE_PRIVATE)
        setContent {
            MaterialTheme(colorScheme = camColors) {
                Surface(Modifier.fillMaxSize()) { Screen(prefs.getStringSet("p", emptySet())!!.toSet()) {
                    prefs.edit().putStringSet("p", it).apply()
                } }
            }
        }
    }

    @Composable
    private fun Screen(saved: Set<String>, store: (Set<String>) -> Unit) {
        var pins by remember { mutableStateOf(saved) }
        var selected by remember { mutableStateOf(setOf<File>()) }
        var bin by remember { mutableStateOf(false) }
        var sort by remember { mutableStateOf("Date") }
        var confirm by remember { mutableStateOf(false) }
        val only = intent.getStringExtra("tool")
        val files = remember(version, bin, sort, pins) {
            val source = if (bin) File(filesDir, "trash") else docs
            val second: Comparator<File> = when (sort) {
                "Name" -> Comparator { a, b -> a.name.compareTo(b.name, true) }
                "Size" -> Comparator { a, b -> b.length().compareTo(a.length()) }
                else -> Comparator { a, b -> b.lastModified().compareTo(a.lastModified()) }
            }
            source.walk().filter { it.isFile }.toList()
                .sortedWith(compareByDescending<File> { it.name in pins }.then(second))
        }
        fun done() { selected = emptySet(); version++ }

        LazyColumn(Modifier.safeDrawingPadding().padding(horizontal = 16.dp)) {
            item {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                (only?.let { listOf(it) } ?: emptyList()).forEach { name ->
                    Button({ tool = name; pick.launch(arrayOf("image/*")) },
                        Modifier.fillMaxWidth(), enabled = !busy) { Text(name) }
                }
                if (only == null) Row {
                    TextButton({ bin = !bin; selected = emptySet() }) { Text(if (bin) "Files" else "Recycle bin") }
                    TextButton({ sort = when (sort) { "Date" -> "Name"; "Name" -> "Size"; else -> "Date" } }) {
                        Text("Sort: $sort") }
                }
                if (selected.isNotEmpty()) Row {
                    if (bin) {
                        TextButton({ selected.forEach {
                            val t = File(docs, it.name)
                            if (!t.exists()) it.renameTo(t)
                        }; done() }) { Text("Restore") }
                        TextButton({ confirm = true }) { Text("Delete forever") }
                    } else {
                        TextButton({ share(selected) }) { Text("Share") }
                        TextButton({
                            val names = selected.map { it.name }.toSet()
                            pins = if (pins.containsAll(names)) pins - names else pins + names
                            store(pins); done()
                        }) { Text("Pin") }
                        TextButton({ selected.forEach { trash(this@MoreActivity, it) }; done() }) { Text("Delete") }
                    }
                }
            }
            items(if (only == null) files else emptyList(), key = { it.path }) { f ->
                Row {
                    Checkbox(f in selected, { on -> selected = if (on) selected + f else selected - f })
                    Text((if (f.name in pins) "★ " else "") + f.name, Modifier.padding(top = 12.dp))
                }
            }
        }
        if (confirm) AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Chirotore delete korben?") },
            confirmButton = { TextButton({
                selected.forEach { it.delete() }; confirm = false; done()
            }) { Text("Delete") } },
            dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } })
    }
}
