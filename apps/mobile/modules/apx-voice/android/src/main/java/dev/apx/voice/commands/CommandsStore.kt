package dev.apx.voice.commands

import android.content.Context

/** "Comandos del teléfono" settings, kept on the phone: the general switch and the last command it took. */
class CommandsStore(context: Context) {
  private val prefs = context.getSharedPreferences("jec.commands", Context.MODE_PRIVATE)

  var enabled: Boolean
    get() = prefs.getBoolean("enabled", true)
    set(v) = prefs.edit().putBoolean("enabled", v).apply()

  fun remember(text: String, ok: Boolean, reply: String) {
    prefs.edit()
      .putString("lastText", text)
      .putBoolean("lastOk", ok)
      .putString("lastReply", reply)
      .putLong("lastAt", System.currentTimeMillis())
      .apply()
  }

  fun snapshot(): Map<String, Any> = mapOf(
    "enabled" to enabled,
    "lastText" to (prefs.getString("lastText", "") ?: ""),
    "lastOk" to prefs.getBoolean("lastOk", false),
    "lastReply" to (prefs.getString("lastReply", "") ?: ""),
    "lastAt" to prefs.getLong("lastAt", 0L),
  )
}
