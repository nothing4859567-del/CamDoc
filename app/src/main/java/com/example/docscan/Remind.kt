package com.example.docscan

import android.Manifest
import android.app.*
import android.content.*
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.*

private val before = listOf(30, 7, 0)
private fun store(c: Context) = c.getSharedPreferences("remind", 0)
private fun dateText(t: Long) = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date(t))

private fun alarm(c: Context, id: String, days: Int, title: String, expiry: Long) = PendingIntent.getBroadcast(
    c, 0, Intent(c, RemindReceiver::class.java).setAction("remind:$id:$days")
        .putExtra("title", title).putExtra("expiry", expiry),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

private fun schedule(c: Context, id: String, title: String, expiry: Long) {
    val manager = c.getSystemService(AlarmManager::class.java)
    before.forEach { days ->
        val at = Calendar.getInstance().apply { timeInMillis = expiry; add(Calendar.DATE, -days) }.timeInMillis
        if (at > System.currentTimeMillis())
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(c, id, days, title, expiry))
    }
}

class RemindReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            store(context).all.forEach { (id, value) ->
                val parts = value.toString().split("|", limit = 2)
                schedule(context, id, parts[1], parts[0].toLong())
            }
            return
        }
        val title = intent.getStringExtra("title") ?: return
        val expiry = intent.getLongExtra("expiry", 0)
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel("expiry", "Expiry reminders", NotificationManager.IMPORTANCE_HIGH))
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, "expiry")
            else Notification.Builder(context)
        val open = PendingIntent.getActivity(context, 0,
            Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(intent.action.hashCode(), builder.setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title).setContentText("Expires on ${dateText(expiry)}")
            .setContentIntent(open).setAutoCancel(true).build())
    }
}

class RemindActivity : ComponentActivity() {
    private var list by mutableStateOf(listOf<Triple<String, Long, String>>())
    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (!allowed) Toast.makeText(this, "Turn on notifications in Settings", Toast.LENGTH_LONG).show()
    }

    private fun load() {
        list = store(this).all.map { (id, value) ->
            val parts = value.toString().split("|", limit = 2)
            Triple(id, parts[0].toLong(), parts[1])
        }.sortedBy { it.second }
    }

    private fun add(title: String, expiry: Long) {
        val id = System.currentTimeMillis().toString()
        store(this).edit().putString(id, "$expiry|$title").apply()
        schedule(this, id, title, expiry)
        load()
    }

    private fun remove(id: String) {
        val manager = getSystemService(AlarmManager::class.java)
        before.forEach { manager.cancel(alarm(this, id, it, "", 0)) }
        store(this).edit().remove(id).apply()
        load()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        load()
        if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent {
            MaterialTheme(colorScheme = camColors) {
                CamSurface("Expiry reminder") {
                    var title by remember { mutableStateOf("") }
                    var expiry by remember { mutableStateOf(0L) }
                    LazyColumn(Modifier.padding(16.dp).navigationBarsPadding(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(),
                                singleLine = true, label = { Text("Name, e.g. Passport") })
                        }
                        item {
                            OutlinedButton({
                                val now = Calendar.getInstance()
                                DatePickerDialog(this@RemindActivity, { _, y, m, d ->
                                    expiry = Calendar.getInstance().apply { set(y, m, d, 9, 0, 0) }.timeInMillis
                                }, now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH))
                                    .apply { datePicker.minDate = System.currentTimeMillis() - 1000 }.show()
                            }, Modifier.fillMaxWidth()) {
                                Text(if (expiry == 0L) "Pick expiry date" else dateText(expiry))
                            }
                        }
                        item {
                            Button({ add(title.trim(), expiry); title = ""; expiry = 0L }, Modifier.fillMaxWidth(),
                                enabled = title.isNotBlank() && expiry != 0L) { Text("Add reminder") }
                        }
                        items(list, key = { it.first }) { (id, time, name) ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp)) {
                                    Text(name)
                                    Text(dateText(time) + if (time < System.currentTimeMillis()) "  •  Expired" else "",
                                        style = MaterialTheme.typography.bodySmall)
                                    TextButton({ remove(id) }) { Text("Delete") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
