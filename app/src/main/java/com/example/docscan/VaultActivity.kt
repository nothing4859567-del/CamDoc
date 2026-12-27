package com.example.docscan

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.io.*
import java.security.SecureRandom
import java.util.UUID
import java.util.zip.*
import javax.crypto.*
import javax.crypto.spec.*
import kotlin.concurrent.thread

private fun random(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }

private fun keyOf(password: String, salt: ByteArray) = SecretKeySpec(
    SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
        .generateSecret(PBEKeySpec(password.toCharArray(), salt, 150000, 256)).encoded, "AES")

private fun seal(key: SecretKeySpec, name: String, data: ByteArray): ByteArray {
    val plain = ByteArrayOutputStream()
    DataOutputStream(plain).apply { writeUTF(name); write(data); flush() }
    val iv = random(12)
    val c = Cipher.getInstance("AES/GCM/NoPadding")
    c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
    return iv + c.doFinal(plain.toByteArray())
}

private fun unseal(key: SecretKeySpec, blob: ByteArray): Pair<String, ByteArray> {
    val c = Cipher.getInstance("AES/GCM/NoPadding")
    c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob, 0, 12))
    val input = DataInputStream(ByteArrayInputStream(c.doFinal(blob, 12, blob.size - 12)))
    val name = input.readUTF()
    return name to input.readBytes()
}

class VaultActivity : ComponentActivity() {
    private var busy by mutableStateOf(false)
    private var key by mutableStateOf<SecretKeySpec?>(null)
    private var locked by mutableStateOf(listOf<Pair<File, String>>())
    private var scans by mutableStateOf(listOf<File>())
    private var password by mutableStateOf("")
    private var opening = false

    private val vault by lazy { File(filesDir, "vault").apply { mkdirs() } }
    private val docs by lazy { File(filesDir, "docs").apply { mkdirs() } }
    private val temp by lazy { File(cacheDir, "preview/vault") }

    private val pick = registerForActivityResult(GalleryPick()) { list ->
        list.firstOrNull()?.let { restore(it) }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun work(block: () -> (() -> Unit)) {
        busy = true
        thread {
            val r = runCatching { block() }
            runOnUiThread {
                busy = false
                r.mapCatching { it() }.onFailure {
                    toast(if (it is AEADBadTagException) "Wrong password" else "Failed: ${it.message}")
                }
            }
        }
    }

    private fun items(k: SecretKeySpec) = vault.listFiles()!!.filter { it.extension == "bin" }
        .map { it to unseal(k, it.readBytes()).first }.sortedBy { it.second }

    private fun refresh() { scans = docs.walk().filter { it.isFile && it.extension == "pdf" }.toList() }

    private fun unlock() {
        val typed = password
        if (typed.length < 6) return toast("Use at least 6 characters")
        work {
            val saltFile = File(vault, "salt")
            val check = File(vault, "check")
            if (!check.exists()) {
                val salt = if (saltFile.exists()) saltFile.readBytes() else random(16).also { saltFile.writeBytes(it) }
                check.writeBytes(seal(keyOf(typed, salt), "ok", ByteArray(0)))
            }
            val k = keyOf(typed, saltFile.readBytes())
            unseal(k, check.readBytes())
            val list = items(k)
            val next = { key = k; locked = list; password = ""; refresh() }
            next
        }
    }

    private fun lock(f: File) {
        val k = key ?: return
        work {
            val out = File(vault, "${UUID.randomUUID()}.bin")
            out.writeBytes(seal(k, f.name, f.readBytes()))
            check(unseal(k, out.readBytes()).second.size.toLong() == f.length())
            File(filesDir, "index/${f.lastModified()}_${f.length()}.txt").delete()
            f.delete()
            File(filesDir, "text/${f.nameWithoutExtension}.txt").delete()
            val list = items(k)
            val next = { locked = list; refresh() }
            next
        }
    }

    private fun release(f: File) {
        val k = key ?: return
        work {
            val (name, data) = unseal(k, f.readBytes())
            var out = File(docs, name)
            if (out.exists()) out = File(docs, "${out.nameWithoutExtension}_${stamp()}.pdf")
            out.writeBytes(data)
            f.delete()
            val list = items(k)
            val next = { locked = list; refresh() }
            next
        }
    }

    private fun view(f: File) {
        val k = key ?: return
        work {
            val (name, data) = unseal(k, f.readBytes())
            val out = File(temp.apply { mkdirs() }, name)
            out.writeBytes(data)
            val next = {
                opening = true
                startActivity(Intent(this, PreviewActivity::class.java).putExtra("path", out.path))
            }
            next
        }
    }

    private fun backup() {
        val typed = password
        if (typed.length < 6) return toast("Use at least 6 characters")
        work {
            val salt = random(16)
            val k = keyOf(typed, salt)
            val out = File(cacheDir, "secure.cdb")
            val saltFile = File(vault, "salt")
            val files = listOf(saltFile).filter { it.exists() } +
                vault.listFiles()!!.filter { it != saltFile } + docs.walk().filter { it.isFile }.toList()
            ZipOutputStream(out.outputStream()).use { z ->
                z.putNextEntry(ZipEntry("salt")); z.write(salt)
                files.forEachIndexed { n, f ->
                    z.putNextEntry(ZipEntry("$n"))
                    z.write(seal(k, f.relativeTo(filesDir).path, f.readBytes()))
                }
            }
            val next = { password = ""; deliver(out) }
            next
        }
    }

    private fun restore(uri: Uri) {
        val typed = password
        work {
            var count = 0
            var vaultOk = true
            ZipInputStream(contentResolver.openInputStream(uri)!!).use { z ->
                check(z.nextEntry?.name == "salt") { "This is not a secure backup file" }
                val k = keyOf(typed, z.readBytes())
                while (z.nextEntry != null) {
                    val (path, data) = unseal(k, z.readBytes())
                    val out = File(filesDir, path)
                    val real = out.canonicalPath
                    require(real.startsWith(docs.canonicalPath + "/") || real.startsWith(vault.canonicalPath + "/"))
                    if (path == "vault/salt" && out.exists()) vaultOk = out.readBytes().contentEquals(data)
                    if (path.startsWith("vault/") && !vaultOk) continue
                    if (!out.exists()) {
                        out.parentFile!!.mkdirs()
                        out.writeBytes(data)
                        if (out.extension == "pdf" || out.extension == "bin") count++
                    }
                }
            }
            val note = if (vaultOk) "" else ". Locked folder skipped: different password"
            val next = { password = ""; toast("$count files restored$note") }
            next
        }
    }

    override fun onResume() {
        super.onResume()
        opening = false
        temp.deleteRecursively()
    }

    override fun onStop() {
        super.onStop()
        if (!opening) { key = null; locked = emptyList() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tool = intent.getStringExtra("tool") ?: "Locked folder"
        if (tool == "Locked folder") window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            MaterialTheme(colorScheme = camColors) {
                CamSurface(tool) {
                    LazyColumn(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (tool == "Secure backup" || key == null) item {
                            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), singleLine = true,
                                label = { Text("Password") }, visualTransformation = PasswordVisualTransformation())
                            Text("A forgotten password cannot be recovered")
                            if (tool == "Secure backup") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button({ backup() }, enabled = !busy) { Text("Backup") }
                                OutlinedButton({
                                    if (password.isEmpty()) toast("Enter the password first") else pick.launch(arrayOf("*/*"))
                                }, enabled = !busy) { Text("Restore") }
                            } else Button({ unlock() }, enabled = !busy) { Text("Open") }
                        } else {
                            item { Text("Locked", style = MaterialTheme.typography.titleMedium) }
                            items(locked, key = { it.first.name }) { (f, name) ->
                                Card(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(name)
                                        Row {
                                            TextButton({ view(f) }, enabled = !busy) { Text("View") }
                                            TextButton({ release(f) }, enabled = !busy) { Text("Unlock") }
                                        }
                                    }
                                }
                            }
                            item { Text("Lock a scan", style = MaterialTheme.typography.titleMedium) }
                            items(scans, key = { it.path }) { f ->
                                Card(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(f.nameWithoutExtension)
                                        TextButton({ lock(f) }, enabled = !busy) { Text("Lock") }
                                    }
                                }
                            }
                        }
                    }
                    if (busy) Busy()
                }
            }
        }
    }
}
