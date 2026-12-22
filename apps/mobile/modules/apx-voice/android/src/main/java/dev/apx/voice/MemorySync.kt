package dev.apx.voice

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * La memoria compartida entre Pino (la PC) y JecAgent (el teléfono):
 *  - hacia el teléfono: baja las notas del núcleo (memory.list) y las guarda como resumen en preferencias privadas,
 *    así el modelo del teléfono las tiene en cuenta también con la PC apagada;
 *  - hacia Pino: lo que Jose pide recordar en el teléfono se guarda como nota en el núcleo (memory.add), y Pino la
 *    encuentra con su recall. Si la PC no está, la nota queda en la cola (Outbox) y sube cuando conecta.
 */
object MemorySync {
  private const val TAG = "apx-voice"
  private const val PREFS = "jec_memory"
  private const val MAX_NOTES = 70
  private const val MAX_CHARS = 2800
  private const val MAX_NOTE_CHARS = 240

  private fun prefs(context: Context): SharedPreferences =
    context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

  /** El resumen de la memoria del superagente tal como estaba la última vez que hubo conexión. */
  fun digest(context: Context): String = prefs(context).getString("digest", "") ?: ""

  fun count(context: Context): Int = prefs(context).getInt("count", 0)

  fun at(context: Context): Long = prefs(context).getLong("at", 0L)

  private fun coreOf(context: Context): Core? {
    val s = Settings(context)
    return if (s.paired()) Core(s.url, s.token) else null
  }

  /** Bloqueante: baja las notas del núcleo y arma el resumen. Devuelve cuántas notas tiene el resumen (0 si falló). */
  @Synchronized
  fun refresh(context: Context, core: Core? = null, timeoutS: Long = 20): Int {
    val c = core ?: coreOf(context) ?: return 0
    return try {
      val r = c.call("memory.list", JSONObject().put("limit", 300), timeoutS = timeoutS)
      val all = r.optJSONArray("memories") ?: JSONArray()
      val global = ArrayList<String>()
      val other = ArrayList<String>()
      for (i in 0 until all.length()) {
        val m = all.optJSONObject(i) ?: continue
        if (m.optBoolean("pending")) continue
        if (m.optBoolean("forgotten") || m.has("forgotten_at") && !m.isNull("forgotten_at")) continue
        val text = m.optString("text").trim().replace(Regex("\\s+"), " ")
        if (text.isEmpty()) continue
        val line = if (text.length > MAX_NOTE_CHARS) text.take(MAX_NOTE_CHARS) + "…" else text
        val scope = m.optString("scope", "global")
        if (scope == "global") global.add(line) else other.add(line)
      }
      val chosen = ArrayList<String>()
      var chars = 0
      for (line in global + other) {
        if (chosen.size >= MAX_NOTES) break
        if (chars + line.length > MAX_CHARS) break
        chosen.add(line)
        chars += line.length
      }
      val digest = if (chosen.isEmpty()) "" else chosen.joinToString("\n") { "- $it" }
      prefs(context).edit().putString("digest", digest).putInt("count", chosen.size)
        .putLong("at", System.currentTimeMillis()).apply()
      Log.i(TAG, "memory synced: ${chosen.size} notes")
      chosen.size
    } catch (e: Exception) {
      Log.w(TAG, "memory sync failed: ${e.message}")
      0
    }
  }

  /** Guarda una nota en la memoria de Pino. "saved" si subió, "queued" si quedó en la cola, "failed" si la rechazó. */
  fun add(context: Context, text: String, core: Core? = null): String {
    val clean = text.trim()
    if (clean.isEmpty()) return "failed"
    val c = core ?: coreOf(context)
    if (c == null) {
      Outbox.add(context, Outbox.MEMORY, clean)
      return "queued"
    }
    return try {
      c.call("memory.add", JSONObject().put("text", clean).put("scope", "global"), timeoutS = 25)
      remember(context, clean)
      "saved"
    } catch (e: Exception) {
      val msg = e.message ?: ""
      Log.w(TAG, "memory add failed: $msg")
      // La PC no está: se guarda para subirla luego. Si la rechazó (texto inválido, credenciales), no se insiste.
      if (msg.startsWith("HTTP") || msg.contains("unreachable", true) || msg.contains("timeout", true) ||
        msg.contains("failed to connect", true) || msg.contains("Canceled", true) || msg.contains("timeout", true)) {
        Outbox.add(context, Outbox.MEMORY, clean)
        "queued"
      } else "failed"
    }
  }

  /** Lo que JecAgent guardó en el teléfono también queda en su propio resumen, para no depender de la PC. */
  fun remember(context: Context, line: String) {
    val p = prefs(context)
    val current = p.getString("digest", "") ?: ""
    val clean = line.trim()
    if (clean.isEmpty() || current.contains(clean)) return
    val next = (current + "\n- " + clean).trim().takeLast(MAX_CHARS)
    p.edit().putString("digest", next).putInt("count", count(context) + 1).apply()
  }
}
