package com.example.docscan

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

fun tr(s: String) = s

@Composable
fun Welcome() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("app", 0) }
    var seen by remember { mutableStateOf(prefs.getBoolean("seen", false)) }
    var page by remember { mutableStateOf(0) }
    if (seen) return
    val (icon, title, text) = listOf(
        Triple(Icons.Rounded.DocumentScanner, "Scan", "Turn paper into clean PDFs"),
        Triple(Icons.Rounded.GridView, "Tools", "Convert, PDF and OCR in one place"),
        Triple(Icons.Rounded.Lock, "Secure", "Protect important files with a password"))[page]
    Surface(Modifier.fillMaxSize().zIndex(0.5f), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            Icon(icon, null, Modifier.size(96.dp), tint = MaterialTheme.colorScheme.primary)
            Text(title, Modifier.padding(top = 24.dp), style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold)
            Text(text, Modifier.padding(top = 12.dp), textAlign = TextAlign.Center)
            Spacer(Modifier.weight(1f))
            Text("${page + 1} / 3")
            Button({
                if (page < 2) page++ else { prefs.edit().putBoolean("seen", true).apply(); seen = true }
            }, Modifier.fillMaxWidth().padding(top = 12.dp)) { Text(if (page < 2) "Next" else "Get started") }
        }
    }
}
