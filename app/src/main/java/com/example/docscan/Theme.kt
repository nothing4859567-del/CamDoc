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
        light = when (c.getSharedPreferences("look", 0).getInt("mode", 2)) {
            0 -> night != Configuration.UI_MODE_NIGHT_YES
            1 -> true
            else -> false
        }
    }
    @Suppress("DEPRECATION")
    fun paint(a: Activity) {
        load(a)
        val color = if (light) 0xFFF4F7FB.toInt() else 0xFF071B26.toInt()
        a.window.statusBarColor = color
        a.window.navigationBarColor = color
        WindowCompat.getInsetsController(a.window, a.window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
}

fun ink(c: Color) = if (Look.light) lerp(c, Color.Black, 0.5f) else c

private val glass = Color(0x14FFFFFF)
private val dark = darkColorScheme(
    primary = Color(0xFF5EEAD4), onPrimary = Color(0xFF042F2E),
    secondaryContainer = Color(0x4D38BDF8), background = Color.Transparent, surface = Color.Transparent,
    onBackground = Color(0xFFF1F5F9), onSurface = Color(0xFFF1F5F9), onSurfaceVariant = Color(0xFF94A3B8),
    surfaceVariant = Color(0xFF13203A), surfaceContainerHighest = Color(0xFF13203A), surfaceContainerLow = Color(0xFF13203A),
    surfaceContainer = Color(0xFF182848), surfaceContainerHigh = Color(0xFF1C2E4F), outline = Color(0x33FFFFFF))
private val bright = lightColorScheme(
    primary = Color(0xFF0F766E), onPrimary = Color.White, secondaryContainer = Color(0xFFCCFBF1),
    background = Color(0xFFF4F7FB), surface = Color(0xFFF4F7FB),
    onBackground = Color(0xFF0F172A), onSurface = Color(0xFF0F172A), onSurfaceVariant = Color(0xFF475569),
    surfaceVariant = Color.White, surfaceContainerHighest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color.White, surfaceContainerHigh = Color.White)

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
