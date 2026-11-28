package com.example.kanap

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationCompat
import java.text.SimpleDateFormat
import java.util.*

private const val channel = "break_return"
private fun label(time: Long) = SimpleDateFormat("h:mm a", Locale.ENGLISH).apply {
    timeZone = TimeZone.getTimeZone("Asia/Manila")
}.format(Date(time))
private fun alarm(context: Context, message: String = "") = PendingIntent.getBroadcast(context, 31,
    Intent(context, ReturnAlarm::class.java).putExtra("message", message),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

class ReturnAlarm : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        context.getSharedPreferences(channel, 0).edit().remove("time").apply()
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.kanap_notification).setContentTitle("Time to head back")
            .setContentText(intent.getStringExtra("message")).setAutoCancel(true).build()
        context.getSystemService(NotificationManager::class.java).notify(31, notification)
    }
}

internal fun returnReminderTime(deadline: Long?, walk: Int?): Long? =
    if (deadline != null && walk != null && walk >= 0) deadline - (walk + 3L) * 60000L else null

internal fun cancelReturnReminder(context: Context) {
    context.getSystemService(AlarmManager::class.java).cancel(alarm(context))
    context.getSharedPreferences(channel, 0).edit().remove("time").apply()
}

@Composable
internal fun ReturnReminder(deadline: Long?, walk: Int?) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(channel, 0) }
    var saved by remember { mutableLongStateOf(prefs.getLong("time", 0L)) }
    var denied by remember { mutableStateOf(false) }
    val manager = context.getSystemService(AlarmManager::class.java)
    val due = returnReminderTime(deadline, walk)
    fun schedule() {
        if (due == null || deadline == null || due <= System.currentTimeMillis()) return
        val notifications = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) notifications.createNotificationChannel(NotificationChannel(channel, "Break reminders", NotificationManager.IMPORTANCE_DEFAULT))
        if (!notifications.areNotificationsEnabled()) { denied = true; return }
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, alarm(context, "Break ends at ${label(deadline)} · ~$walk min back."))
        prefs.edit().putLong("time", due).apply()
        saved = due
        denied = false
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) schedule() else denied = true
    }
    if (due != null) {
        Text("Leave by ${label(due)} · $walk min back, plus a 3 min buffer")
        if (due > System.currentTimeMillis() && due != saved) Button(onClick = {
            if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                permission.launch(Manifest.permission.POST_NOTIFICATIONS) else schedule()
        }) { Text(if (saved > System.currentTimeMillis()) "Update reminder" else "Set return reminder") }
    }
    if (saved > System.currentTimeMillis()) OutlinedButton(onClick = {
        cancelReturnReminder(context); saved = 0
    }) { Text("Cancel reminder · ${label(saved)}") }
    if (denied) Text("Enable notifications in app settings to receive your reminder.")
}

internal fun notifyStallArrival(context: Context) {
    if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
    val manager = context.getSystemService(NotificationManager::class.java)
    val id = "stall_arrival"
    if (Build.VERSION.SDK_INT >= 26) {
        manager.createNotificationChannel(NotificationChannel(id, "Stall arrivals", NotificationManager.IMPORTANCE_HIGH))
    }
    val notice = NotificationCompat.Builder(context, id)
        .setSmallIcon(R.drawable.kanap_notification)
        .setContentTitle("You’ve arrived at the stall")
        .setContentText("Your break plan is ready.")
        .setDefaults(NotificationCompat.DEFAULT_SOUND)
        .setAutoCancel(true).build()
    manager.notify(32, notice)
}
