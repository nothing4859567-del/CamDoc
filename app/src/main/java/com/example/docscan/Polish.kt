package com.example.docscan

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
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
            Row(Modifier.statusBarsPadding().padding(12.dp).fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF14B8A6), Color(0xFF2563EB))))
                .padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ activity.finish() }) { Icon(Icons.Rounded.ArrowBack, "Back") }
                Text(title ?: "Cam Doc", style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
}

@Composable
fun Busy() {
    var seconds by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); seconds++ } }
    AlertDialog({}, {}, icon = { CircularProgressIndicator() },
        title = { Text("Kaj cholche...") }, text = { Text("$seconds second") })
}
