package com.example.docscan

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Swipe(enabled: Boolean, modifier: Modifier, share: () -> Unit, delete: () -> Unit,
          content: @Composable () -> Unit) {
    if (!enabled) { Box(modifier) { content() }; return }
    val view = LocalView.current
    val onShare by rememberUpdatedState(share)
    val onDelete by rememberUpdatedState(delete)
    var last by remember { mutableStateOf(0L) }
    val state = rememberSwipeToDismissBoxState(
        positionalThreshold = { it * 0.4f },
        confirmValueChange = { value ->
            val now = SystemClock.elapsedRealtime()
            if (value != SwipeToDismissBoxValue.Settled && now - last > 800) {
                last = now
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                if (value == SwipeToDismissBoxValue.StartToEnd) onShare() else onDelete()
            }
            false
        })
    SwipeToDismissBox(state, modifier = modifier, backgroundContent = {
        val direction = state.dismissDirection
        if (direction != SwipeToDismissBoxValue.Settled) {
            val sharing = direction == SwipeToDismissBoxValue.StartToEnd
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))
                .background(if (sharing) Color(0xFF2563EB) else Color(0xFFDC2626)).padding(24.dp),
                if (sharing) Alignment.CenterStart else Alignment.CenterEnd) {
                Icon(if (sharing) Icons.Rounded.Share else Icons.Rounded.Delete, null, tint = Color.White)
            }
        }
    }) { content() }
}
