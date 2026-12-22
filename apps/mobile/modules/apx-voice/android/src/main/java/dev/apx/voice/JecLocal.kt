package dev.apx.voice

import android.content.Context
import android.util.Log
import org.json.JSONObject

/**
 * Lo que JecAgent resuelve con el modelo del teléfono cuando contesta "PINO: …" o "MEMORIA: …", compartido por la
 * llamada rápida (voz) y el chat de la app. Lo que es para Pino va a su chat de Home; si la PC no está queda en la
 * cola. Lo que hay que recordar se guarda como nota en la memoria del núcleo, o en la cola si no hay conexión.
 */
object JecLocal {
  private const val TAG = "apx-voice"
  private const val HOME_THREAD = "home"

  fun coreOf(context: Context): Core? {
    val s = Settings(context)
    return if (s.paired()) Core(s.url, s.token) else null
  }

  /** El mensaje para Pino: al chat de Home si la PC está; si no, a la cola. Devuelve lo que hay que decir en voz alta. */
  fun pino(context: Context, message: String, core: Core? = coreOf(context)): String {
    val text = message.trim()
    if (text.isEmpty()) return "No entendí qué quieres que le diga a Pino."
    if (core != null) {
      try {
        core.call("threads.send",
          JSONObject().put("thread", HOME_THREAD).put("text", "🎤 $text").put("mode", "send"), effect = true, timeoutS = 25)
        Log.i(TAG, "sent to Pino")
        return "Listo, se lo paso a Pino."
      } catch (e: Exception) {
        Log.w(TAG, "Pino send failed: ${e.javaClass.simpleName}: ${e.message}")
      }
    }
    Outbox.add(context, Outbox.PINO, text)
    return "Se lo dejo anotado a Pino y se lo paso cuando la compu esté encendida."
  }

  /** Una nota para la memoria compartida. Devuelve lo que hay que decir en voz alta. */
  fun remember(context: Context, note: String, core: Core? = coreOf(context)): String {
    return when (MemorySync.add(context, note, core)) {
      "saved" -> "Listo, lo guardé en tu memoria."
      "queued" -> "Lo anoté; sube a tu memoria en cuanto la compu conecte."
      else -> "No pude guardarlo en la memoria."
    }
  }

  /** La respuesta del modelo ya limpia: si trae marca, se entrega; y el tipo para que el chat lo muestre. */
  fun deliver(context: Context, reply: VoiceBrain.Reply, core: Core? = coreOf(context)): Map<String, Any?> {
    if (!reply.ok || reply.text.isBlank()) {
      Log.w(TAG, "model: ${reply.error}")
      val line = if (reply.error == "sin clave") "No tengo clave del modelo guardada." else "No pude pensarlo ahora."
      return mapOf("kind" to "error", "reply" to line)
    }
    val text = reply.text
    if (text.startsWith(VoiceBrain.TO_MEMORY)) {
      val note = text.removePrefix(VoiceBrain.TO_MEMORY).trim()
      if (note.isEmpty()) return mapOf("kind" to "error", "reply" to "No entendí qué quieres que recuerde.")
      val line = remember(context, note, core)
      return mapOf("kind" to "memory", "said" to note, "reply" to line)
    }
    if (text.startsWith(VoiceBrain.TO_PINO)) {
      val message = text.removePrefix(VoiceBrain.TO_PINO).trim()
      val line = pino(context, message, core)
      return mapOf("kind" to "pino", "said" to message, "reply" to line)
    }
    return mapOf("kind" to "answer", "reply" to text)
  }
}
