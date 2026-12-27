package com.example.docscan

import android.app.Activity
import android.content.Intent
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

object AppLock {
    var ok = false
    private var open = 0
    private var leftAt = 0L

    fun started() {
        if (open++ == 0 && leftAt != 0L && SystemClock.elapsedRealtime() - leftAt > 60000) ok = false
    }

    fun stopped() {
        if (--open == 0) leftAt = SystemClock.elapsedRealtime()
    }

    fun resume(a: Activity) {
        if (ok || a is LockActivity) return
        if (a.getSharedPreferences("pins", 0).getString("pin", "") == "") return
        a.startActivity(Intent(a, LockActivity::class.java))
    }
}

class LockActivity : ComponentActivity() {
    private fun unlock() { AppLock.ok = true; finish() }

    private fun finger() {
        BiometricPrompt.Builder(this).setTitle("Cam Doc")
            .setNegativeButton("Use PIN", mainExecutor) { _, _ -> }.build()
            .authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = unlock()
            })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val saved = getSharedPreferences("pins", MODE_PRIVATE).getString("pin", "")
        setContent {
            MaterialTheme(colorScheme = camColors) {
                BackHandler { moveTaskToBack(true) }
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().padding(32.dp), Arrangement.Center,
                        Alignment.CenterHorizontally) {
                        var pin by remember { mutableStateOf("") }
                        Text("Cam Doc is locked", style = MaterialTheme.typography.titleLarge)
                        OutlinedTextField(pin, { pin = it }, singleLine = true, label = { Text("PIN") },
                            visualTransformation = PasswordVisualTransformation())
                        Button({
                            if (pin == saved) unlock()
                            else Toast.makeText(this@LockActivity, "Wrong PIN", Toast.LENGTH_SHORT).show()
                        }) { Text("Unlock") }
                        TextButton({ finger() }) { Text("Fingerprint") }
                    }
                }
            }
        }
    }
}
