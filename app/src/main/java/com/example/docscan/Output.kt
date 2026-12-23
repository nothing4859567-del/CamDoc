package com.example.docscan

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

fun stamp(): String = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())

class GalleryPick : ActivityResultContract<Array<String>, List<Uri>>() {
    private val gallery = ActivityResultContracts.PickMultipleVisualMedia(30)
    private val files = ActivityResultContracts.OpenMultipleDocuments()
    override fun createIntent(context: Context, input: Array<String>): Intent =
        if (input.all { it.startsWith("image/") })
            gallery.createIntent(context, PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        else files.createIntent(context, input)
    override fun parseResult(resultCode: Int, intent: Intent?): List<Uri> = files.parseResult(resultCode, intent)
}

fun Activity.deliver(source: File) {
    val dir = File(cacheDir, "preview").apply { mkdirs() }
    val file = File(dir, "CamDoc_${stamp()}.${source.extension}")
    source.copyTo(file, true)
    startActivity(Intent(this, PreviewActivity::class.java).putExtra("path", file.path))
}
