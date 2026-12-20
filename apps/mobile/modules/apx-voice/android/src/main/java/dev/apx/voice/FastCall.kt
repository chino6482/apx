package dev.apx.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import dev.apx.voice.commands.LocalVoice
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors

/**
 * La llamada rápida del teléfono: al decir "Jec" el teléfono saluda con su propia voz, escucha la orden con el
 * reconocimiento de voz de Android y la resuelve ahí mismo, sin ir y volver de la PC:
 *  - un comando del teléfono (linterna, batería, hora, alarma, llamar…) lo hace CommandRouter;
 *  - lo demás lo contesta el modelo guardado en la app (DeepSeek o Gemini) en una frase;
 *  - si la orden es para Pino (la computadora), la app se la manda a su chat de Home y lo confirma.
 * La PC (el core) solo se usa para ese envío: la llamada ya no espera a whisper ni al motor de voz de la PC.
 */
class FastCall(
  private val context: Context,
  private val settings: Settings,
  private val onEnd: (reason: String) -> Unit,
) {
  private val main = Handler(Looper.getMainLooper())
  private val work = Executors.newSingleThreadExecutor { r -> Thread(r, "apx-fast").apply { isDaemon = true } }
  private val store = VoiceModelStore(context)
  @Volatile private var ended = false
  private var recognizer: SpeechRecognizer? = null
  private var tts: TextToSpeech? = null
  private var afterSpeech: (() -> Unit)? = null
  private var speaking = false

  private val audible = object : Runnable {
    override fun run() {
      if (!speaking || ended) return
      VoiceState.lastAudio = SystemClock.uptimeMillis()
      main.postDelayed(this, 200)
    }
  }

  fun start() {
    VoiceState.set(phase = "connecting", heard = "", mode = "quick", clearProblem = true)
    speakThen(GREETING) { listen() }
  }

  /** Corta la llamada rápida (colgar desde la tarjeta, apagar el despertar, otra llamada). */
  fun cancel() = finish("hangup")

  // ---------------------------------------------------------------- voz del teléfono (TextToSpeech)

  private fun speakThen(text: String, next: (() -> Unit)?) {
    if (ended) return
    afterSpeech = next
    VoiceState.set(phase = "speaking")
    val engine = tts
    if (engine != null) {
      engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE)
      return
    }
    var made: TextToSpeech? = null
    made = TextToSpeech(context.applicationContext) { status ->
      val e = made
      if (ended) {
        runCatching { e?.shutdown() }
        return@TextToSpeech
      }
      if (status != TextToSpeech.SUCCESS || e == null) {
        Log.w(TAG, "fast tts not ready: $status")
        val next = afterSpeech
        afterSpeech = null
        next?.let { main.post(it) }
        return@TextToSpeech
      }
      tts = e
      val es = e.setLanguage(Locale.forLanguageTag("es-ES"))
      if (es == TextToSpeech.LANG_MISSING_DATA || es == TextToSpeech.LANG_NOT_SUPPORTED) e.setLanguage(Locale.getDefault())
      e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
          if (utteranceId != UTTERANCE) return
          speaking = true
          main.post(audible)
        }

        override fun onDone(utteranceId: String?) {
          if (utteranceId == UTTERANCE) speechDone()
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
          if (utteranceId == UTTERANCE) speechDone()
        }

        override fun onStop(utteranceId: String?, interrupted: Boolean) {
          if (utteranceId == UTTERANCE) speechDone()
        }
      })
      e.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE)
    }
  }

  private fun speechDone() {
    speaking = false
    main.post {
      val next = afterSpeech
      afterSpeech = null
      if (!ended) next?.invoke()
    }
  }

  // ---------------------------------------------------------------- oído del teléfono (SpeechRecognizer)

  private fun listen() {
    if (ended) return
    if (!SpeechRecognizer.isRecognitionAvailable(context)) {
      Log.w(TAG, "fast: no recognition service")
      finish("engine")
      return
    }
    VoiceState.set(phase = "listening", heard = "")
    val r = try {
      SpeechRecognizer.createSpeechRecognizer(context)
    } catch (e: Exception) {
      Log.w(TAG, "fast recognizer: $e")
      finish("engine")
      return
    }
    recognizer = r
    r.setRecognitionListener(object : RecognitionListener {
      override fun onReadyForSpeech(params: Bundle?) { VoiceState.set(phase = "listening") }
      override fun onBeginningOfSpeech() {}
      override fun onRmsChanged(rmsdB: Float) {}
      override fun onBufferReceived(buffer: ByteArray?) {}
      override fun onEndOfSpeech() { VoiceState.set(phase = "transcribing") }
      override fun onPartialResults(partialResults: Bundle?) {
        val said = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
        if (!said.isNullOrBlank()) VoiceState.set(heard = said)
      }

      override fun onResults(results: Bundle?) {
        val said = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
        Log.i(TAG, "fast heard: \"${JecWake.plain(said)}\"")
        if (said.isEmpty()) notHeard(SpeechRecognizer.ERROR_NO_MATCH) else answer(said)
      }

      override fun onError(error: Int) {
        if (ended) return
        Log.i(TAG, "fast recognition error: $error")
        notHeard(error)
      }

      override fun onEvent(eventType: Int, params: Bundle?) {}
    })
    try {
      r.startListening(recognizerIntent())
    } catch (e: Exception) {
      Log.w(TAG, "fast startListening: $e")
      finish("engine")
    }
  }

  private fun recognizerIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES")
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "es-ES")
    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 800L)

  private fun notHeard(error: Int) {
    if (ended) return
    val line = when (error) {
      SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
        "No pude escucharte, revisa la conexión."
      SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "No tengo permiso para el micrófono."
      else -> "No te escuché."
    }
    say(line)
  }

  // ---------------------------------------------------------------- qué hacer con lo que dijo

  private fun answer(said: String) {
    if (ended) return
    VoiceState.set(heard = said)
    // 1. Un comando del teléfono: lo hace CommandRouter y CommandReplies lo dice y lo avisa.
    if (LocalVoice.handle(context, said)) {
      Log.i(TAG, "fast command: ${JecWake.plain(said)}")
      main.postDelayed({ finish("command") }, 2600)
      return
    }
    // 2. Lo demás: el modelo de la app, directo por HTTPS.
    if (!store.hasKey()) {
      say("No tengo clave del modelo guardada.")
      return
    }
    VoiceState.set(phase = "thinking")
    work.execute {
      val reply = VoiceBrain.ask(store, said)
      main.post { respond(reply) }
    }
  }

  private fun respond(reply: VoiceBrain.Reply) {
    if (ended) return
    if (!reply.ok || reply.text.isBlank()) {
      Log.w(TAG, "fast model: ${reply.error}")
      say("No pude pensarlo ahora.")
      return
    }
    if (reply.text.startsWith(VoiceBrain.TO_PINO)) {
      val message = reply.text.removePrefix(VoiceBrain.TO_PINO).trim()
      if (message.isEmpty()) {
        say("No entendí qué quieres que le diga a Pino.")
        return
      }
      VoiceState.set(phase = "thinking", heard = message)
      work.execute {
        val ok = tellPino(message)
        main.post { say(if (ok) "Listo, se lo paso a Pino." else "No pude mandarle el mensaje a Pino.") }
      }
    } else {
      say(reply.text)
    }
  }

  /** Le deja el mensaje a Pino en su chat de Home: es el único paso que usa la PC. */
  private fun tellPino(message: String): Boolean = try {
    val core = Core(settings.url, settings.token)
    core.call("threads.send",
      JSONObject().put("thread", HOME_THREAD).put("text", "🎤 $message").put("mode", "send"), effect = true, timeoutS = 25)
    Log.i(TAG, "fast: sent to Pino")
    true
  } catch (e: Exception) {
    Log.w(TAG, "fast: Pino send failed: ${e.message}")
    false
  }

  private fun say(text: String) {
    speakThen(text) { main.postDelayed({ finish("ok") }, 250) }
  }

  // ---------------------------------------------------------------- fin

  private fun finish(reason: String) {
    if (ended) return
    ended = true
    speaking = false
    afterSpeech = null
    recognizer?.let { r -> runCatching { r.cancel(); r.destroy() } }
    recognizer = null
    val e = tts
    tts = null
    if (e != null) {
      runCatching { e.stop() }
      main.postDelayed({ runCatching { e.shutdown() } }, 1200)
    }
    work.shutdown()
    VoiceState.set(heard = "")
    Log.i(TAG, "fast call ended: $reason")
    onEnd(reason)
  }

  companion object {
    private const val TAG = VoiceService.TAG
    private const val UTTERANCE = "jec-fast"
    private const val GREETING = "¿Dime?"
    private const val HOME_THREAD = "home"

    /** La llamada rápida corre cuando hay clave de modelo guardada y el teléfono trae reconocimiento de voz. */
    fun canRun(context: Context): Boolean = try {
      VoiceModelStore(context).hasKey() && SpeechRecognizer.isRecognitionAvailable(context)
    } catch (_: Exception) {
      false
    }
  }
}
