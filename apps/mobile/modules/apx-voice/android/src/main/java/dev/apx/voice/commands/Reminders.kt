package dev.apx.voice.commands

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import dev.apx.voice.R
import org.json.JSONArray
import org.json.JSONObject

/** Un recordatorio dicho por voz: el texto y el momento en que tiene que sonar (ms desde epoch). */
data class Reminder(val id: Long, val text: String, val at: Long)

/** Recordatorios guardados en el teléfono (el que suena aunque la app esté cerrada). */
class RemindersStore(context: Context) {
  private val prefs = context.applicationContext.getSharedPreferences("jec.reminders", Context.MODE_PRIVATE)

  fun all(): List<Reminder> {
    val out = ArrayList<Reminder>()
    try {
      val a = JSONArray(prefs.getString("list", "[]") ?: "[]")
      for (i in 0 until a.length()) {
        val o = a.getJSONObject(i)
        out.add(Reminder(o.getLong("id"), o.getString("text"), o.getLong("at")))
      }
    } catch (e: Exception) {
      Log.w(PhoneActions.TAG, "reminders read: $e")
    }
    return out.sortedBy { it.at }
  }

  private fun write(list: List<Reminder>) {
    val a = JSONArray()
    for (r in list) a.put(JSONObject().put("id", r.id).put("text", r.text).put("at", r.at))
    prefs.edit().putString("list", a.toString()).apply()
  }

  fun add(text: String, at: Long): Reminder {
    val r = Reminder(System.currentTimeMillis(), text, at)
    write(all() + r)
    return r
  }

  fun remove(id: Long) {
    write(all().filter { it.id != id })
  }
}

/** Puts a reminder on the phone's alarm clock (AlarmManager) and brings the pending ones back after a reboot. */
object Reminders {
  const val ACTION_DUE = "dev.apx.voice.action.REMINDER_DUE"
  private const val TAG = "jec-commands"

  private fun pendingIntent(context: Context, r: Reminder): PendingIntent {
    val intent = Intent(context.applicationContext, ReminderReceiver::class.java)
      .setAction(ACTION_DUE)
      .putExtra("id", r.id)
      .putExtra("text", r.text)
      .putExtra("at", r.at)
    var flags = PendingIntent.FLAG_UPDATE_CURRENT
    if (Build.VERSION.SDK_INT >= 23) flags = flags or PendingIntent.FLAG_IMMUTABLE
    return PendingIntent.getBroadcast(context.applicationContext, r.id.toInt(), intent, flags)
  }

  fun canExact(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < 31) return true
    val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    return am.canScheduleExactAlarms()
  }

  fun schedule(context: Context, r: Reminder) {
    val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val pi = pendingIntent(context, r)
    try {
      if (canExact(context)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pi)
      else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pi)
    } catch (e: SecurityException) {
      Log.w(TAG, "exact alarm not allowed, loose one instead: $e")
      am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pi)
    }
  }

  fun cancel(context: Context, r: Reminder) {
    val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    am.cancel(pendingIntent(context, r))
  }

  /** After a reboot or an app update: put back every reminder still ahead, forget the ones already past. */
  fun rescheduleAll(context: Context) {
    val store = RemindersStore(context)
    val now = System.currentTimeMillis()
    for (r in store.all()) {
      if (r.at > now) schedule(context, r) else store.remove(r.id)
    }
  }
}

/** The alarm goes off here: speaks the reminder and leaves it in the shade. */
class ReminderReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val text = intent.getStringExtra("text").orEmpty()
    val id = intent.getLongExtra("id", -1L)
    Log.i(PhoneActions.TAG, "reminder due: $text")
    RemindersStore(context).remove(id)
    val said = "Recordatorio: $text"
    CommandReplies.speak(context, said)
    notifyReminder(context, said)
  }

  companion object {
    fun notifyReminder(context: Context, text: String) {
      try {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = "jec-reminders"
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(channel) == null) {
          val ch = NotificationChannel(channel, "Recordatorios de JecAgent", NotificationManager.IMPORTANCE_HIGH)
          ch.enableVibration(true)
          nm.createNotificationChannel(ch)
        }
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val content = if (launch != null) PendingIntent.getActivity(
          context, 0, launch,
          PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ) else null
        val b = Notification.Builder(context, channel)
          .setSmallIcon(R.drawable.apx_voice_mic)
          .setContentTitle("Recordatorio")
          .setContentText(text)
          .setStyle(Notification.BigTextStyle().bigText(text))
          .setCategory(Notification.CATEGORY_REMINDER)
          .setAutoCancel(true)
        if (content != null) b.setContentIntent(content)
        nm.notify(7444 + (System.currentTimeMillis() % 1000).toInt(), b.build())
      } catch (e: Exception) {
        Log.w(PhoneActions.TAG, "reminder notice: $e")
      }
    }
  }
}

/** After the phone restarts, or the app is updated, the alarms are gone: put them back. */
class JecBootReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val action = intent.action ?: return
    if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
      Log.i(PhoneActions.TAG, "boot: rescheduling reminders")
      Reminders.rescheduleAll(context)
    }
  }
}
