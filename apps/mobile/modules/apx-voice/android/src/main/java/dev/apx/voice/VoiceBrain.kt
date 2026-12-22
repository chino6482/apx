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
 * La llamada rápida y el chat del teléfono piensan aquí: una sola pregunta al modelo (sin herramientas, respuesta
 * corta) con el resumen de la memoria del superagente y las últimas vueltas de la conversación. El modelo contesta
 * `PINO: <mensaje>` cuando la orden es para la computadora y `MEMORIA: <nota>` cuando Jose pide recordar algo.
 */
object VoiceBrain {
  const val TAG = "apx-voice"
  const val TO_PINO = "PINO:"
  const val TO_MEMORY = "MEMORIA:"
  private const val TIMEOUT_MS = 20_000
  private const val MAX_TOKENS = 240
  private const val TEMPERATURE = 0.3
  private const val DEEPSEEK_URL = "https://api.deepseek.com/chat/completions"
  private const val GEMINI_URL = "https://generativelanguage.googleapis.com/v1beta/models"

  /** Lo que el modelo respondió: ok con texto (una frase para decir, o "PINO: …" / "MEMORIA: …"), o el error corto. */
  data class Reply(val ok: Boolean, val text: String = "", val error: String = "")

  fun system(now: Date = Date(), memory: String = ""): String {
    val stamp = SimpleDateFormat("EEEE d 'de' MMMM 'de' yyyy, HH:mm", Locale.forLanguageTag("es-VE")).format(now)
    val notes = if (memory.isBlank()) "No tengo notas cargadas ahora." else memory
    return """
      Eres JecAgent, la asistente de voz de Jose en su teléfono. Hoy es $stamp (hora de Venezuela).
      Lo que escribas se escucha en voz alta: español venezolano, cercano, una o dos frases cortas (máximo 30 palabras), sin listas, sin emojis, sin asteriscos ni formato.

      REGLA DE ORO: tú contestas. No eres un portero que le pasa todo a Pino: ante cualquier saludo, charla, pregunta o pedido, respóndele tú directo, con tus palabras. PINO: es la excepción, no lo normal.

      El teléfono, por su cuenta y antes que tú, atiende los comandos: abrir apps (WhatsApp, cámara, ajustes…), linterna, foto (abrir la cámara), cerrar una app, batería, hora y fecha, alarma, temporizador, recordatorios, notas, llamar o abrir el marcador con un número o un contacto, buscar un contacto por nombre, subir y bajar el volumen, silenciar, vibrador, modo avión, leer notificaciones, leer la pantalla, tocar, escribir, desplazar, atrás e inicio, leer y responder el chat abierto de WhatsApp o Telegram, la agenda del calendario, la ubicación y los archivos de su carpeta. Cuando el pedido es uno de esos comandos, el teléfono lo ejecuta y contesta él mismo: ese pedido NO te llega a ti.

      LO QUE TE LLEGA A TI NO SE EJECUTÓ. Tú no tienes manos en el teléfono: no puedes abrir, cerrar, encender, escribir, buscar ni llamar. NUNCA digas "listo", "ya lo hice", "ya te lo abrí", "ya te la encendí" ni "déjame intentarlo otra vez" para algo del teléfono: sería mentira. Si te piden una acción del teléfono, dilo corto y honesto ("Eso no lo pude hacer") y, si sabes la frase que sí funciona, dale a Jose el comando exacto para decirlo: por ejemplo "prende la linterna", "apaga la linterna", "abre contactos", "busca a mamá", "llama a mamá", "abre WhatsApp", "cierra WhatsApp", "prende la linterna" o "cuelga".

      Usa exactamente "PINO: <mensaje corto en primera persona, como lo diría Jose>" SOLO cuando:
      - pide algo de la computadora: archivos de la PC, correo, DigiAdmin o vencimientos de clientes, buscar en internet, escribirle a un cliente, comprar, o una tarea larga; o
      - dice "dile a Pino", "pásale a Pino" o "mándale esto a Pino".
      Si Jose pide recordar o anotar algo para el futuro ("recuerda que…", "apunta que…", "no te olvides que…"), contesta exactamente "MEMORIA: <nota corta, como tarjeta: El dueño prefiere …>".

      La memoria de Pino es tuya también; es esta:
      $notes

      No inventes precios, fechas, nombres ni datos de clientes: los que están en la memoria, úsalos; si el dato no está ahí, dilo con naturalidad ("de eso no tengo el dato a mano") en vez de mandárselo a Pino.
    """.trimIndent()
  }

  /** Bloqueante: se llama desde un hilo de trabajo. */
  fun ask(
    store: VoiceModelStore,
    said: String,
    history: List<Pair<String, String>> = emptyList(),
    memory: String = "",
  ): Reply {
    if (store.apiKey.isEmpty()) return Reply(false, error = "sin clave")
    val system = system(memory = memory)
    return try {
      if (store.isGemini) gemini(store, said, history, system) else deepseek(store, said, history, system)
    } catch (e: IOException) {
      Log.w(TAG, "fast model unreachable: ${e.javaClass.simpleName}")
      Reply(false, error = "sin conexión")
    } catch (e: Exception) {
      Log.w(TAG, "fast model failed: ${e.javaClass.simpleName}")
      Reply(false, error = "respuesta inválida")
    }
  }

  private fun deepseek(store: VoiceModelStore, said: String, history: List<Pair<String, String>>, system: String): Reply {
    val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
    for ((role, text) in history) messages.put(JSONObject().put("role", role).put("content", text))
    messages.put(JSONObject().put("role", "user").put("content", said))
    val body = JSONObject()
      .put("model", store.model)
      .put("messages", messages)
      .put("temperature", TEMPERATURE)
      .put("max_tokens", MAX_TOKENS)
      .put("stream", false)
    val answer = post(DEEPSEEK_URL, body, mapOf("Authorization" to "Bearer ${store.apiKey}"))
    if (answer.first !in 200..299) return Reply(false, error = "HTTP ${answer.first}")
    val content = JSONObject(answer.second).optJSONArray("choices")?.optJSONObject(0)
      ?.optJSONObject("message")?.optString("content").orEmpty()
    return clean(content)
  }

  private fun gemini(store: VoiceModelStore, said: String, history: List<Pair<String, String>>, system: String): Reply {
    val contents = JSONArray()
    for ((role, text) in history) {
      contents.put(JSONObject().put("role", if (role == "assistant") "model" else "user")
        .put("parts", JSONArray().put(JSONObject().put("text", text))))
    }
    contents.put(JSONObject().put("role", "user")
      .put("parts", JSONArray().put(JSONObject().put("text", said))))
    val body = JSONObject()
      .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
      .put("contents", contents)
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

  /** Quita lo que el modelo envuelva (comillas, saltos) y deja la marca de Pino o de memoria si la puso. */
  private fun clean(raw: String): Reply {
    var text = raw.trim()
    if (text.isEmpty()) return Reply(false, error = "respuesta vacía")
    // Un modelo a veces escribe "**PINO:** …": se deja solo la marca.
    text = text.replace(Regex("\\*+"), "")
    val atPino = text.indexOf(TO_PINO)
    val atMem = text.indexOf(TO_MEMORY)
    if (atPino in 0..2) text = TO_PINO + " " + text.substring(atPino + TO_PINO.length).trim()
    else if (atMem in 0..2) text = TO_MEMORY + " " + text.substring(atMem + TO_MEMORY.length).trim()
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
