package dev.apx.voice

import android.content.Context
import android.content.res.AssetManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File
import java.util.concurrent.Executors

/**
 * La voz offline de JecAgent: habla sin internet y con la PC apagada. Es una voz neuronal española (Piper
 * es_MX-claude, modelo int8 de ~18 MB) que viaja dentro de la APK con su diccionario de pronunciación (espeak-ng) y
 * corre en el teléfono con sherpa-onnx. La primera vez se copia de assets a la carpeta privada de la app; la
 * síntesis va en un hilo de trabajo y la reproducción en el principal.
 */
object OfflineVoice {
  private const val TAG = "apx-voice"
  private const val ASSET = "tts-es"
  private const val DIR = "tts-es"
  private const val MODEL = "es_MX-claude-high.onnx"
  private const val TOKENS = "tokens.txt"
  private const val DATA = "espeak-ng-data"
  /** El saludo de la llamada rápida (el mismo que dice FastCall al despertar). */
  private const val GREETING = "¿Dime?"

  /** Ritmo de habla: 1.0 es el normal. */
  const val SPEED = 1.0f

  @Volatile private var tts: OfflineTts? = null
  @Volatile private var greetingPcm: ShortArray? = null
  @Volatile private var greetingRate: Int = 22_050
  @Volatile var loading = false
    private set
  @Volatile var failed = false
    private set

  private val main = Handler(Looper.getMainLooper())
  private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "apx-offline-voice").apply { isDaemon = true } }

  /** La voz está cargada y puede hablar ya. */
  fun ready(): Boolean = tts != null

  /** Copia el modelo la primera vez y lo carga. En segundo plano; se puede llamar las veces que sea. */
  @Synchronized
  fun ensure(context: Context, done: ((Boolean) -> Unit)? = null) {
    if (tts != null) {
      done?.invoke(true)
      return
    }
    if (loading) {
      done?.invoke(false)
      return
    }
    loading = true
    failed = false
    val app = context.applicationContext
    worker.execute {
      var ok = false
      try {
        val dir = prepare(app)
        val vits = OfflineTtsVitsModelConfig(
          model = File(dir, MODEL).absolutePath,
          lexicon = "",
          tokens = File(dir, TOKENS).absolutePath,
          dataDir = File(dir, DATA).absolutePath,
        )
        val model = OfflineTtsModelConfig(vits = vits, numThreads = 2, debug = false, provider = "cpu")
        val config = OfflineTtsConfig(model = model, ruleFsts = "", ruleFars = "", maxNumSentences = 1)
        // assetManager va en null a propósito: el modelo se lee de la carpeta de la app (sherpa-onnx aborta si le
        // pasan rutas absolutas junto con el assetManager).
        val made = OfflineTts(null, config)
        // La primera frase ("¿Dime?", el saludo de la llamada rápida) se sintetiza ya: calienta el modelo y se
        // guarda para que suene al instante cuando lo despierte el nombre.
        val began = SystemClock.elapsedRealtime()
        val warm = runCatching { made.generate(GREETING, 0, SPEED) }.getOrNull()
        if (warm != null && warm.samples.isNotEmpty()) {
          greetingPcm = Pcm16.of(warm.samples)
          greetingRate = warm.sampleRate
        }
        Log.i(TAG, "offline voice ready: sr=${made.sampleRate()} speakers=${made.numSpeakers()} greeting=${greetingPcm?.size} samples rms=${warm?.let { Pcm16.rms(it.samples) }} in ${SystemClock.elapsedRealtime() - began} ms")
        tts = made
        ok = true
      } catch (e: Throwable) {
        // Throwable: si la arquitectura del teléfono no trae la librería nativa, el fallo es UnsatisfiedLinkError.
        Log.w(TAG, "offline voice failed: ${e.javaClass.simpleName}: ${e.message}")
      } finally {
        loading = false
        failed = !ok
      }
      if (done != null) main.post { done(ok) }
    }
  }

  /**
   * Dice [text] con la voz offline. Devuelve false si la voz todavía no está lista (quien llama usa la del sistema).
   * [done] llega en el hilo principal cuando terminó de sonar (o si no hubo audio).
   */
  fun speak(text: String, speed: Float = SPEED, done: (() -> Unit)? = null): Boolean {
    val engine = tts ?: return false
    val clean = VoiceText.speakable(text)
    if (clean.isEmpty()) {
      main.post { done?.invoke() }
      return true
    }
    val id = ++seq
    current = id
    onDone = done
    main.post { cancelTrack() }
    val cached = greetingPcm
    if (cached != null && clean == GREETING && speed == SPEED) {
      // El saludo ya está sintetizado: suena de una, sin esperar al modelo.
      main.post { if (current == id) startTrack(cached, greetingRate, cached.size * 1000L / greetingRate) }
      return true
    }
    worker.execute {
      val audio = try {
        engine.generate(clean, 0, speed)
      } catch (e: Throwable) {
        Log.w(TAG, "offline voice generate: ${e.javaClass.simpleName}: ${e.message}")
        null
      }
      if (current != id) return@execute
      if (audio == null || audio.samples.isEmpty()) {
        main.post { if (current == id) finishPlayback() }
        return@execute
      }
      val pcm = Pcm16.of(audio.samples)
      val ms = pcm.size * 1000L / audio.sampleRate
      Log.i(TAG, "offline voice speaks ${pcm.size} samples (${ms} ms) at ${audio.sampleRate} Hz")
      main.post { if (current == id) startTrack(pcm, audio.sampleRate, ms) }
    }
    return true
  }

  /** Corta lo que esté sonando o por sonar; no llama a [speak]'s done. */
  /** ¿Está sonando la voz de la app ahora (o hasta hace un instante)? El oído espera a que termine. */
  fun speaking(): Boolean = android.os.SystemClock.uptimeMillis() < playingUntil

  fun stop() {
    current = ++seq
    onDone = null
    main.post { cancelTrack() }
  }

  // ---------------------------------------------------------------- reproducción

  private var seq = 0
  private var current = 0
  @Volatile private var playingUntil = 0L
  private var onDone: (() -> Unit)? = null
  private var track: AudioTrack? = null
  private val finish = Runnable { finishPlayback() }

  private fun startTrack(pcm: ShortArray, rate: Int, ms: Long) {
    try {
      cancelTrack()
      val made = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder()
          .setUsage(AudioAttributes.USAGE_ASSISTANT)
          .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
          .build())
        .setAudioFormat(AudioFormat.Builder()
          .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
          .setSampleRate(rate)
          .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
          .build())
        .setBufferSizeInBytes(pcm.size * 2)
        .setTransferMode(AudioTrack.MODE_STATIC)
        .build()
      made.write(pcm, 0, pcm.size)
      track = made
      made.play()
      playingUntil = android.os.SystemClock.uptimeMillis() + ms + 350
      main.postDelayed(finish, ms + 300)
    } catch (e: Throwable) {
      Log.w(TAG, "offline voice play: ${e.javaClass.simpleName}: ${e.message}")
      finishPlayback()
    }
  }

  private fun cancelTrack() {
    playingUntil = 0L
    main.removeCallbacks(finish)
    val t = track
    track = null
    if (t != null) {
      runCatching { if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop() }
      runCatching { t.release() }
    }
  }

  private fun finishPlayback() {
    cancelTrack()
    val cb = onDone
    onDone = null
    cb?.invoke()
  }

  // ---------------------------------------------------------------- modelo en el teléfono

  /** La carpeta del modelo en la app; si falta o quedó a medias, la copia de assets otra vez. */
  private fun prepare(app: Context): File {
    val dir = File(app.filesDir, DIR)
    if (complete(dir)) return dir
    dir.deleteRecursively()
    dir.mkdirs()
    copyAssets(app.assets, ASSET, dir)
    if (!complete(dir)) throw IllegalStateException("modelo de voz incompleto en ${dir.absolutePath}")
    Log.i(TAG, "offline voice model copied to ${dir.absolutePath}")
    return dir
  }

  private fun complete(dir: File): Boolean {
    val model = File(dir, MODEL)
    val tokens = File(dir, TOKENS)
    return model.isFile && model.length() > 1_000_000 && tokens.isFile && File(File(dir, DATA), "phondata").isFile
  }

  private fun copyAssets(assets: AssetManager, path: String, to: File) {
    val names = assets.list(path) ?: return
    if (names.isEmpty()) {
      to.parentFile?.mkdirs()
      assets.open(path).use { input -> to.outputStream().use { out -> input.copyTo(out) } }
      return
    }
    to.mkdirs()
    for (name in names) copyAssets(assets, "$path/$name", File(to, name))
  }
}
