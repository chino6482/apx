package dev.apx.voice

import android.content.Context
import android.util.Log
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.StorageService

/**
 * El oído offline del teléfono. El modelo español de Vosk (pequeño, ~40 MB) viaja dentro de la app en assets/model-es
 * y la primera vez se copia a la carpeta privada. Con él JecAgent decide solo si lo que oyó fue su nombre y entiende
 * las órdenes de la llamada rápida sin la PC y sin internet.
 */
object LocalStt {
  private const val TAG = "apx-voice"
  private const val ASSET = "model-es"
  private const val TARGET = "model-es"

  @Volatile var model: Model? = null
    private set
  @Volatile var loading = false
    private set
  @Volatile var failed = false
    private set

  /** El modelo ya está en memoria y puede oír. */
  fun ready(): Boolean = model != null

  /** Baja el modelo (la primera vez lo copia de la APK) en segundo plano. Se puede llamar las veces que sea. */
  @Synchronized
  fun ensure(context: Context, done: ((Boolean) -> Unit)? = null) {
    if (model != null) {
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
    try {
      LibVosk.setLogLevel(LogLevel.WARNINGS)
      StorageService.unpack(
        app, ASSET, TARGET,
        { loaded ->
          synchronized(this) {
            model = loaded
            loading = false
            failed = loaded == null
          }
          Log.i(TAG, "local stt ready")
          done?.invoke(loaded != null)
        },
        { e ->
          synchronized(this) {
            loading = false
            failed = true
          }
          Log.w(TAG, "local stt failed: ${e.message}")
          done?.invoke(false)
        },
      )
    } catch (e: Exception) {
      loading = false
      failed = true
      Log.w(TAG, "local stt: $e")
      done?.invoke(false)
    }
  }

  /** El texto de un trozo de voz: PCM 16 kHz, 16 bits, mono, sin cabecera. "" si no oyó palabras. */
  fun text(pcm: ShortArray, sampleRate: Float = 16000f): String {
    val m = model ?: return ""
    if (pcm.size < 1600) return ""
    val recognizer = Recognizer(m, sampleRate)
    try {
      recognizer.acceptWaveForm(pcm, pcm.size)
      val json = recognizer.finalResult
      return JSONObject(json).optString("text").trim()
    } catch (e: Exception) {
      Log.w(TAG, "local stt text: $e")
      return ""
    } finally {
      runCatching { recognizer.close() }
    }
  }

  /** Lo mismo, desde el WAV que arma WakeListener (cabecera de 44 bytes). */
  fun textOfWav(wav: ByteArray): String = text(shortsOfPcm(wav, 44))

  /** Los bytes PCM de 16 bits con signo y orden de byte bajo primero que empiezan en [skip]. */
  fun shortsOfPcm(raw: ByteArray, skip: Int, length: Int = raw.size - skip): ShortArray {
    val n = maxOf(0, (length / 2))
    val out = ShortArray(n)
    var i = 0
    var o = skip
    while (i < n && o + 1 < raw.size) {
      out[i] = ((raw[o].toInt() and 0xff) or (raw[o + 1].toInt() shl 8)).toShort()
      i++
      o += 2
    }
    return out
  }
}
