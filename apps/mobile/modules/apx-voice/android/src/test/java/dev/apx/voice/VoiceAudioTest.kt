package dev.apx.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAudioTest {
  @Test
  fun floatsBecomeSignedPcm16() {
    val pcm = Pcm16.of(floatArrayOf(0f, 1f, -1f, 0.5f, 2f, -2f))
    assertEquals(0.toShort(), pcm[0])
    assertEquals(32767.toShort(), pcm[1])
    assertEquals((-32767).toShort(), pcm[2])
    assertEquals(16384.toShort(), pcm[3])
    // Los extremos se recortan en vez de dar la vuelta.
    assertEquals(32767.toShort(), pcm[4])
    assertEquals((-32767).toShort(), pcm[5])
  }

  @Test
  fun rmsSeesSpeechAndSilence() {
    assertEquals(0f, Pcm16.rms(FloatArray(0)), 0f)
    assertEquals(0f, Pcm16.rms(FloatArray(160) { 0f }), 0.0001f)
    val voiced = FloatArray(160) { i -> if (i % 2 == 0) 0.2f else -0.2f }
    assertEquals(0.2f, Pcm16.rms(voiced), 0.0001f)
  }

  @Test
  fun speakableDropsFormattingAndExtraSpaces() {
    assertEquals("Hola, Jose. Son las 8:30.", VoiceText.speakable("  **Hola,**   Jose.\nSon las 8:30.  "))
    assertEquals("Listo: 3.9 USDT", VoiceText.speakable("`Listo`: 3.9 USDT"))
    assertEquals("", VoiceText.speakable("   "))
  }
}
