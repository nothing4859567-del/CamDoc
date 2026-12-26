package com.example.docscan

import android.os.Bundle
import android.util.Base64
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File
import java.net.*
import java.security.SecureRandom
import kotlin.concurrent.thread

class WifiActivity : ComponentActivity() {
    private var server: ServerSocket? = null
    private var address by mutableStateOf("")
    private var code by mutableStateOf("")
    @Volatile private var wrong = 0

    private fun localIp() = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && listOf("wlan", "swlan", "ap").any { p -> it.name.startsWith(p) } }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    private fun start() {
        val ip = localIp()
        if (ip == null) { address = "Connect to Wi-Fi, then open this screen again"; return }
        val socket = runCatching { ServerSocket(8080) }.getOrElse { ServerSocket(0) }
        server = socket
        wrong = 0
        code = (100000 + SecureRandom().nextInt(900000)).toString()
        address = "http://$ip:${socket.localPort}"
        val files = File(filesDir, "docs").walk().filter { it.isFile && it.extension == "pdf" }
            .toList().sortedByDescending { it.lastModified() }
        val password = code
        thread {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                thread { runCatching { serve(client, files, password) } }
            }
        }
    }

    private fun serve(client: Socket, files: List<File>, password: String) = client.use { c ->
        c.soTimeout = 15000
        val input = c.getInputStream().bufferedReader()
        val path = input.readLine()?.split(" ")?.getOrNull(1) ?: return@use
        var auth = ""
        for (i in 0 until 60) {
            val line = input.readLine() ?: break
            if (line.isEmpty()) break
            if (line.startsWith("Authorization: Basic ", true)) auth = line.substring(21).trim()
        }
        val out = c.getOutputStream()
        fun head(status: String, type: String, length: Long, extra: String = "") = out.write(
            ("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: $length\r\n" +
                "Cache-Control: no-store\r\nConnection: close\r\n$extra\r\n").toByteArray())
        val given = runCatching { String(Base64.decode(auth, Base64.DEFAULT)).substringAfter(':') }.getOrDefault("")
        if (wrong >= 10 || given != password) {
            if (auth.isNotEmpty()) wrong++
            if (wrong >= 10) runOnUiThread { server?.close(); address = "Stopped: too many wrong passwords" }
            head("401 Unauthorized", "text/plain", 0, "WWW-Authenticate: Basic realm=\"Cam Doc\"\r\n")
            return@use
        }
        val file = if (path.startsWith("/f/")) path.drop(3).toIntOrNull()?.let { files.getOrNull(it) } else null
        if (file != null && file.exists()) {
            val name = URLEncoder.encode(file.name, "UTF-8").replace("+", "%20")
            head("200 OK", "application/pdf", file.length(),
                "Content-Disposition: attachment; filename*=UTF-8''$name\r\n")
            file.inputStream().use { it.copyTo(out) }
        } else {
            val rows = files.mapIndexed { n, f ->
                val safe = f.name.replace("&", "&amp;").replace("<", "&lt;")
                "<li><a href=\"/f/$n\">$safe</a> (${f.length() / 1024} KB)</li>"
            }.joinToString("")
            val page = ("<!doctype html><meta charset=\"utf-8\"><title>Cam Doc</title>" +
                "<body style=\"font-family:sans-serif;max-width:700px;margin:40px auto\">" +
                "<h1>Cam Doc</h1><ul style=\"line-height:2\">$rows</ul>").toByteArray()
            head("200 OK", "text/html; charset=utf-8", page.size.toLong())
            out.write(page)
        }
        out.flush()
    }

    override fun onStart() {
        super.onStart()
        runCatching { start() }.onFailure { address = "Could not start: ${it.message}" }
    }

    override fun onStop() {
        server?.close()
        server = null
        code = ""
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme(colorScheme = camColors) {
                CamSurface("Wi-Fi share") {
                    Column(Modifier.padding(24.dp), Arrangement.spacedBy(14.dp)) {
                        Text("Open this address in the computer browser")
                        Text(address, style = MaterialTheme.typography.headlineSmall)
                        Text("Password (leave user name empty)")
                        Text(code, style = MaterialTheme.typography.displaySmall)
                        Text("Use only on a Wi-Fi you trust. Sharing stops when you leave this screen.")
                    }
                }
            }
        }
    }
}
