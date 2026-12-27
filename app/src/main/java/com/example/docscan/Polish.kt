package com.example.docscan

import android.app.Activity
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
fun CamSurface(title: String?, content: @Composable () -> Unit) {
    val activity = LocalContext.current as Activity
    Surface(Modifier.fillMaxSize()) {
        Column {
            Row(Modifier.statusBarsPadding().padding(16.dp, 12.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                    .clickable { activity.finish() }, Alignment.Center) {
                    Icon(Icons.Rounded.ArrowBack, "Back")
                }
                Column(Modifier.padding(start = 14.dp)) {
                    Text(title ?: "Cam Doc", style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold)
                    Box(Modifier.padding(top = 4.dp).size(36.dp, 3.dp).clip(CircleShape)
                        .background(androidx.compose.ui.graphics.SolidColor(camColors.primary)))
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
}

object Progress {
    var done by mutableStateOf(0)
    var total by mutableStateOf(0)
    fun set(d: Int, t: Int) { done = d; total = t }
}

@Composable
fun Busy() {
    var seconds by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); seconds++ } }
    DisposableEffect(Unit) { onDispose { Progress.set(0, 0) } }
    val total = Progress.total
    val part = if (total > 0) Progress.done.toFloat() / total else 0f
    AlertDialog({}, {}, shape = RoundedCornerShape(28.dp),
        title = { Text(if (total > 0) "${(part * 100).toInt()}%" else "Working") },
        text = {
            Column {
                if (total > 0) LinearProgressIndicator({ part }, Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                Text((if (total > 0) "${Progress.done} of $total pages, " else "") + "$seconds s",
                    Modifier.padding(top = 12.dp))
            }
        })
}

@Composable
fun QuickActions() {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        fun list() = listOf(
            listOf("Import", "Image → PDF", Icons.Rounded.AddPhotoAlternate, ToolsActivity::class.java, Color(0xFF8FCBA8)),
            listOf("ID card", "ID both sides", Icons.Rounded.Badge, ModeActivity::class.java, Color(0xFF7DD3FC)),
            listOf("Sign", "Add signature", Icons.Rounded.Draw, ExtraActivity::class.java, Color(0xFFFDBA74)),
            listOf("Compress", "Compress", Icons.Rounded.Compress, PdfToolsActivity::class.java, Color(0xFFC4B5FD)))
        list().forEach { a ->
            val color = a[4] as Color
            Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable {
                    context.startActivity(Intent(context, a[3] as Class<*>).putExtra("tool", a[1] as String))
                }.padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(a[2] as androidx.compose.ui.graphics.vector.ImageVector, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                Text(a[0] as String, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
