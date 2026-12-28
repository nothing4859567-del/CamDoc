package com.example.docscan

import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
fun CamSurface(title: String?, content: @Composable () -> Unit) {
    val activity = LocalContext.current as Activity
    Surface(Modifier.fillMaxSize()) {
        Column {
            Row(Modifier.statusBarsPadding().padding(8.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton({ activity.finish() }) { Icon(Icons.Rounded.ArrowBack, "Back") }
                Text(title ?: "Cam Doc", Modifier.padding(start = 8.dp), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
            }
            Surface(Modifier.fillMaxWidth().height(1.dp), shadowElevation = 4.dp,
                color = MaterialTheme.colorScheme.outlineVariant) {}
            Box(Modifier.weight(1f).fillMaxWidth().appear(1)) { content() }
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
    AlertDialog({}, {},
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
