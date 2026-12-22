package dev.apx.voice

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * El chat de JecAgent dentro del teléfono: lo que Jose le dice por voz o por texto y lo que JecAgent contesta,
 * guardado en el propio equipo. Es corto a propósito (las últimas vueltas): le da contexto al modelo del teléfono
 * sin gastar más tokens de la cuenta.
 */
object LocalChatStore {
  private const val PREFS = "jec_chat"
  private const val MAX_MESSAGES = 60
  private const val FOR_MODEL = 10

  data class Msg(val role: String, val text: String, val at: Long)

  private fun prefs(context: Context) =
    context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

  @Synchronized
  fun all(context: Context): List<Msg> {
    val raw = prefs(context).getString("messages", "[]") ?: "[]"
    val arr = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
    val out = ArrayList<Msg>()
    for (i in 0 until arr.length()) {
      val o = arr.optJSONObject(i) ?: continue
      out.add(Msg(o.optString("role"), o.optString("text"), o.optLong("at")))
    }
    return out
  }

  @Synchronized
  fun add(context: Context, role: String, text: String) {
    val clean = text.trim()
    if (clean.isEmpty()) return
    val arr = try { JSONArray(prefs(context).getString("messages", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
    arr.put(JSONObject().put("role", role).put("text", clean).put("at", System.currentTimeMillis()))
    val trimmed = JSONArray()
    val from = maxOf(0, arr.length() - MAX_MESSAGES)
    for (i in from until arr.length()) trimmed.put(arr.get(i))
    prefs(context).edit().putString("messages", trimmed.toString()).apply()
  }

  fun clear(context: Context) {
    prefs(context).edit().remove("messages").apply()
  }

  /** Las últimas vueltas como pares (role, text) para el modelo: "user" y "assistant". */
  fun forModel(context: Context): List<Pair<String, String>> =
    all(context).takeLast(FOR_MODEL).map { (if (it.role == "user") "user" else "assistant") to it.text }
}
