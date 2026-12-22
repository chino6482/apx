package dev.apx.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * El oído de la llamada rápida cuando no hay internet (o no hay servicio de reconocimiento de Google): graba una
 * frase del micrófono, corta cuando Jose se calla y la pasa por el modelo offline (LocalStt). Funciona con la PC
 * apagada: solo el modelo del teléfono está en el medio.
 */
class OfflineEar(private val context: Context) {
  private val main = Handler(Looper.getMainLooper())
  @Volatile private var stopped = false
  @Volatile private var record: AudioRecord? = null
  private var thread: Thread? = null

  fun cancel() {
    stopped = true
    runCatching { record?.stop() }
  }

  /** Escucha UNA frase y devuelve el texto ("" si no oyó nada). El callback llega en el hilo principal. */
  fun listen(done: (String) -> Unit) {
    if (stopped) return
    if (!LocalStt.ready()) {
      main.post { done("") }
      return
    }
    thread = Thread({ capture(done) }, "apx-ear").also { it.start() }
  }

  @SuppressLint("MissingPermission")
  private fun capture(done: (String) -> Unit) {
    val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    var rec: AudioRecord? = null
    var text = ""
    try {
      for (attempt in 0 until 8) {
        if (stopped) return
        rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
          AudioFormat.ENCODING_PCM_16BIT, max(minBuf * 2, RATE))
        if (rec.state == AudioRecord.STATE_INITIALIZED) {
          runCatching { rec.startRecording() }
          if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) break
        }
        rec.release()
        rec = null
        Thread.sleep(120)
      }
      val r = rec ?: return
      record = r
      val chunk = RATE / 50 // 20 ms
      val buf = ShortArray(chunk)
      val all = ByteArrayOutputStream()
      var floor = -1.0
      var speechMs = 0
      var silenceMs = 0
      var heard = false
      var waited = 0
      var total = 0
      var from = -1
      var to = 0
      while (!stopped) {
        val n = r.read(buf, 0, chunk)
        if (n <= 0) continue
        var sum = 0.0
        for (i in 0 until n) sum += buf[i].toDouble() * buf[i]
        val rms = sqrt(sum / n)
        floor = when {
          floor < 0 -> rms
          rms < floor -> floor * 0.70 + rms * 0.30
          !heard -> floor * 0.995 + rms * 0.005
          else -> floor
        }
        val enter = min(max(max(floor * 4.0, floor + MARGIN * 1.6), MIN_THRESHOLD), MAX_THRESHOLD)
        val keep = max(max(floor * 2.6, floor + MARGIN), MIN_THRESHOLD)
        val loud = rms > (if (heard) keep else enter)
        all.write(WakeListener.bytes(buf, n), 0, n * 2)
        val ms = n * 1000 / RATE
        if (loud) {
          heard = true
          if (from < 0) from = max(0, total - 2 * chunk)
          to = total + n
          speechMs += ms
          silenceMs = 0
        } else if (heard) {
          speechMs += ms
          silenceMs += ms
        } else {
          waited += ms
        }
        if (heard && silenceMs >= SILENCE_MS) break
        if (speechMs >= MAX_MS) break
        if (!heard && waited >= NO_SPEECH_MS) break
        total += n
      }
      if (heard) {
        // Solo lo hablado (con su colita): fuera la espera delante y el silencio de después.
        val pcm = LocalStt.shortsOfPcm(all.toByteArray(), 0)
        val a = min(max(from, 0), pcm.size)
        val b = min(to + RATE * 3 / 10, pcm.size)
        text = LocalStt.text(boost(if (b > a) pcm.copyOfRange(a, b) else pcm))
      }
    } catch (e: Exception) {
      Log.w(TAG, "offline ear: $e")
    } finally {
      runCatching { record?.stop() }
      runCatching { record?.release() }
      record = null
    }
    val result = text
    main.post { if (!stopped) done(result) }
  }

  /** Si la voz llegó bajita, la sube a un nivel cómodo para el modelo (sin pasarse de 6 veces). */
  private fun boost(pcm: ShortArray): ShortArray {
    var peak = 0
    for (v in pcm) {
      val a = if (v < 0) -v.toInt() else v.toInt()
      if (a > peak) peak = a
    }
    if (peak == 0) return pcm
    val g = min(6.0, 24000.0 / peak)
    if (g <= 1.05) return pcm
    val out = ShortArray(pcm.size)
    for (i in pcm.indices) {
      val v = (pcm[i] * g).toInt()
      out[i] = v.coerceIn(-32768, 32767).toShort()
    }
    return out
  }

  companion object {
    private const val TAG = "apx-voice"
    const val RATE = 16000
    private const val MIN_THRESHOLD = 80.0
    private const val MAX_THRESHOLD = 5000.0
    private const val MARGIN = 55.0
    private const val SILENCE_MS = 1100
    private const val MAX_MS = 9000
    private const val NO_SPEECH_MS = 6000
  }
}
