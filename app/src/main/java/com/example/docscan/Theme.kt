package com.example.docscan

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.core.view.WindowCompat

object Look {
    var light by mutableStateOf(false)
    fun load(c: Context) {
        val night = c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        light = when (c.getSharedPreferences("look", 0).getInt("mode", 0)) {
            0 -> night != Configuration.UI_MODE_NIGHT_YES
            1 -> true
            else -> false
        }
    }
    @Suppress("DEPRECATION")
    fun paint(a: Activity) {
        load(a)
        val color = if (light) 0xFFF6F4EF.toInt() else 0xFF121312.toInt()
        a.window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(color))
        a.window.statusBarColor = color
        a.window.navigationBarColor = color
        WindowCompat.getInsetsController(a.window, a.window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
}

fun ink(c: Color) = if (Look.light) lerp(c, Color.Black, 0.5f) else c

private val dark = darkColorScheme(
    primary = Color(0xFF8FCBA8),
    onPrimary = Color(0xFF0C2418),
    primaryContainer = Color(0xFF22372C),
    onPrimaryContainer = Color(0xFFECEBE6),
    secondary = Color(0xFF8FCBA8),
    onSecondary = Color(0xFF0C2418),
    secondaryContainer = Color(0xFF22372C),
    onSecondaryContainer = Color(0xFFECEBE6),
    tertiary = Color(0xFF8FCBA8),
    onTertiary = Color(0xFF0C2418),
    background = Color(0xFF121312),
    onBackground = Color(0xFFECEBE6),
    surface = Color(0xFF121312),
    onSurface = Color(0xFFECEBE6),
    surfaceVariant = Color(0xFF1C1E1C),
    onSurfaceVariant = Color(0xFFA5A8A1),
    surfaceTint = Color(0xFF121312),
    surfaceContainerLowest = Color(0xFF1C1E1C),
    surfaceContainerLow = Color(0xFF1C1E1C),
    surfaceContainer = Color(0xFF1C1E1C),
    surfaceContainerHigh = Color(0xFF252825),
    surfaceContainerHighest = Color(0xFF252825),
    outline = Color(0xFF3A3E3A),
    outlineVariant = Color(0xFF3A3E3A))
private val bright = lightColorScheme(
    primary = Color(0xFF1F5C42),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDDEADF),
    onPrimaryContainer = Color(0xFF1B1C19),
    secondary = Color(0xFF1F5C42),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDDEADF),
    onSecondaryContainer = Color(0xFF1B1C19),
    tertiary = Color(0xFF1F5C42),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF6F4EF),
    onBackground = Color(0xFF1B1C19),
    surface = Color(0xFFF6F4EF),
    onSurface = Color(0xFF1B1C19),
    surfaceVariant = Color(0xFFFFFFFF),
    onSurfaceVariant = Color(0xFF5F625A),
    surfaceTint = Color(0xFFF6F4EF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFEEEBE3),
    surfaceContainerHighest = Color(0xFFEEEBE3),
    outline = Color(0xFFD8D4C9),
    outlineVariant = Color(0xFFD8D4C9))

val camColors: ColorScheme get() = if (Look.light) bright else dark

class CamApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Look.load(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: Activity) { Look.paint(a); AppLock.resume(a) }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) = AppLock.started()
            override fun onActivityPaused(a: Activity) {}
            override fun onActivityStopped(a: Activity) = AppLock.stopped()
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }
}
