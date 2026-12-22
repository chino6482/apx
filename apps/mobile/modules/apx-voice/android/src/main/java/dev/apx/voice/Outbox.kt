package dev.apx.voice

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * La cola de lo que JecAgent no pudo entregarle a Pino porque la PC estaba apagada o sin conexión: mensajes para su
 * chat de Home y notas que Jose pidió recordar. Se entrega sola en cuanto el teléfono habla con el núcleo.
 */
object Outbox {
  private const val TAG = "apx-voice"
  private const val PREFS = "jec_outbox"
  const val PINO = "pino"
  const val MEMORY = "memory"

  data class Item(val kind: String, val text: String, val at: Long)

  private fun list(context: Context): JSONArray {
    val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("items", "[]")
    return try { JSONArray(raw ?: "[]") } catch (_: Exception) { JSONArray() }
  }

  private fun save(context: Context, items: JSONArray) {
    context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
      .putString("items", items.toString()).apply()
  }

  fun all(context: Context): List<Item> {
    val arr = list(context)
    val out = ArrayList<Item>()
    for (i in 0 until arr.length()) {
      val o = arr.optJSONObject(i) ?: continue
      out.add(Item(o.optString("kind"), o.optString("text"), o.optLong("at")))
    }
    return out
  }

  fun count(context: Context): Int = list(context).length()

  @Synchronized
  fun add(context: Context, kind: String, text: String) {
    val arr = list(context)
    arr.put(JSONObject().put("kind", kind).put("text", text).put("at", System.currentTimeMillis()))
    save(context, arr)
    Log.i(TAG, "outbox + $kind (${arr.length()})")
  }

  /** Bloqueante: entrega lo pendiente al núcleo. Devuelve cuántos items salieron. Se detiene en el primer fallo. */
  @Synchronized
  fun flush(context: Context, core: Core): Int {
    val arr = list(context)
    if (arr.length() == 0) return 0
    var sent = 0
    val left = JSONArray()
    var blocked = false
    for (i in 0 until arr.length()) {
      val o = arr.optJSONObject(i) ?: continue
      if (blocked) {
        left.put(o)
        continue
      }
      val kind = o.optString("kind")
      val text = o.optString("text")
      try {
        if (kind == MEMORY) core.call("memory.add", JSONObject().put("text", text).put("scope", "global"), timeoutS = 25)
        else core.call("threads.send",
          JSONObject().put("thread", "home").put("text", "🎤 $text").put("mode", "send"), effect = true, timeoutS = 25)
        sent++
      } catch (e: Exception) {
        Log.w(TAG, "outbox flush stopped: ${e.message}")
        blocked = true
        left.put(o)
      }
    }
    save(context, left)
    if (sent > 0) Log.i(TAG, "outbox sent $sent, left ${left.length()}")
    return sent
  }
}
