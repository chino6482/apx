package dev.apx.voice.commands

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import dev.apx.voice.VoiceBrain
import dev.apx.voice.VoiceModelStore
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Los ojos de JecAgent: una captura de la pantalla va al modelo de Gemini (el único guardado que ve imágenes) y la
 * respuesta corta se dice en voz alta. La captura no se guarda en ningún lado: vive lo que dura la pregunta.
 */
object ScreenVision {
  private const val TAG = PhoneActions.TAG
  private const val MAX_WIDTH = 720
  private const val QUALITY = 55
  private val eyes = Executors.newSingleThreadExecutor { r -> Thread(r, "jec-eyes").apply { isDaemon = true } }

  /** La personalidad de la mirada: corto, en venezolano, para escucharlo. */
  fun system(): String = """
    Eres JecAgent, la asistente de voz de Jose en su teléfono. Te llega una captura de la pantalla del teléfono.
    Lo que escribas se escucha en voz alta: español venezolano, cercano, una o dos frases cortas (máximo 45 palabras), sin listas, sin emojis, sin asteriscos ni formato.
    Contesta exactamente lo que Jose pregunta sobre lo que se ve. Si hay un mensaje, una foto, un precio o una notificación, léelo o descríbelo con tus palabras. Si la pantalla está en negro o no se entiende, dilo corto y honesto. No inventes lo que no se ve.
  """.trimIndent()

  /** Reduce la captura y la deja en JPEG (los bytes que van al modelo). */
  fun toJpeg(full: Bitmap): ByteArray {
    val w = full.width.coerceAtLeast(1)
    val h = full.height.coerceAtLeast(1)
    val scaled = if (w > MAX_WIDTH) {
      Bitmap.createScaledBitmap(full, MAX_WIDTH, (h.toLong() * MAX_WIDTH / w).toInt().coerceAtLeast(1), true)
    } else {
      full
    }
    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
    if (scaled !== full) scaled.recycle()
    return out.toByteArray()
  }

  /** La captura en base64, esperando a que llegue (se llama desde un hilo de trabajo). Null si no se pudo. */
  fun captureBase64(svc: JecAccessService, timeoutMs: Long = 4000): String? {
    if (Build.VERSION.SDK_INT < 30) return null
    val latch = CountDownLatch(1)
    var bytes: ByteArray? = null
    svc.screenshot { b ->
      bytes = b
      latch.countDown()
    }
    latch.await(timeoutMs, TimeUnit.MILLISECONDS)
    val b = bytes ?: return null
    return Base64.encodeToString(b, Base64.NO_WRAP)
  }

  /** "¿Qué ves?": mira la pantalla y contesta. done en el hilo principal. */
  fun see(context: Context, question: String?, done: (PhoneActions.Outcome) -> Unit) {
    val main = Handler(Looper.getMainLooper())
    fun reply(out: PhoneActions.Outcome) {
      main.post { done(out) }
    }
    val svc = JecAccessService.instance
    if (svc == null) {
      reply(PhoneActions.Outcome(false, "La accesibilidad de JecAgent está apagada. Anda a Ajustes, Accesibilidad y actívala."))
      return
    }
    val store = VoiceModelStore(context.applicationContext, eyes = true)
    if (!store.hasKey()) {
      reply(PhoneActions.Outcome(false, "Para mirar la pantalla me falta la clave de Gemini. Guárdala en Comandos del teléfono, en Ojos de JecAgent."))
      return
    }
    eyes.execute {
      val shot = captureBase64(svc)
      if (shot == null) {
        reply(PhoneActions.Outcome(false, "No pude tomar la captura de la pantalla."))
        return@execute
      }
      val ask = question?.takeIf { it.isNotBlank() } ?: "¿Qué hay en la pantalla? Dilo en una o dos frases."
      val r = VoiceBrain.askRaw(store, system(), ask, shot, 320)
      Log.i(TAG, "vision ask: ok=${r.ok} ${if (r.ok) r.text.take(80) else r.error}")
      reply(if (r.ok) PhoneActions.Outcome(true, r.text) else PhoneActions.Outcome(false, "No pude mirar la pantalla: ${r.error}."))
    }
  }
}
