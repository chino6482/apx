package dev.apx.voice

import kotlin.math.roundToInt

/**
 * Ayudantes de la voz que no tocan Android (se prueban en la JVM): el texto que se dice y el paso de las muestras
 * de la voz offline a PCM 16 bits.
 */
object VoiceText {
  /** Quita marcas de formato (asteriscos, numerales, comillas invertidas) y deja el texto tal como se dice. */
  fun speakable(text: String): String = text
    .replace(Regex("\\*+|#+|`+"), "")
    .replace(Regex("\\s+"), " ")
    .trim()
}

/** Muestras de audio en coma flotante (-1..1) a PCM 16 bits con signo, para reproducir o probar sin Android. */
object Pcm16 {
  fun of(samples: FloatArray): ShortArray = ShortArray(samples.size) { i ->
    val v = samples[i].coerceIn(-1f, 1f) * 32767f
    v.roundToInt().coerceIn(-32768, 32767).toShort()
  }

  /** Volumen cuadrático medio de las muestras (0 = silencio, ~0.1 es voz normal). */
  fun rms(samples: FloatArray): Float {
    if (samples.isEmpty()) return 0f
    var sum = 0.0
    for (s in samples) sum += s.toDouble() * s
    return Math.sqrt(sum / samples.size).toFloat()
  }
}
