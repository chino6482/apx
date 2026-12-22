package dev.apx.voice.commands

import android.app.Notification
import android.content.Context
import android.service.notification.StatusBarNotification
import android.util.Log
import org.json.JSONObject

/** Una notificación que llegó desde el último resumen: la app, el título y el texto. */
data class NotifItem(val app: String, val title: String, val text: String)

/**
 * "Avísame de las notificaciones cada 15 minutos": el interruptor, cada cuánto y lo que llegó esperando el resumen.
 * Se guarda en el teléfono (SharedPreferences) y se vacía en cuanto se dice.
 */
class NotifSummaryStore(context: Context) {
  private val prefs = context.applicationContext.getSharedPreferences("jec.notifsummary", Context.MODE_PRIVATE)

  var enabled: Boolean
    get() = prefs.getBoolean("enabled", false)
    set(v) = prefs.edit().putBoolean("enabled", v).apply()

  var everyMin: Int
    get() = prefs.getInt("every", 5)
    set(v) = prefs.edit().putInt("every", v).apply()

  private fun read(): JSONObject = try {
    JSONObject(prefs.getString("pending", "{}") ?: "{}")
  } catch (e: Exception) {
    JSONObject()
  }

  /** Suma una notificación a la lista; la misma (key) actualizada reemplaza a la anterior en vez de duplicarse. */
  fun put(key: String, item: NotifItem) {
    try {
      val all = read()
      all.put(
        key,
        JSONObject().put("app", item.app).put("title", item.title).put("text", item.text)
          .put("at", System.currentTimeMillis()),
      )
      prefs.edit().putString("pending", all.toString()).apply()
    } catch (e: Exception) {
      Log.w(PhoneActions.TAG, "notif pending: $e")
    }
  }

  fun count(): Int = read().length()

  /** Lo que llegó desde el último resumen, en orden; la lista queda vacía. */
  fun drain(): List<NotifItem> {
    val all = read()
    val out = ArrayList<NotifItem>()
    try {
      val keys = all.keys()
      while (keys.hasNext()) {
        val o = all.optJSONObject(keys.next()) ?: continue
        out.add(NotifItem(o.optString("app"), o.optString("title"), o.optString("text")))
      }
    } catch (e: Exception) {
      Log.w(PhoneActions.TAG, "notif drain: $e")
    }
    prefs.edit().putString("pending", "{}").apply()
    return out
  }

  fun clear() {
    prefs.edit().putString("pending", "{}").apply()
  }
}

/** Lo que el lector de notificaciones anota cuando llega una, y el resumen que se dice después. */
object NotifSummary {
  const val MAX_ITEMS = 5

  /**
   * Anota una notificación recién llegada (si el aviso está encendido). Devuelve true cuando quedó guardada y hay
   * que programar el resumen.
   */
  fun record(context: Context, sbn: StatusBarNotification): Boolean {
    val store = NotifSummaryStore(context)
    if (!store.enabled) return false
    val extras = sbn.notification.extras ?: return false
    val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
    val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
      ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
    if (title.isEmpty() && text.isEmpty()) return false
    val pm = context.packageManager
    val app = try {
      pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString()
    } catch (e: Exception) {
      sbn.packageName
    }
    val key = sbn.key ?: "$app|$title|$text"
    store.put(key, NotifItem(app, title, text))
    return true
  }

  /** "Te llegaron 2 notificaciones nuevas: WhatsApp, Juan: hola. Gmail, Banco: pago recibido." */
  fun text(items: List<NotifItem>): String {
    val lines = items.take(MAX_ITEMS).mapNotNull { item ->
      val body = when {
        item.title.isNotEmpty() && item.text.isNotEmpty() ->
          if (item.title.equals(item.app, ignoreCase = true)) cut(item.text, 90)
          else "${cut(item.title, 40)}: ${cut(item.text, 90)}"
        item.title.isNotEmpty() -> cut(item.title, 90)
        else -> cut(item.text, 110)
      }
      if (body.isEmpty()) null else if (item.app.isNotEmpty()) "${item.app}, $body" else body
    }
    val head = if (items.size == 1) "Te llegó una notificación nueva." else "Te llegaron ${items.size} notificaciones nuevas."
    val more = if (items.size > MAX_ITEMS) " Y ${items.size - MAX_ITEMS} más." else ""
    if (lines.isEmpty()) return head
    return "$head ${lines.joinToString(". ")}$more"
  }

  private fun cut(s: String, max: Int): String = if (s.length <= max) s else s.substring(0, max).trimEnd() + "…"
}
