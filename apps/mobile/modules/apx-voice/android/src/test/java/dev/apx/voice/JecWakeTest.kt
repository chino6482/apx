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

  @Test fun theShortNameAloneWakes() {
    for (said in listOf(
      "Jec", "jec", "Jec.", "¡Jec!", "Yec", "Jek", "Yek", "Jeck", "Jex", "J. E. C.", "JEC",
      "Jec, prende la linterna", "jec cuanta bateria tengo",
      // Como lo pronuncia el dueño (nota de voz, 20/12/2026): "Jack".
      "Jack", "jack", "Jack.", "¡Jack!", "Yack", "Yak", "Jac", "Jaque", "Jack, prende la linterna",
    )) {
      assertNotNull("\"$said\" must wake", JecWake.matches(said))
    }
  }

  @Test fun theVariantsWithACallWordWake() {
    for (said in listOf(
      "Oye JecAgent", "oye, jec agent", "Oye YecAgent", "Hola JecAgent", "hola jec agent", "Ok JecAgent", "okay yec agent",
      "ok jecagente", "ey jecagent", "okjecagent", "oyejecagent", "Hola, JecAgent.",
      "Oye Jec", "oye, jec", "Hola Jec", "Ok Jec", "ok yec", "ey jec", "okjec", "oyejec", "hola jec.",
      "Oye Jack", "oye, jack", "Hola Jack", "Ok Jack", "ok jack", "ey jack", "okjack", "oyejack", "hola jack.",
    )) {
      assertNotNull("\"$said\" must wake", JecWake.matches(said))
    }
  }

  @Test fun theSlipsWhisperMakesOfTheNameWake() {
    // Lo que whisper (modelo base) escribio en el log del telefono cuando el dueño dijo "Ok, Jec" / "Jec" (20/12/2026).
    for (said in listOf(
      "Ok, Dick.", "Ok, Dick", "Ok, dié.", "Ok, dié", "Ok, ¡Dic!", "Ok, dic", "Ok, dye", "Ok, dek!", "Ok, dec",
      "Ok, yeah!", "Ok, yea", "Dick", "Dick.", "Dic", "dié", "Dye", "Dek", "Gie", "¡Gie!",
    )) {
      assertNotNull("\"$said\" must wake", JecWake.matches(said))
    }
  }

  @Test fun cheAndTheAgentsNameNeverWake() {
    for (said in listOf("Che JecAgent", "Che Jec", "che pino", "Ok Pino", "Hey Pino", "Hola Pino", "Pino", "Oye Pino", "Hola", "ok", "")) {
      assertNull("\"$said\" must not wake", JecWake.matches(said))
    }
    assertTrue(JecWake.denied("Che Pino"))
    assertTrue(JecWake.denied("Ok Pino"))
    assertTrue(JecWake.denied("Che JecAgent"))
    assertTrue(JecWake.denied("Che Jec"))
    assertFalse(JecWake.denied("Oye JecAgent"))
    assertFalse(JecWake.denied("JecAgent"))
    assertFalse(JecWake.denied("Jec"))
  }

  @Test fun otherWordsAreNotTheName() {
    for (said in listOf(
      "que hora es", "prende la linterna", "hola que tal", "buenos dias", "agent", "yeah", "je", "fe", "que", "jefe",
      "red", "fue", "ver", "ya", "ok", "oye",
    )) {
      assertNull("\"$said\" is not the name", JecWake.matches(said))
    }
  }

  @Test fun thePhrasesAreTheOnesSavedOnTheCore() {
    assertEquals(listOf("Jec", "Jack", "JecAgent", "Oye Jack", "Hola Jack", "Ok Jack"), JecWake.PHRASES)
    assertTrue(JecWake.PHRASES.none { it.contains("Pino") || it.contains("Che") })
    for (phrase in JecWake.PHRASES) assertNotNull("\"$phrase\" must wake", JecWake.matches(phrase))
  }
}
