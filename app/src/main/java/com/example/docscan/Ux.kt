package com.example.docscan

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView

fun Modifier.press(): Modifier = composed {
    val view = LocalView.current
    var down by remember { mutableStateOf(false) }
    val size by animateFloatAsState(if (down) 0.92f else 1f,
        spring(dampingRatio = 0.45f, stiffness = 500f), label = "press")
    graphicsLayer { scaleX = size; scaleY = size }.pointerInput(Unit) {
        awaitEachGesture {
            val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            down = true
            var moved = false
            do {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes
                    .firstOrNull { it.id == first.id } ?: break
                if ((change.position - first.position).getDistance() > viewConfiguration.touchSlop) {
                    moved = true
                    down = false
                }
            } while (change.pressed)
            down = false
            if (!moved) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }
}
