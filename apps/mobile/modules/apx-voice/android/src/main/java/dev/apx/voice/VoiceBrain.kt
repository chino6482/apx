package dev.apx.voice

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * El modelo que la app ya tiene guardado para "Respuestas JEC" (DeepSeek o Gemini, su clave y su modelo), en las
 * mismas preferencias privadas que usa el respondedor. La clave solo se usa aquí, en la llamada al proveedor.
 */
class VoiceModelStore(context: Context) {
  private val prefs: SharedPreferences =
    context.applicationContext.getSharedPreferences("jec_responder", Context.MODE_PRIVATE)

  val isGemini: Boolean = prefs.getString("provider", "deepseek") == "gemini"
  val apiKey: String = prefs.getString("api_key", "").orEmpty().trim()
  val model: String = prefs.getString("model", "").orEmpty().trim()
    .ifBlank { if (isGemini) "gemini-2.5-flash" else "deepseek-chat" }

  fun hasKey(): Boolean = apiKey.isNotEmpty()
}

/**
 * La llamada rápida piensa aquí: una sola pregunta al modelo (sin herramientas, respuesta corta) para contestar en voz
 * alta o para decidir que la orden es para Pino, el asistente de la computadora. El modelo contesta `PINO: <mensaje>`
 * cuando la orden es para él.
 */
object VoiceBrain {
  const val TAG = "apx-voice"
  const val TO_PINO = "PINO:"
  private const val TIMEOUT_MS = 15_000
  private const val MAX_TOKENS = 160
  private const val TEMPERATURE = 0.3
  private const val DEEPSEEK_URL = "https://api.deepseek.com/chat/completions"
  private const val GEMINI_URL = "https://generativelanguage.googleapis.com/v1beta/models"

  /** Lo que el modelo respondió: ok con texto (una frase para decir, o "PINO: …"), o el error corto. */
  data class Reply(val ok: Boolean, val text: String = "", val error: String = "")

  fun system(now: Date = Date()): String {
    val stamp = SimpleDateFormat("EEEE d 'de' MMMM 'de' yyyy, HH:mm", Locale.forLanguageTag("es-VE")).format(now)
    return """
      Eres JecAgent, la asistente de voz de Jose en su teléfono. Hoy es $stamp (hora de Venezuela).
      Lo que escribas se escucha en voz alta: español venezolano, cercano, una o dos frases cortas (máximo 30 palabras), sin listas, sin emojis, sin asteriscos ni formato.
      Si Jose te pide decirle, preguntarle, avisarle o encargarle algo a Pino (su asistente principal en la computadora), o pide algo que solo la computadora puede hacer (archivos, correo, WhatsApp, buscar en internet, tareas, recordatorios), no lo intentes tú: contesta exactamente
      PINO: <el mensaje corto para Pino, en primera persona, como lo diría Jose>
      Si es un saludo, una charla, o una pregunta simple que sabes con seguridad, contéstala tú directo.
      No inventes datos (precios, fechas, nombres, datos de clientes): si no estás seguro, mándalo a Pino con PINO:.
    """.trimIndent()
  }

  /** Bloqueante: se llama desde un hilo de trabajo. */
  fun ask(store: VoiceModelStore, said: String): Reply {
    if (store.apiKey.isEmpty()) return Reply(false, error = "sin clave")
    return try {
      if (store.isGemini) gemini(store, said) else deepseek(store, said)
    } catch (e: IOException) {
      Log.w(TAG, "fast model unreachable: ${e.javaClass.simpleName}")
      Reply(false, error = "sin conexión")
    } catch (e: Exception) {
      Log.w(TAG, "fast model failed: ${e.javaClass.simpleName}")
      Reply(false, error = "respuesta inválida")
    }
  }

  private fun deepseek(store: VoiceModelStore, said: String): Reply {
    val body = JSONObject()
      .put("model", store.model)
      .put("messages", JSONArray()
        .put(JSONObject().put("role", "system").put("content", system()))
        .put(JSONObject().put("role", "user").put("content", said)))
      .put("temperature", TEMPERATURE)
      .put("max_tokens", MAX_TOKENS)
      .put("stream", false)
    val answer = post(DEEPSEEK_URL, body, mapOf("Authorization" to "Bearer ${store.apiKey}"))
    if (answer.first !in 200..299) return Reply(false, error = "HTTP ${answer.first}")
    val content = JSONObject(answer.second).optJSONArray("choices")?.optJSONObject(0)
      ?.optJSONObject("message")?.optString("content").orEmpty()
    return clean(content)
  }

  private fun gemini(store: VoiceModelStore, said: String): Reply {
    val body = JSONObject()
      .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system()))))
      .put("contents", JSONArray().put(JSONObject().put("role", "user")
        .put("parts", JSONArray().put(JSONObject().put("text", said)))))
      .put("generationConfig", JSONObject().put("temperature", TEMPERATURE).put("maxOutputTokens", MAX_TOKENS))
    val url = "$GEMINI_URL/${store.model}:generateContent?key=${store.apiKey}"
    val answer = post(url, body, emptyMap())
    if (answer.first !in 200..299) return Reply(false, error = "HTTP ${answer.first}")
    val parts = JSONObject(answer.second).optJSONArray("candidates")?.optJSONObject(0)
      ?.optJSONObject("content")?.optJSONArray("parts")
    val text = buildString {
      if (parts != null) for (i in 0 until parts.length()) append(parts.optJSONObject(i)?.optString("text").orEmpty())
    }
    return clean(text)
  }

  /** Quita lo que el modelo envuelva (comillas, saltos) y deja la marca de Pino si la puso. */
  private fun clean(raw: String): Reply {
    var text = raw.trim()
    if (text.isEmpty()) return Reply(false, error = "respuesta vacía")
    // Un modelo a veces escribe "**PINO:** …": se deja solo la marca.
    text = text.replace(Regex("\\*+"), "")
    val at = text.indexOf(TO_PINO)
    if (at in 0..2) text = TO_PINO + " " + text.substring(at + TO_PINO.length).trim()
    if (text.length >= 2) {
      val first = text.first()
      val last = text.last()
      if ((first == '"' && last == '"') || (first == '«' && last == '»')) text = text.substring(1, text.length - 1).trim()
    }
    if (text.length > 400) text = text.take(400)
    if (text.isEmpty()) return Reply(false, error = "respuesta vacía")
    return Reply(true, text = text)
  }

  /** POST JSON; devuelve (estado, cuerpo). La URL no se registra nunca: la de Gemini lleva la clave. */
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
}
