package dev.apx.voice.commands

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The phone's notifications, read only when a command asks for them ("¿qué notificaciones tengo?", "¿quién me
 * escribió?"). It stores nothing: no files, no database; it only points at what the phone shows right now.
 * The owner turns it on in Ajustes > Acceso a notificaciones (or from Comandos del teléfono).
 */
class JecNotifsService : NotificationListenerService() {
  private val main = Handler(Looper.getMainLooper())
  private val flush = Runnable { flushNow() }
  private val waiting = AtomicBoolean(false)

  override fun onListenerConnected() {
    instance = this
    Log.i(PhoneActions.TAG, "notifications connected")
    // Si quedaron avisos esperando de antes (el servicio se había caído), se programa el resumen.
    scheduleFlush()
  }

  /**
   * Con "avísame de las notificaciones" encendido, cada notificación nueva se anota (no se dice todavía) y se
   * programa el resumen para dentro del tiempo pedido.
   */
  override fun onNotificationPosted(sbn: StatusBarNotification?) {
    if (sbn == null || sbn.packageName == packageName) return
    val flags = sbn.notification.flags
    if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) return
    if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
    if (!NotifSummary.record(this, sbn)) return
    scheduleFlush()
  }

  override fun onListenerDisconnected() {
    super.onListenerDisconnected()
    main.removeCallbacks(flush)
    waiting.set(false)
    if (instance === this) instance = null
  }

  override fun onDestroy() {
    main.removeCallbacks(flush)
    waiting.set(false)
    if (instance === this) instance = null
    super.onDestroy()
  }

  /** Un solo resumen en camino a la vez, para dentro de `everyMin` minutos. */
  private fun scheduleFlush() {
    val store = NotifSummaryStore(this)
    if (!store.enabled || store.count() == 0) return
    if (!waiting.compareAndSet(false, true)) return
    main.removeCallbacks(flush)
    main.postDelayed(flush, store.everyMin.coerceIn(1, 240) * 60_000L)
  }

  /** Dice el resumen de lo que llegó y vacía la lista. En plena llamada con JecAgent no habla: deja el aviso. */
  private fun flushNow() {
    waiting.set(false)
    val store = NotifSummaryStore(this)
    val items = store.drain()
    if (items.isEmpty()) return
    val said = NotifSummary.text(items)
    Log.i(PhoneActions.TAG, "notif summary: ${items.size} items")
    if (dev.apx.voice.VoiceState.live()) {
      CommandReplies.notify(this, said)
    } else {
      CommandReplies.speak(this, said)
      CommandReplies.notify(this, said)
    }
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
