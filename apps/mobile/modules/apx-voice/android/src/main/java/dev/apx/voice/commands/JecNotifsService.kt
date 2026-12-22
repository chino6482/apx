package dev.apx.voice.commands

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * The phone's notifications, read only when a command asks for them ("¿qué notificaciones tengo?", "¿quién me
 * escribió?"). It stores nothing: no files, no database; it only points at what the phone shows right now.
 * The owner turns it on in Ajustes > Acceso a notificaciones (or from Comandos del teléfono).
 */
class JecNotifsService : NotificationListenerService() {
  override fun onListenerConnected() {
    instance = this
    Log.i(PhoneActions.TAG, "notifications connected")
  }

  override fun onListenerDisconnected() {
    if (instance === this) instance = null
  }

  override fun onDestroy() {
    if (instance === this) instance = null
    super.onDestroy()
  }

  companion object {
    @Volatile
    private var instance: JecNotifsService? = null

    fun connected(): Boolean = instance != null

    /** Whether the owner turned on JecAgent's access to notifications in the phone's settings. */
    fun enabledInSettings(context: Context): Boolean = try {
      val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: ""
      val me = ComponentName(context, JecNotifsService::class.java)
      flat.split(":").any { it == me.flattenToString() || it == me.flattenToShortString() }
    } catch (e: Exception) {
      Log.w(PhoneActions.TAG, "notification access: $e")
      false
    }

    /**
     * What the shade shows right now, newest first: JecAgent's own notices, ongoing ones (music, downloads) and the
     * group summaries are left out so the same message is not said twice. Empty when the access is not connected.
     */
    fun current(): List<StatusBarNotification> {
      val svc = instance ?: return emptyList()
      return try {
        svc.activeNotifications.orEmpty()
          .filter { it.packageName != svc.packageName }
          .filter { (it.notification.flags and android.app.Notification.FLAG_ONGOING_EVENT) == 0 }
          .filter { (it.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY) == 0 }
          .sortedByDescending { it.postTime }
      } catch (e: Exception) {
        Log.w(PhoneActions.TAG, "notifications: $e")
        emptyList()
      }
    }
  }
}
