package dev.apx.car.responder

import android.content.Context
import android.content.SharedPreferences

/**
 * "Respuestas JEC": what the owner chose for the WhatsApp responder, in private app storage. The API key is written
 * from the app and read only by the engine; it never goes back to JS, is never logged and never leaves the phone
 * except as the Authorization header to the provider.
 */
class JecReplyStore(context: Context) {
  private val prefs: SharedPreferences =
    context.applicationContext.getSharedPreferences("jec_responder", Context.MODE_PRIVATE)

  val enabled: Boolean get() = prefs.getBoolean("enabled", false)
  val mode: String get() = if (prefs.getString("mode", MODE_DRAFT) == MODE_AUTO) MODE_AUTO else MODE_DRAFT
  val delaySec: Int get() = prefs.getInt("delay_sec", DEFAULT_DELAY).coerceIn(MIN_DELAY, MAX_DELAY)
  val provider: String
    get() = if (prefs.getString("provider", PROVIDER_DEEPSEEK) == PROVIDER_GEMINI) PROVIDER_GEMINI else PROVIDER_DEEPSEEK
  val apiKey: String get() = prefs.getString("api_key", "").orEmpty()
  /** What the owner typed in the model field; blank means the provider's default. */
  val configuredModel: String get() = prefs.getString("model", "").orEmpty().trim()
  val model: String get() = configuredModel.ifBlank { defaultModel(provider) }
  val blocked: List<String>
    get() = prefs.getString("blocked", DEFAULT_BLOCKED).orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() }
  val extraRules: String get() = prefs.getString("extra_rules", "").orEmpty()

  /**
   * What the app's page reads: the key itself is never in it, only whether there is one and its last four
   * characters, so the field can say "saved".
   */
  fun snapshot(): Map<String, Any?> = mapOf(
    "enabled" to enabled,
    "mode" to mode,
    "delaySec" to delaySec,
    "provider" to provider,
    "model" to configuredModel,
    "defaultModel" to defaultModel(provider),
    "hasKey" to apiKey.isNotEmpty(),
    "keyHint" to if (apiKey.length >= 8) apiKey.takeLast(4) else "",
    "blocked" to blocked,
    "extraRules" to extraRules,
  )

  /** Applies only the fields that came: a page that never sends `apiKey` never erases the saved one. */
  fun update(values: Map<String, Any?>) {
    val edit = prefs.edit()
    (values["enabled"] as? Boolean)?.let { edit.putBoolean("enabled", it) }
    (values["mode"] as? String)?.let { edit.putString("mode", if (it == MODE_AUTO) MODE_AUTO else MODE_DRAFT) }
    (values["delaySec"] as? Number)?.let { edit.putInt("delay_sec", it.toInt().coerceIn(MIN_DELAY, MAX_DELAY)) }
    (values["delaySec"] as? String)?.toIntOrNull()?.let { edit.putInt("delay_sec", it.coerceIn(MIN_DELAY, MAX_DELAY)) }
    (values["provider"] as? String)?.let {
      val provider = if (it == PROVIDER_GEMINI) PROVIDER_GEMINI else PROVIDER_DEEPSEEK
      // The models do not cross over: the old one's name would be sent to the new provider. Blank means its default.
      val model = prefs.getString("model", "").orEmpty().trim()
      if (provider != prefs.getString("provider", PROVIDER_DEEPSEEK) && !fits(provider, model)) edit.remove("model")
      edit.putString("provider", provider)
    }
    (values["model"] as? String)?.let { edit.putString("model", it.trim()) }
    (values["apiKey"] as? String)?.let { key -> if (key.isNotBlank()) edit.putString("api_key", key.trim()) }
    if (values["clearKey"] == true) edit.remove("api_key")
    (values["blocked"] as? List<*>)?.let { list ->
      edit.putString("blocked", list.mapNotNull { it?.toString()?.trim() }.filter { it.isNotEmpty() }.joinToString("\n"))
    }
    (values["blocked"] as? String)?.let { text ->
      edit.putString("blocked", text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n"))
    }
    (values["extraRules"] as? String)?.let { edit.putString("extra_rules", it.trim()) }
    edit.apply()
  }

  companion object {
    const val MODE_DRAFT = "draft"
    const val MODE_AUTO = "auto"
    const val PROVIDER_DEEPSEEK = "deepseek"
    const val PROVIDER_GEMINI = "gemini"
    const val DEFAULT_DELAY = 4
    const val MIN_DELAY = 1
    const val MAX_DELAY = 60
    const val DEFAULT_DEEPSEEK_MODEL = "deepseek-chat"
    const val DEFAULT_GEMINI_MODEL = "gemini-2.5-flash"
    /** Contacts the responder never answers; the owner edits the list in the app. */
    const val DEFAULT_BLOCKED = "Josdeymar Camacho"

    fun defaultModel(provider: String): String =
      if (provider == PROVIDER_GEMINI) DEFAULT_GEMINI_MODEL else DEFAULT_DEEPSEEK_MODEL

    /** Whether `model` looks like one the provider serves (blank is fine: it means the default). */
    fun fits(provider: String, model: String): Boolean {
      if (model.isBlank()) return true
      return if (provider == PROVIDER_GEMINI) model.startsWith("gemini") else !model.startsWith("gemini")
    }
  }
}
