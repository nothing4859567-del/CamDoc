package com.example.docscan

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

private val glass = Color(0x1FFFFFFF)
val camColors = darkColorScheme(
    primary = Color(0xFF4FE3D0), onPrimary = Color(0xFF00302C),
    secondaryContainer = Color(0x553D8BFF), background = Color.Transparent, surface = Color.Transparent,
    onBackground = Color.White, onSurface = Color.White, surfaceVariant = glass,
    surfaceContainerHighest = glass, surfaceContainerLow = glass,
    surfaceContainer = Color(0xF2102A45), surfaceContainerHigh = Color(0xFF14304F))
