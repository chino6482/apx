package dev.apx.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TalkWindowTest {
  @Test fun staysOnForTheIdleStretchThenCloses() {
    assertTrue(TalkWindow.shouldContinue(0))
    assertTrue(TalkWindow.shouldContinue(6_000))
    assertTrue(TalkWindow.shouldContinue(TalkWindow.IDLE_MS - 1))
    assertFalse(TalkWindow.shouldContinue(TalkWindow.IDLE_MS))
    assertFalse(TalkWindow.shouldContinue(TalkWindow.IDLE_MS + 10_000))
  }

  @Test fun shortFarewellsCloseTheChat() {
    for (said in listOf("Gracias", "¡Muchas gracias, Jec!", "adiós", "Chau", "nada más", "Eso es todo", "ok gracias", "hasta luego")) {
      assertTrue(said, TalkWindow.isFarewell(said))
    }
  }

  @Test fun ordinaryTalkIsNotAFarewell() {
    for (said in listOf("gracias por el dato, pero necesito otra cosa", "listo", "¿cómo estás?", "qué hora es", "dile a Pino que ya voy")) {
      assertFalse(said, TalkWindow.isFarewell(said))
    }
  }

  @Test fun hangUpPhrases() {
    for (said in listOf("cuelga", "cuelga la llamada", "cuélgate", "corta la llamada", "apágate", "termina la llamada")) {
      assertTrue(said, TalkWindow.isHangup(said))
    }
    for (said in listOf("cómo cuelgo una llamada", "qué hora es", "cuéntame de la linterna")) {
      assertFalse(said, TalkWindow.isHangup(said))
    }
  }
}
