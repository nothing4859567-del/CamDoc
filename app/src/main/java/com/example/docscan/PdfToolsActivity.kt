package com.example.docscan

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.*
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.util.zip.*
import kotlin.concurrent.thread

class PdfToolsActivity : ComponentActivity() {
    private var busy by mutableStateOf(false)
    private var value by mutableStateOf("")
    private var tool = ""
    private var result: File? = null

    private var pending by mutableStateOf<Uri?>(null)
    private val pick = registerForActivityResult(GalleryPick()) {
        if (it.isNotEmpty()) {
            if (tool in listOf("Reorder / Extract", "Delete pages", "Rotate")) pending = it[0] else run(it)
        }
    }
    private val save = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) try {
            contentResolver.openOutputStream(uri)!!.use { o -> result!!.inputStream().use { it.copyTo(o) } }
            toast("Saved")
        } catch (e: Exception) { toast("Could not save") }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun pageList(total: Int): List<Int> {
        if (value.isBlank()) return emptyList()
        return value.split(",").flatMap { part ->
            val r = part.trim().split("-").map { it.trim().toInt() }
            require(r.all { it in 1..total }) { "Enter pages from 1 to $total" }
            (r.first()..r.last()).map { it - 1 }
        }.distinct()
    }

    private fun convert(uris: List<Uri>): File {
        val work = File(cacheDir, "pdfwork").apply { deleteRecursively(); mkdirs() }
        val files = uris.mapIndexed { n, u -> File(work, "in$n.pdf").also { f ->
            contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
        } }
        val out = File(work, "CamDoc_${System.currentTimeMillis()}." + if (tool == "Split") "zip" else "pdf")
        if (tool == "Merge") {
            require(files.size > 1) { "Choose at least 2 PDFs" }
            PDFMergerUtility().apply {
                files.forEach { addSource(it) }
                destinationFileName = out.path
                mergeDocuments(MemoryUsageSetting.setupMainMemoryOnly())
            }
            return out
        }
        PDDocument.load(files[0], if (tool == "Unlock") value else "").use { doc ->
            val total = doc.numberOfPages
            when (tool) {
                "Reorder / Extract", "Delete pages" -> {
                    val list = pageList(total)
                    require(list.isNotEmpty()) { "Enter page numbers" }
                    val keep = if (tool == "Delete pages") (0 until total).filter { it !in list } else list
                    require(keep.isNotEmpty()) { "You cannot delete every page" }
                    PDDocument().use { new -> keep.forEach { new.importPage(doc.getPage(it)) }; new.save(out) }
                }
                "Split" -> ZipOutputStream(out.outputStream()).use { zip ->
                    for (i in 0 until total) PDDocument().use { one ->
                        one.importPage(doc.getPage(i))
                        val part = File(work, "page_${i + 1}.pdf")
                        one.save(part)
                        zip.putNextEntry(ZipEntry(part.name))
                        part.inputStream().use { it.copyTo(zip) }
                    }
                }
                "Rotate" -> {
                    (pageList(total).ifEmpty { (0 until total).toList() }).forEach {
                        val p = doc.getPage(it); p.rotation = (p.rotation + 90) % 360
                    }
                    doc.save(out)
                }
                "Compress" -> PDDocument().use { new ->
                    pages(files[0]) { _, big ->
                        val small = android.graphics.Bitmap.createScaledBitmap(big, 1200, 1200 * big.height / big.width, true)
                        val h = 595f * small.height / small.width
                        val page = PDPage(PDRectangle(595f, h))
                        new.addPage(page)
                        val img = JPEGFactory.createFromImage(new, small, 0.6f)
                        if (small !== big) small.recycle()
                        PDPageContentStream(new, page).use { it.drawImage(img, 0f, 0f, 595f, h) }
                    }
                    new.save(out)
                }
                "Lock" -> {
                    require(value.length >= 4) { "Use at least 4 characters" }
                    doc.protect(StandardProtectionPolicy(value, value, AccessPermission()).apply { encryptionKeyLength = 128 })
                    doc.save(out)
                }
                "Unlock" -> { doc.isAllSecurityToBeRemoved = true; doc.save(out) }
                else -> {
                    val mark = tool == "Watermark"
                    require(!mark || value.isNotBlank() && value.all { it in ' '..'~' }) { "Enter English text" }
                    for (i in 0 until total) {
                        val page = doc.getPage(i)
                        val box = page.cropBox
                        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use {
                            it.beginText()
                            it.setFont(PDType1Font.HELVETICA, if (mark) 48f else 12f)
                            if (mark) {
                                it.setNonStrokingColor(170, 170, 170)
                                it.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(45.0),
                                    box.lowerLeftX + box.width * 0.2f, box.lowerLeftY + box.height * 0.3f))
                                it.showText(value)
                            } else {
                                it.newLineAtOffset(box.lowerLeftX + box.width / 2, box.lowerLeftY + 20)
                                it.showText("${i + 1}")
                            }
                            it.endText()
                        }
                    }
                    doc.save(out)
                }
            }
        }
        require(tool != "Compress" || out.length() < files[0].length()) { "This PDF is already small" }
        return out
    }

    private fun run(uris: List<Uri>) {
        busy = true
        thread {
            val r = runCatching { convert(uris) }
            runOnUiThread {
                busy = false
                r.onSuccess { deliver(it) }
                    .onFailure { toast("Failed: ${it.message}") }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        val direct = intent.getStringExtra("tool")
        if (savedInstanceState == null && direct != null && !intent.hasExtra("uris")) {
            tool = direct
            if (direct in listOf("Merge", "Split", "Compress", "Page number", "Reorder / Extract", "Delete pages", "Rotate")) pick.launch(arrayOf("application/pdf"))
        }
        if (savedInstanceState == null) intent.getParcelableArrayListExtra<Uri>("uris")?.let { tool = intent.getStringExtra("tool")!!; value = intent.getStringExtra("value") ?: ""; run(it) }
        val tools = intent.getStringExtra("tool")?.let { listOf(it) } ?: listOf("Merge", "Reorder / Extract", "Delete pages", "Split", "Rotate",
            "Compress", "Lock", "Unlock", "Page number", "Watermark")
        setContent {
            CamTheme {
                CamSurface(intent.getStringExtra("tool") ?: "PDF tools") {
                    Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text("Page (3,1,5-7) / password / watermark") })
                        if (busy) Busy()
                        pending?.let { u ->
                            PagePicker(u, tool, { pending = null }) { chosen -> pending = null; value = chosen; run(listOf(u)) }
                        }
                        tools.forEach { name ->
                            Button({ tool = name; pick.launch(arrayOf("application/pdf")) },
                                Modifier.fillMaxWidth(), enabled = !busy) { Text(name) }
                        }
                    }
                }
            }
        }
    }
}
