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
import java.util.Locale
import java.util.concurrent.Executors

/**
 * La llamada rápida del teléfono: al decir "Jec" el teléfono saluda con su propia voz, escucha la orden (con el oído
 * offline de Vosk, o el reconocimiento de Android si el modelo no está) y la resuelve ahí mismo, sin ir y volver de
 * la PC:
 *  - un comando del teléfono (linterna, batería, hora, alarma, llamar…) lo hace CommandRouter;
 *  - lo demás lo contesta el modelo guardado en la app (DeepSeek o Gemini) con la memoria del superagente;
 *  - si la orden es para Pino, se le manda a su chat de Home (o queda en la cola si la PC está apagada);
 *  - si Jose pide recordar algo, la nota sube a la memoria compartida (o queda en la cola).
 * La PC ya no está en el medio: si no está, la llamada funciona igual y lo pendiente sale después.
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
  private var ear: OfflineEar? = null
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
    // De paso, la memoria del superagente se refresca si la PC está; si no, se usa la última copia guardada.
    work.execute { runCatching { MemorySync.refresh(context) } }
    // Y la voz offline se va cargando si el servicio todavía no la había pedido.
    OfflineVoice.ensure(context)
    speakThen(GREETING) { listen() }
  }

  /** Corta la llamada rápida (colgar desde la tarjeta, apagar el despertar, otra llamada). */
  fun cancel() = finish("hangup")

  // ---------------------------------------------------------------- voz del teléfono (TextToSpeech)

  private fun speakThen(text: String, next: (() -> Unit)?) {
    if (ended) return
    afterSpeech = next
    VoiceState.set(phase = "speaking")
    // 1. La voz offline de la app (Piper, dentro del teléfono): habla sin internet y con la PC apagada.
    if (OfflineVoice.ready() && OfflineVoice.speak(text) { speechDone() }) {
      speaking = true
      main.post(audible)
      return
    }
    // 2. Si no está lista todavía, la voz del sistema (TextToSpeech).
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

  // ---------------------------------------------------------------- oído del teléfono

  private fun listen() {
    if (ended) return
    // Con el modelo offline listo se oye sin internet; si no, el reconocedor de Android (como antes).
    if (LocalStt.ready()) listenOffline() else listenGoogle()
  }

  /** El oído offline: una frase por el modelo español de Vosk, con la PC apagada también. */
  private fun listenOffline() {
    VoiceState.set(phase = "listening", heard = "")
    val e = OfflineEar(context)
    ear = e
    e.listen { text ->
      ear = null
      if (ended) return@listen
      Log.i(TAG, "fast heard (offline): \"${JecWake.plain(text)}\"")
      if (text.isBlank()) notHeard(SpeechRecognizer.ERROR_NO_MATCH) else answer(text)
    }
  }

  private fun listenGoogle() {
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
    say(line, record = false)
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
    val history = LocalChatStore.forModel(context)
    LocalChatStore.add(context, "user", said)
    // 2. Lo demás: el modelo de la app, directo por HTTPS, con la memoria del superagente.
    if (!store.hasKey()) {
      LocalChatStore.add(context, "jec", NO_KEY)
      finishAfter(NO_KEY)
      return
    }
    VoiceState.set(phase = "thinking")
    val memory = MemorySync.digest(context)
    work.execute {
      val reply = VoiceBrain.ask(store, said, history, memory)
      if (ended) return@execute
      // La entrega (a Pino o a la memoria) también aquí: es red, y en el hilo principal Android la corta.
      val out = JecLocal.deliver(context, reply)
      val line = out["reply"] as? String ?: return@execute
      Log.i(TAG, "fast ${out["kind"]}: ${((out["said"] as? String) ?: line).take(90)}")
      LocalChatStore.add(context, "jec", line)
      main.post { if (!ended) say(line, record = false) }
    }
  }

  private fun finishAfter(text: String) {
    speakThen(text) { main.postDelayed({ finish("ok") }, 250) }
  }

  /** Dice una frase y cierra la llamada. `record` guarda la frase en el chat del teléfono. */
  private fun say(text: String, record: Boolean = true) {
    if (record) LocalChatStore.add(context, "jec", text)
    finishAfter(text)
  }

  // ---------------------------------------------------------------- fin

  private fun finish(reason: String) {
    if (ended) return
    ended = true
    speaking = false
    afterSpeech = null
    OfflineVoice.stop()
    ear?.cancel()
    ear = null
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
    private const val NO_KEY = "No tengo clave del modelo guardada."

    /** La llamada rápida corre con el modelo offline listo o con el reconocimiento de voz del teléfono. */
    fun canRun(context: Context): Boolean = try {
      LocalStt.ready() || SpeechRecognizer.isRecognitionAvailable(context)
    } catch (_: Exception) {
      false
    }
  }
}
