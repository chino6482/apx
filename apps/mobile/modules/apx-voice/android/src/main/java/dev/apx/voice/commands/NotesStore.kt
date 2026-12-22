package dev.apx.voice.commands

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/** Una nota dichada por voz ("toma nota: …"). */
data class Note(val id: Long, val text: String, val at: Long)

/** Notes kept on the phone, in the order they were said. */
class NotesStore(context: Context) {
  private val prefs = context.applicationContext.getSharedPreferences("jec.notes", Context.MODE_PRIVATE)

  fun all(): List<Note> {
    val out = ArrayList<Note>()
    try {
      val a = JSONArray(prefs.getString("list", "[]") ?: "[]")
      for (i in 0 until a.length()) {
        val o = a.getJSONObject(i)
        out.add(Note(o.getLong("id"), o.getString("text"), o.getLong("at")))
      }
    } catch (e: Exception) {
      Log.w(PhoneActions.TAG, "notes read: $e")
    }
    return out
  }

  private fun write(list: List<Note>) {
    val a = JSONArray()
    for (n in list) a.put(JSONObject().put("id", n.id).put("text", n.text).put("at", n.at))
    prefs.edit().putString("list", a.toString()).apply()
  }

  fun add(text: String): Note {
    val n = Note(System.currentTimeMillis(), text, System.currentTimeMillis())
    write(all() + n)
    return n
  }

  fun removeLast(): Note? {
    val all = all()
    val last = all.lastOrNull() ?: return null
    write(all.dropLast(1))
    return last
  }
}
