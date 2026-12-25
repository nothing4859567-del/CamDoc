package com.example.docscan

import android.graphics.*
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.*
import java.util.zip.*
import kotlin.concurrent.thread

private const val PKG = "http://schemas.openxmlformats.org/package/2006"
private const val DOC = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
private const val CT = "application/vnd.openxmlformats-officedocument"
private const val NS = """xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="$DOC" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main""""
private const val TREE = """<p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>"""

private fun ZipOutputStream.add(name: String, data: ByteArray) { putNextEntry(ZipEntry(name)); write(data) }
private fun ZipOutputStream.add(name: String, text: String) = add(name, text.toByteArray())
private fun rels(vararg list: Pair<String, String>) = """<Relationships xmlns="$PKG/relationships">""" +
    list.mapIndexed { i, (type, target) ->
        """<Relationship Id="rId${i + 1}" Type="$DOC/$type" Target="$target"/>""" }.joinToString("") +
    "</Relationships>"
private fun types(parts: List<Pair<String, String>>) = """<Types xmlns="$PKG/content-types">""" +
    """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
    """<Default Extension="xml" ContentType="application/xml"/><Default Extension="jpeg" ContentType="image/jpeg"/>""" +
    parts.joinToString("") { (name, type) -> """<Override PartName="/$name" ContentType="$CT.$type+xml"/>""" } +
    "</Types>"

private fun theme(): String {
    val colors = listOf("dk1" to "000000", "lt1" to "FFFFFF", "dk2" to "1F3864", "lt2" to "EEEEEE",
        "accent1" to "4472C4", "accent2" to "ED7D31", "accent3" to "A5A5A5", "accent4" to "FFC000",
        "accent5" to "5B9BD5", "accent6" to "70AD47", "hlink" to "0563C1", "folHlink" to "954F72")
        .joinToString("") { (n, c) -> """<a:$n><a:srgbClr val="$c"/></a:$n>""" }
    val font = """<a:latin typeface="Calibri"/><a:ea typeface=""/><a:cs typeface=""/>"""
    val fill = """<a:solidFill><a:schemeClr val="phClr"/></a:solidFill>"""
    val line = """<a:ln w="9525">$fill</a:ln>"""
    val effect = "<a:effectStyle><a:effectLst/></a:effectStyle>"
    return """<a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" name="Cam"><a:themeElements>""" +
        """<a:clrScheme name="Cam">$colors</a:clrScheme>""" +
        """<a:fontScheme name="Cam"><a:majorFont>$font</a:majorFont><a:minorFont>$font</a:minorFont></a:fontScheme>""" +
        """<a:fmtScheme name="Cam"><a:fillStyleLst>${fill.repeat(3)}</a:fillStyleLst><a:lnStyleLst>${line.repeat(3)}</a:lnStyleLst>""" +
        """<a:effectStyleLst>${effect.repeat(3)}</a:effectStyleLst><a:bgFillStyleLst>${fill.repeat(3)}</a:bgFillStyleLst></a:fmtScheme>""" +
        "</a:themeElements></a:theme>"
}

private fun pptx(input: File, out: File) {
    ZipOutputStream(out.outputStream()).use { z ->
        var count = 0
        val width = 9144000L
        var height = 6858000L
        pages(input) { n, b ->
            if (n == 0) height = (width * b.height / b.width).coerceIn(914400L, 50000000L)
            val scale = minOf(width.toDouble() / b.width, height.toDouble() / b.height)
            val w = (b.width * scale).toLong()
            val h = (b.height * scale).toLong()
            val jpg = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            z.add("ppt/media/image${n + 1}.jpeg", jpg.toByteArray())
            z.add("ppt/slides/slide${n + 1}.xml", """<p:sld $NS><p:cSld><p:spTree>$TREE<p:pic><p:nvPicPr><p:cNvPr id="2" name="Page"/><p:cNvPicPr/><p:nvPr/></p:nvPicPr><p:blipFill><a:blip r:embed="rId2"/><a:stretch><a:fillRect/></a:stretch></p:blipFill><p:spPr><a:xfrm><a:off x="${(width - w) / 2}" y="${(height - h) / 2}"/><a:ext cx="$w" cy="$h"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr></p:pic></p:spTree></p:cSld></p:sld>""")
            z.add("ppt/slides/_rels/slide${n + 1}.xml.rels",
                rels("slideLayout" to "../slideLayouts/slideLayout1.xml", "image" to "../media/image${n + 1}.jpeg"))
            count++
        }
        val ids = (0 until count).joinToString("") { """<p:sldId id="${256 + it}" r:id="rId${it + 2}"/>""" }
        z.add("ppt/presentation.xml", """<p:presentation $NS><p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId1"/></p:sldMasterIdLst><p:sldIdLst>$ids</p:sldIdLst><p:sldSz cx="$width" cy="$height"/><p:notesSz cx="6858000" cy="9144000"/></p:presentation>""")
        val links = listOf("slideMaster" to "slideMasters/slideMaster1.xml") +
            (1..count).map { "slide" to "slides/slide$it.xml" } + ("theme" to "theme/theme1.xml")
        z.add("ppt/_rels/presentation.xml.rels", rels(*links.toTypedArray()))
        z.add("ppt/slideMasters/slideMaster1.xml", """<p:sldMaster $NS><p:cSld><p:spTree>$TREE</p:spTree></p:cSld><p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/><p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst></p:sldMaster>""")
        z.add("ppt/slideMasters/_rels/slideMaster1.xml.rels",
            rels("slideLayout" to "../slideLayouts/slideLayout1.xml", "theme" to "../theme/theme1.xml"))
        z.add("ppt/slideLayouts/slideLayout1.xml", """<p:sldLayout $NS type="blank"><p:cSld><p:spTree>$TREE</p:spTree></p:cSld></p:sldLayout>""")
        z.add("ppt/slideLayouts/_rels/slideLayout1.xml.rels", rels("slideMaster" to "../slideMasters/slideMaster1.xml"))
        z.add("ppt/theme/theme1.xml", theme())
        z.add("_rels/.rels", rels("officeDocument" to "ppt/presentation.xml"))
        z.add("[Content_Types].xml", types(listOf(
            "ppt/presentation.xml" to "presentationml.presentation.main",
            "ppt/slideMasters/slideMaster1.xml" to "presentationml.slideMaster",
            "ppt/slideLayouts/slideLayout1.xml" to "presentationml.slideLayout",
            "ppt/theme/theme1.xml" to "theme") +
            (1..count).map { "ppt/slides/slide$it.xml" to "presentationml.slide" }))
    }
}

private class Word(val text: String, val box: Rect)

private fun table(words: List<Word>): List<List<String>> {
    if (words.isEmpty()) return emptyList()
    val height = words.map { it.box.height() }.sorted()[words.size / 2]
    val rows = mutableListOf<MutableList<Word>>()
    words.sortedBy { it.box.centerY() }.forEach { w ->
        val row = rows.lastOrNull()
        if (row != null && w.box.centerY() - row[0].box.centerY() < height * 0.6) row.add(w)
        else rows.add(mutableListOf(w))
    }
    val cells = rows.map { row ->
        val list = mutableListOf<Word>()
        row.sortedBy { it.box.left }.forEach { w ->
            val last = list.lastOrNull()
            if (last != null && w.box.left - last.box.right < height) {
                val box = Rect(last.box).apply { union(w.box) }
                list[list.lastIndex] = Word(last.text + " " + w.text, box)
            } else list.add(w)
        }
        list
    }
    val columns = mutableListOf<Int>()
    cells.flatten().map { it.box.left }.sorted().forEach {
        if (columns.isEmpty() || it - columns.last() > height * 2) columns.add(it)
    }
    return cells.map { row ->
        val out = MutableList(columns.size) { "" }
        row.forEach { c ->
            val i = columns.indexOfLast { it <= c.box.left }.coerceAtLeast(0)
            out[i] = (out[i] + " " + c.text).trim()
        }
        out
    }
}

private fun column(n: Int): String = (if (n >= 26) column(n / 26 - 1) else "") + ('A' + n % 26)

private fun xlsx(sheets: List<List<List<String>>>, out: File) {
    val main = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    val number = Regex("-?(0|[1-9]\\d{0,11})(\\.\\d+)?")
    fun esc(s: String) = s.filter { it >= ' ' }.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    ZipOutputStream(out.outputStream()).use { z ->
        sheets.forEachIndexed { s, rows ->
            val body = rows.mapIndexed { r, row ->
                """<row r="${r + 1}">""" + row.mapIndexed { c, v ->
                    val ref = column(c) + (r + 1)
                    if (v.matches(number)) """<c r="$ref"><v>$v</v></c>"""
                    else """<c r="$ref" t="inlineStr"><is><t>${esc(v)}</t></is></c>"""
                }.joinToString("") + "</row>"
            }.joinToString("")
            z.add("xl/worksheets/sheet${s + 1}.xml", """<worksheet xmlns="$main"><sheetData>$body</sheetData></worksheet>""")
        }
        val list = sheets.indices.joinToString("") { """<sheet name="Page ${it + 1}" sheetId="${it + 1}" r:id="rId${it + 1}"/>""" }
        z.add("xl/workbook.xml", """<workbook xmlns="$main" xmlns:r="$DOC"><sheets>$list</sheets></workbook>""")
        z.add("xl/_rels/workbook.xml.rels",
            rels(*sheets.indices.map { "worksheet" to "worksheets/sheet${it + 1}.xml" }.toTypedArray()))
        z.add("_rels/.rels", rels("officeDocument" to "xl/workbook.xml"))
        z.add("[Content_Types].xml", types(listOf("xl/workbook.xml" to "spreadsheetml.sheet.main") +
            sheets.indices.map { "xl/worksheets/sheet${it + 1}.xml" to "spreadsheetml.worksheet" }))
    }
}

class OfficeActivity : ComponentActivity() {
    private var busy by mutableStateOf(false)
    private var tool = ""

    private val pick = registerForActivityResult(GalleryPick()) { list ->
        if (list.isEmpty()) finish() else run(list[0])
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun excel(input: File, isPdf: Boolean, out: File) {
        ocr(this) { }
        val api = TessBaseAPI()
        check(api.init(File(filesDir, "tess").absolutePath, "ben+eng")) { "OCR chalu hoy ni" }
        val sheets = mutableListOf<List<List<String>>>()
        fun read(b: Bitmap) {
            api.setImage(b)
            api.utF8Text
            val words = mutableListOf<Word>()
            api.resultIterator?.let { it ->
                val level = TessBaseAPI.PageIteratorLevel.RIL_WORD
                it.begin()
                do {
                    val text = it.getUTF8Text(level)?.trim()
                    if (!text.isNullOrEmpty() && text != "|") words.add(Word(text, it.getBoundingRect(level)))
                } while (it.next(level))
                it.delete()
            }
            sheets.add(table(words))
        }
        try {
            if (isPdf) pages(input) { _, b -> read(b) }
            else {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(input.path, options)
                var sample = 1
                while (maxOf(options.outWidth, options.outHeight) / sample > 2800) sample *= 2
                read(BitmapFactory.decodeFile(input.path, BitmapFactory.Options().apply { inSampleSize = sample })!!)
            }
        } finally { api.recycle() }
        check(sheets.any { it.isNotEmpty() }) { "Kono lekha paoa jay ni" }
        xlsx(sheets, out)
    }

    private fun run(uri: Uri) {
        busy = true
        thread {
            val r = runCatching {
                val input = File(cacheDir, "office_in")
                contentResolver.openInputStream(uri)!!.use { i -> input.outputStream().use { i.copyTo(it) } }
                if (tool == "PDF to PPT") File(cacheDir, "office.pptx").also { pptx(input, it) }
                else File(cacheDir, "office.xlsx").also {
                    excel(input, contentResolver.getType(uri) == "application/pdf", it)
                }
            }
            runOnUiThread {
                busy = false
                r.onSuccess { deliver(it); finish() }.onFailure { toast("Hoy ni: ${it.message}") }
            }
        }
    }

    private fun choose() = pick.launch(
        if (tool == "PDF to PPT") arrayOf("application/pdf") else arrayOf("application/pdf", "image/*"))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tool = intent.getStringExtra("tool") ?: "PDF to PPT"
        if (savedInstanceState == null) choose()
        setContent {
            MaterialTheme(colorScheme = camColors) {
                CamSurface(tool) {
                    Column(Modifier.padding(16.dp)) {
                        if (!busy) Button({ choose() }) { Text("File bachun") }
                    }
                    if (busy) Busy()
                }
            }
        }
    }
}
