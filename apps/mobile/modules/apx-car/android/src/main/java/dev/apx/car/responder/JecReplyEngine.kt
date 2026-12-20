package dev.apx.car.responder

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Asks the model for the reply: DeepSeek (chat/completions) or Gemini (generateContent) over HTTPS, in a background
 * thread. The owner's key goes only in the request header (DeepSeek) or the URL query (Gemini) and never appears in a
 * log or an error message.
 */
object JecReplyEngine {
  private const val TAG = "JecReply"
  private const val TIMEOUT_MS = 20_000
  private const val MAX_TOKENS = 300
  private const val TEMPERATURE = 0.6
  private const val DEEPSEEK_URL = "https://api.deepseek.com/chat/completions"
  private const val GEMINI_URL = "https://generativelanguage.googleapis.com/v1beta/models"
  private const val MAX_ERROR_CHARS = 140

  private val pool = Executors.newFixedThreadPool(2) { runnable ->
    Thread(runnable, "jec-reply").apply { isDaemon = true }
  }

  /** `silent` is the model saying NO_RESPONDER: nothing is shown and nothing is sent. */
  data class Outcome(val ok: Boolean, val reply: String = "", val error: String = "", val silent: Boolean = false)

  /** Off the main thread. `done` runs on the main thread with the reply, the silence or what went wrong. */
  fun generate(context: Context, incoming: String, done: (Outcome) -> Unit) {
    val app = context.applicationContext
    val store = JecReplyStore(app)
    pool.execute {
      val outcome = try {
        ask(store, incoming)
      } catch (error: Exception) {
        Log.w(TAG, "generation failed: ${error.javaClass.simpleName}")
        Outcome(false, error = "sin conexión")
      }
      Handler(Looper.getMainLooper()).post { done(outcome) }
    }
  }

  /** Blocking: the page's "Probar" uses the same path as a real message. */
  fun ask(store: JecReplyStore, incoming: String): Outcome {
    val text = incoming.trim()
    if (text.isEmpty()) return Outcome(false, error = "mensaje vacío")
    if (store.apiKey.isBlank()) return Outcome(false, error = "sin API key")
    val outcome = try {
      if (store.provider == JecReplyStore.PROVIDER_GEMINI) gemini(store, text) else deepseek(store, text)
    } catch (error: IOException) {
      Log.w(TAG, "provider unreachable: ${error.javaClass.simpleName}")
      return Outcome(false, error = "sin conexión")
    } catch (error: Exception) {
      Log.w(TAG, "provider call failed: ${error.javaClass.simpleName}")
      return Outcome(false, error = "respuesta inválida")
    }
    // Belt and braces: the key must never surface in a notice the owner reads on screen.
    return if (store.apiKey.isNotBlank() && outcome.error.contains(store.apiKey)) outcome.copy(error = "error del proveedor")
    else outcome
  }

  private fun deepseek(store: JecReplyStore, incoming: String): Outcome {
    val messages = JSONArray()
      .put(JSONObject().put("role", "system").put("content", JecReplyPrompt.system(store.extraRules)))
      .put(JSONObject().put("role", "user").put("content", incoming))
    val body = JSONObject()
      .put("model", store.model)
      .put("messages", messages)
      .put("temperature", TEMPERATURE)
      .put("max_tokens", MAX_TOKENS)
      .put("stream", false)
    val answer = post(DEEPSEEK_URL, body, mapOf("Authorization" to "Bearer ${store.apiKey}"))
    if (answer.first !in 200..299) return Outcome(false, error = describeError(answer.first, answer.second))
    val content = JSONObject(answer.second)
      .optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
    return clean(content)
  }

  private fun gemini(store: JecReplyStore, incoming: String): Outcome {
    val body = JSONObject()
      .put(
        "systemInstruction",
        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", JecReplyPrompt.system(store.extraRules)))),
      )
      .put(
        "contents",
        JSONArray().put(
          JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", incoming))),
        ),
      )
      .put("generationConfig", JSONObject().put("temperature", TEMPERATURE).put("maxOutputTokens", MAX_TOKENS))
    val url = "$GEMINI_URL/${store.model}:generateContent?key=${store.apiKey}"
    val answer = post(url, body, emptyMap())
    if (answer.first !in 200..299) return Outcome(false, error = describeError(answer.first, answer.second))
    val parts = JSONObject(answer.second)
      .optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
    val text = buildString {
      if (parts != null) for (i in 0 until parts.length()) append(parts.optJSONObject(i)?.optString("text").orEmpty())
    }
    return clean(text)
  }

  /** Turns what the model wrote into what WhatsApp gets: the sentinel, the text without wrapping quotes, or a failure. */
  private fun clean(raw: String): Outcome {
    var text = raw.trim()
    if (text.isEmpty()) return Outcome(false, error = "respuesta vacía")
    if (text.uppercase().startsWith(JecReplyPrompt.NO_REPLY)) return Outcome(true, silent = true)
    if (text.length >= 2) {
      val first = text.first()
      val last = text.last()
      val wrapped = (first == '"' && last == '"') || (first == '“' && last == '”') || (first == '«' && last == '»')
      if (wrapped) text = text.substring(1, text.length - 1).trim()
    }
    if (text.isEmpty()) return Outcome(false, error = "respuesta vacía")
    return Outcome(true, reply = text)
  }

  /** POST JSON; returns (status, body). The URL is never logged: for Gemini it carries the key. */
  private fun post(url: String, body: JSONObject, headers: Map<String, String>): Pair<Int, String> {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
      connection.requestMethod = "POST"
      connection.connectTimeout = TIMEOUT_MS
      connection.readTimeout = TIMEOUT_MS
      connection.doOutput = true
      connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
      connection.setRequestProperty("Accept", "application/json")
      for ((name, value) in headers) connection.setRequestProperty(name, value)
      connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
      val status = connection.responseCode
      val stream = if (status in 200..299) connection.inputStream else connection.errorStream
      val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
      return status to text
    } finally {
      connection.disconnect()
    }
  }

  /** "HTTP 401: Authentication Fails" — the provider's own sentence when it gives one, short enough for a notice. */
  private fun describeError(status: Int, body: String): String {
    val message = try {
      val json = JSONObject(body)
      json.optJSONObject("error")?.optString("message").orEmpty().ifBlank { json.optString("message") }
    } catch (_: Exception) {
      ""
    }
    val line = message.lineSequence().firstOrNull()?.trim().orEmpty()
    if (line.isEmpty()) return "HTTP $status"
    val short = if (line.length > MAX_ERROR_CHARS) line.take(MAX_ERROR_CHARS - 1) + "…" else line
    return "HTTP $status: $short"
  }
}
