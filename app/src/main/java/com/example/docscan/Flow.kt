package com.example.docscan

import android.content.Intent
import androidx.compose.runtime.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private class Item(val label: String, val tool: String, val icon: ImageVector, val screen: Class<*>)
private class Section(val title: String, val color: Color, val items: List<Item>)

private fun sections(): List<Section> {
    val c = ToolsActivity::class.java
    val p = PdfToolsActivity::class.java
    val m = MoreActivity::class.java
    val e = ExtraActivity::class.java
    val s = StudioActivity::class.java
    return listOf(
        Section("Scan", Color(0xFF4FE3D0), listOf(
            Item("ID card", "ID card", Icons.Rounded.Badge, m),
            Item("Business card", "Business card", Icons.Rounded.ContactPage, m),
            Item("Passport", "Passport MRZ", Icons.Rounded.MenuBook, e),
            Item("Receipt", "Add receipt", Icons.Rounded.Receipt, e),
            Item("QR scan", "QR / Barcode", Icons.Rounded.QrCodeScanner, e),
            Item("Create QR", "Create QR", Icons.Rounded.QrCode2, s))),
        Section("Image", Color(0xFF7FB4FF), listOf(
            Item("Photo editor", "Photo Editor", Icons.Rounded.Palette, s),
            Item("Magic color", "Magic Color", Icons.Rounded.AutoAwesome, m),
            Item("Grayscale", "Grayscale", Icons.Rounded.Gradient, m),
            Item("B&W", "B&W", Icons.Rounded.FilterBAndW, m),
            Item("Blur repair", "Blur repair", Icons.Rounded.AutoFixHigh, c))),
        Section("Convert", Color(0xFFFFC66D), listOf(
            Item("Image to PDF", "Image → PDF", Icons.Rounded.PictureAsPdf, c),
            Item("Image to Word", "Image → Word", Icons.Rounded.Description, c),
            Item("Image to Text", "Image → Text", Icons.Rounded.TextFields, c),
            Item("To JPG", "Image → JPG", Icons.Rounded.Image, c),
            Item("To PNG", "Image → PNG", Icons.Rounded.Photo, c),
            Item("To WEBP", "Image → WEBP", Icons.Rounded.Transform, c),
            Item("PDF to Word", "PDF → Word", Icons.Rounded.Description, c),
            Item("PDF to Text", "PDF → Text", Icons.Rounded.TextFields, c),
            Item("PDF to JPG", "PDF → JPG", Icons.Rounded.Image, c),
            Item("Office to PDF", "Word/PPT → PDF", Icons.Rounded.PictureAsPdf, c),
            Item("Text to PDF", "Text → PDF", Icons.Rounded.NoteAdd, e),
            Item("Long image", "PDF → Long image", Icons.Rounded.ViewDay, s))),
        Section("PDF tools", Color(0xFFFF8F8F), listOf(
            Item("Merge", "Merge", Icons.Rounded.CallMerge, p),
            Item("Split", "Split", Icons.Rounded.ContentCut, p),
            Item("Reorder", "Reorder / Extract", Icons.Rounded.SwapVert, p),
            Item("Delete pages", "Delete pages", Icons.Rounded.Delete, p),
            Item("Rotate", "Rotate", Icons.Rounded.RotateRight, p),
            Item("Compress", "Compress", Icons.Rounded.Compress, p),
            Item("Lock", "Lock", Icons.Rounded.Lock, p),
            Item("Unlock", "Unlock", Icons.Rounded.LockOpen, p),
            Item("Page number", "Page number", Icons.Rounded.Numbers, p),
            Item("Watermark", "Watermark", Icons.Rounded.WaterDrop, p),
            Item("Signature", "Add signature", Icons.Rounded.Draw, e))),
        Section("Plus", Color(0xFF7CE38B), listOf(Item("Job photo", "Job photo", Icons.Rounded.Portrait, PlusActivity::class.java), Item("Signature size", "Job signature", Icons.Rounded.Gesture, PlusActivity::class.java), Item("Collage", "Collage", Icons.Rounded.Dashboard, PlusActivity::class.java), Item("PDF grayscale", "PDF grayscale", Icons.Rounded.Contrast, PlusActivity::class.java), Item("Auto backup", "Auto backup", Icons.Rounded.CloudSync, PlusActivity::class.java))),
        Section("More", Color(0xFFFF9ECF), listOf(Item("Photo sheet", "Photo sheet", Icons.Rounded.Face, Plus2Activity::class.java), Item("2 page in 1", "2 page in 1", Icons.Rounded.ViewAgenda, Plus2Activity::class.java), Item("Reverse pages", "Reverse pages", Icons.Rounded.SwapVert, Plus2Activity::class.java), Item("Read aloud", "Read aloud", Icons.Rounded.RecordVoiceOver, Plus2Activity::class.java), Item("Cleaner", "Cleaner", Icons.Rounded.CleaningServices, Plus2Activity::class.java))),
        Section("Secure", Color(0xFFFFD166), listOf(Item("Locked folder", "Locked folder", Icons.Rounded.Lock, VaultActivity::class.java), Item("Secure backup", "Secure backup", Icons.Rounded.Shield, VaultActivity::class.java))),
        Section("Edit", Color(0xFF6EE7F9), listOf(Item("Mark & hide", "Mark", Icons.Rounded.Draw, MarkActivity::class.java))),
        Section("Organize", Color(0xFFB8F27C), listOf(Item("Tags & merge", "Organize", Icons.Rounded.Label, OrganizeActivity::class.java))),
        Section("OCR pro", Color(0xFFFFB86B), listOf(Item("Searchable PDF", "Searchable PDF", Icons.Rounded.FindInPage, OcrProActivity::class.java), Item("OCR edit", "OCR edit", Icons.Rounded.EditNote, OcrProActivity::class.java))),
        Section("Scan modes", Color(0xFF8EA8FF), listOf(Item("Book", "Book", Icons.Rounded.MenuBook, ModeActivity::class.java), Item("Whiteboard", "Whiteboard", Icons.Rounded.Dashboard, ModeActivity::class.java), Item("ID both sides", "ID both sides", Icons.Rounded.Badge, ModeActivity::class.java), Item("Auto name", "Auto name", Icons.Rounded.DriveFileRenameOutline, ModeActivity::class.java))),
        Section("Office", Color(0xFFFF9F80), listOf(Item("PDF to PPT", "PDF to PPT", Icons.Rounded.Slideshow, OfficeActivity::class.java), Item("Table to Excel", "Table to Excel", Icons.Rounded.TableChart, OfficeActivity::class.java))),
        Section("Forms", Color(0xFF86EFAC), listOf(Item("Fill & sign", "Fill", Icons.Rounded.BorderColor, FillActivity::class.java))),
        Section("Smart", Color(0xFF67E8F9), listOf(Item("Smart search", "Smart search", Icons.Rounded.ManageSearch, SmartActivity::class.java))),
        Section("Reminder", Color(0xFFFCA5A5), listOf(Item("Expiry reminder", "Expiry reminder", Icons.Rounded.Notifications, RemindActivity::class.java))),
        Section("Study", Color(0xFFFCD34D), listOf(Item("Study mode", "Study mode", Icons.Rounded.School, StudyActivity::class.java))),
        Section("Share", Color(0xFF93C5FD), listOf(Item("Wi-Fi share", "Wi-Fi share", Icons.Rounded.Wifi, WifiActivity::class.java))),
        Section("PDF plus", Color(0xFFF9A8D4), listOf(Item("Excel to PDF", "Excel to PDF", Icons.Rounded.TableChart, PdfPlusActivity::class.java), Item("HTML to PDF", "HTML to PDF", Icons.Rounded.Language, PdfPlusActivity::class.java), Item("Repair PDF", "Repair PDF", Icons.Rounded.Build, PdfPlusActivity::class.java), Item("Crop PDF", "Crop PDF", Icons.Rounded.Crop, PdfPlusActivity::class.java), Item("Compare PDF", "Compare PDF", Icons.Rounded.Compare, PdfPlusActivity::class.java), Item("PDF to Markdown", "PDF to Markdown", Icons.Rounded.Code, PdfPlusActivity::class.java), Item("Translate PDF", "Translate PDF", Icons.Rounded.Translate, PdfPlusActivity::class.java))),
        Section("Study", Color(0xFFFCD34D), listOf(Item("AI summary", "AI summary", Icons.Rounded.AutoAwesome, AiActivity::class.java))),
        Section("Study", Color(0xFFFCD34D), listOf(Item("Templates", "Templates", Icons.Rounded.Description, TemplateActivity::class.java))),
        Section("Organize", Color(0xFFB8F27C), listOf(Item("Batch rename", "Batch rename", Icons.Rounded.DriveFileRenameOutline, BatchActivity::class.java))),
        Section("Utility", Color(0xFFC3A6FF), listOf(
            Item("Expense CSV", "Expense CSV export", Icons.Rounded.TableChart, e),
            Item("Backup", "Backup", Icons.Rounded.Backup, e),
            Item("Restore", "Restore", Icons.Rounded.Restore, e))))
}

private fun grouped(): List<Section> {
    val old = sections()
    val items = old.flatMap { it.items }.filter { it.tool != "ID card" }
    fun titled(vararg t: String) = old.filter { it.title in t }.flatMap { it.items }.map { it.label }
    val image = titled("Image") + listOf("Job photo", "Signature size", "Collage", "Photo sheet")
    val pdf = titled("PDF tools", "PDF plus", "Forms", "Edit") +
        listOf("PDF grayscale", "2 page in 1", "Reverse pages")
    val groups = listOf(
        Triple("Scan", Color(0xFF4FE3D0), titled("Scan", "Scan modes")),
        Triple("Convert", Color(0xFFFFC66D), titled("Convert", "Office")),
        Triple("PDF", Color(0xFFFF8F8F), pdf),
        Triple("Image", Color(0xFF7FB4FF), image),
        Triple("Text & study", Color(0xFFFFB86B), titled("OCR pro", "Smart", "Study") + "Read aloud"))
    val used = groups.flatMap { it.third }.toSet()
    return groups.map { g -> Section(g.first, g.second, items.filter { it.label in g.third }) } +
        Section("Files & security", Color(0xFFC3A6FF), items.filter { it.label !in used })
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FlowTools() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("favtools", 0) }
    var favs by remember { mutableStateOf(prefs.getStringSet("f", emptySet())!!.toSet()) }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("All") }
    val perRow = maxOf(4, androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp / 100)
    val all = remember { grouped() }
    val favorite = Section("Favorite", Color(0xFFFDE047), all.flatMap { it.items }.filter { it.tool in favs })
    val shown = (if (category == "All") listOf(favorite) + all else all.filter { it.title == category })
        .map { s -> Section(s.title, s.color, s.items.filter { it.label.contains(query, true) }) }
        .filter { it.items.isNotEmpty() }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("Tools", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("Long press to add a favorite", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            TextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, null) }, placeholder = { Text("Search tools") },
                shape = RoundedCornerShape(14.dp), colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("All") + all.map { it.title }) { name ->
                    FilterChip(category == name, { category = name }, { Text(name) })
                }
            }
        }
        items(shown) { section ->
            CamCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                Text(section.title, Modifier.padding(18.dp, 16.dp, 18.dp, 6.dp), color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                section.items.chunked(perRow).forEach { row ->
                    Row(Modifier.padding(horizontal = 6.dp)) {
                        row.forEach { item ->
                            Column(Modifier.weight(1f).press().clip(RoundedCornerShape(18.dp)).combinedClickable(
                                onClick = {
                                    context.startActivity(Intent(context, item.screen).putExtra("tool", item.tool))
                                },
                                onLongClick = {
                                    favs = if (item.tool in favs) favs - item.tool else favs + item.tool
                                    prefs.edit().putStringSet("f", favs).apply()
                                }).padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(54.dp).clip(RoundedCornerShape(18.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer), Alignment.Center) {
                                    Icon(item.icon, null, Modifier.size(27.dp), tint = MaterialTheme.colorScheme.primary)
                                }
                                Text(item.label, Modifier.padding(top = 7.dp), textAlign = TextAlign.Center,
                                    maxLines = 2, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}
