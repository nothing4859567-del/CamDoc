package com.example.docscan

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private var splashDone = false

@Composable
fun Modifier.pop(): Modifier {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 300f)) }
    return graphicsLayer {
        scaleX = 0.8f + 0.2f * a.value
        scaleY = scaleX
        alpha = a.value.coerceIn(0f, 1f)
    }
}

@Composable
fun Splash() {
    var show by remember { mutableStateOf(!splashDone) }
    LaunchedEffect(Unit) { delay(1400); splashDone = true; show = false }
    AnimatedVisibility(show, Modifier.zIndex(1f), enter = EnterTransition.None, exit = fadeOut(tween(400))) {
        Surface(Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color(if (Look.light) 0xFFF6F4EF else 0xFF121312)) {
            Box(Modifier.safeDrawingPadding()) {
                Text("Cam Doc", Modifier.align(Alignment.Center).pop(), fontSize = 40.sp,
                    color = MaterialTheme.colorScheme.primary)
                Text("created by\nMUSK", Modifier.align(Alignment.BottomCenter).padding(bottom = androidx.compose.ui.unit.Dp(32f)),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, letterSpacing = 3.sp)
            }
        }
    }
}
