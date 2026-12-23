package dev.apx.voice

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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
import dev.apx.voice.commands.CommandReplies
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
  /** Desde cuándo espera a Jose sin oírlo; en 0 se toma al empezar a escuchar tras una respuesta. */
  private var idleSince = 0L
  private var everHeard = false
  private var nudged = false

  /** Volver a escuchar cuando la voz del teléfono ya se calló. */
  private val rehear = Runnable { if (!ended) listen() }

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
    // La voz del teléfono todavía está sonando (el saludo o la respuesta de un comando): se espera a que termine. Si
    // no, el micrófono oye al propio teléfono y le contesta su propia frase.
    if (LocalVoice.busy || OfflineVoice.speaking() || CommandReplies.speaking() || VoiceState.audible()) {
      main.removeCallbacks(rehear)
      main.postDelayed(rehear, 300)
      return
    }
    if (idleSince == 0L) idleSince = SystemClock.uptimeMillis()
    // 1. Con internet, el oído de Google: entiende el español mucho mejor que el modelo chico offline.
    // 2. Sin internet (o si Google falla a mitad), el oído offline de Vosk. Si el modelo aún no está, Google igual.
    if (online() && SpeechRecognizer.isRecognitionAvailable(context)) listenGoogle()
    else if (LocalStt.ready()) listenOffline()
    else listenGoogle()
  }

  /** ¿Hay internet de verdad (red validada) para oír con Google? */
  private fun online(): Boolean = try {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val caps = cm.getNetworkCapabilities(cm.activeNetwork)
    caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
      caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
  } catch (_: Exception) {
    false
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
      if (text.isBlank()) silence() else answer(text)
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
        Log.i(TAG, "fast heard (google): \"${JecWake.plain(said)}\"")
        if (said.isEmpty()) silence() else answer(said)
      }

      override fun onError(error: Int) {
        if (ended) return
        Log.i(TAG, "fast recognition error: $error")
        val red = error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
          error == SpeechRecognizer.ERROR_SERVER || error == SpeechRecognizer.ERROR_CLIENT ||
          error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_AUDIO
        if (red && LocalStt.ready()) {
          // Se cayó la red o Google no respondió: este mismo turno se oye con el modelo offline.
          Log.i(TAG, "fast: Google falló ($error), sigo con el oído offline")
          dropRecognizer()
          listenOffline()
          return
        }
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

  private fun dropRecognizer() {
    recognizer?.let { r -> runCatching { r.cancel(); r.destroy() } }
    recognizer = null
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
    when (error) {
      SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
        endWith("No pude escucharte, revisa la conexión.")
      SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> endWith("No tengo permiso para el micrófono.")
      // Silencio o no se entendió: la charla sigue abierta hasta que se cumpla el rato.
      else -> silence()
    }
  }

  /** Nadie habló en este turno: la primera vez se lo digo, y sigue esperando hasta que venza el rato de charla. */
  private fun silence() {
    if (ended) return
    if (!everHeard && !nudged) {
      nudged = true
      Log.i(TAG, "fast silence: nothing heard")
      speakThen(NOT_HEARD) { main.postDelayed({ if (!ended) continueOrFinish() }, 200) }
      return
    }
    continueOrFinish()
  }

  /**
   * Después de contestar, la llamada sigue prendida y vuelve a escuchar. Si pasa el rato de charla sin oír la voz
   * de Jose, se despide y se apaga sola.
   */
  private fun continueOrFinish() {
    if (ended) return
    if (idleSince == 0L) idleSince = SystemClock.uptimeMillis()
    val idle = SystemClock.uptimeMillis() - idleSince
    if (TalkWindow.shouldContinue(idle)) {
      Log.i(TAG, "fast still on: ${idle / 1000}s callado, sigo escuchando")
      listen()
    } else {
      Log.i(TAG, "fast window over: ${idle / 1000}s sin voz")
      endWith(BYE, reason = "idle")
    }
  }

  /**
   * Tras un comando: espera lo que tarda (el modo agente y la visión piensan varios segundos) y después sigue la
   * charla. Mientras LocalVoice.busy esté prendido se vuelve a mirar cada medio segundo.
   */
  private fun waitCommand(delayMs: Long, waited: Long = 0) {
    main.postDelayed({
      if (ended) return@postDelayed
      if (LocalVoice.busy && waited < 75_000) waitCommand(400, waited + 400) else continueOrFinish()
    }, delayMs)
  }

  // ---------------------------------------------------------------- qué hacer con lo que dijo

  private fun answer(said: String) {
    if (ended) return
    VoiceState.set(heard = said)
    everHeard = true
    idleSince = 0L
    // "Cuelga", "cuelga la llamada", "apágate": corto ya, sin ir al modelo.
    if (TalkWindow.isHangup(said)) {
      Log.i(TAG, "fast hangup: ${JecWake.plain(said)}")
      endWith("Listo, cuelgo.")
      return
    }
    // Se despidió ("gracias", "nada más"…): contesto y se apaga ya.
    if (TalkWindow.isFarewell(said)) {
      Log.i(TAG, "fast farewell: ${JecWake.plain(said)}")
      endWith(BYE)
      return
    }
    // 1. Un comando del teléfono: lo hace CommandRouter y CommandReplies lo dice y lo avisa. Después sigue escuchando.
    if (LocalVoice.handle(context, said)) {
      Log.i(TAG, "fast command: ${JecWake.plain(said)}")
      waitCommand(TalkWindow.COMMAND_WAIT_MS)
      return
    }
    val history = LocalChatStore.forModel(context)
    LocalChatStore.add(context, "user", said)
    // 2. Lo demás: el modelo de la app, directo por HTTPS, con la memoria del superagente.
    if (!store.hasKey()) {
      LocalChatStore.add(context, "jec", NO_KEY)
      endWith(NO_KEY)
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

  /** Dice una frase y cierra la llamada (error, despedida por silencio). */
  private fun endWith(text: String, reason: String = "ok") {
    if (ended) return
    speakThen(text) { main.postDelayed({ finish(reason) }, 200) }
  }

  /** Dice una frase y sigue escuchando: la charla queda abierta hasta que pase el rato sin voz. `record` la guarda en el chat. */
  private fun say(text: String, record: Boolean = true) {
    if (ended) return
    if (record) LocalChatStore.add(context, "jec", text)
    speakThen(text) { main.postDelayed({ if (!ended) continueOrFinish() }, 200) }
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
    private const val NOT_HEARD = "No te escuché."
    private const val BYE = "Cualquier cosa me llamas."

    /** La llamada rápida corre con el modelo offline listo o con el reconocimiento de voz del teléfono. */
    fun canRun(context: Context): Boolean = try {
      LocalStt.ready() || SpeechRecognizer.isRecognitionAvailable(context)
    } catch (_: Exception) {
      false
    }
  }
}
