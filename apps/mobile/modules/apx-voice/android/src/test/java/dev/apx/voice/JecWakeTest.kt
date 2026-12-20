package dev.apx.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JecWakeTest {
  @Test fun theNameAloneWakes() {
    for (said in listOf("JecAgent", "jecagent", "JecAgent.", "jec agent", "YecAgent", "yec agent", "JecAgente", "¡JecAgent!")) {
      assertNotNull("\"$said\" must wake", JecWake.matches(said))
    }
  }

  @Test fun theVariantsWithACallWordWake() {
    for (said in listOf(
      "Oye JecAgent", "oye, jec agent", "Oye YecAgent", "Hola JecAgent", "hola jec agent", "Ok JecAgent", "okay yec agent",
      "ok jecagente", "ey jecagent", "okjecagent", "oyejecagent", "Hola, JecAgent.",
    )) {
      assertNotNull("\"$said\" must wake", JecWake.matches(said))
    }
  }

  @Test fun cheAndTheAgentsNameNeverWake() {
    for (said in listOf("Che JecAgent", "che pino", "Ok Pino", "Hey Pino", "Hola Pino", "Pino", "Oye Pino", "Hola", "ok", "")) {
      assertNull("\"$said\" must not wake", JecWake.matches(said))
    }
    assertTrue(JecWake.denied("Che Pino"))
    assertTrue(JecWake.denied("Ok Pino"))
    assertTrue(JecWake.denied("Che JecAgent"))
    assertFalse(JecWake.denied("Oye JecAgent"))
    assertFalse(JecWake.denied("JecAgent"))
  }

  @Test fun otherWordsAreNotTheName() {
    for (said in listOf("que hora es", "prende la linterna", "hola que tal", "buenos dias", "jec", "agent", "yeah")) {
      assertNull("\"$said\" is not the name", JecWake.matches(said))
    }
  }

  @Test fun thePhrasesAreTheOnesSavedOnTheCore() {
    assertEquals(listOf("JecAgent", "Oye JecAgent", "Hola JecAgent", "Ok JecAgent"), JecWake.PHRASES)
    assertTrue(JecWake.PHRASES.none { it.contains("Pino") || it.contains("Che") })
    for (phrase in JecWake.PHRASES) assertNotNull("\"$phrase\" must wake", JecWake.matches(phrase))
  }
}
