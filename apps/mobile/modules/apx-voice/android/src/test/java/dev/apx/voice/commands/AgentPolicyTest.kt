package dev.apx.voice.commands

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** Tanda 5: visión ("¿qué ves?"), toque por coordenadas y modo agente. */
class AgentPolicyTest {
  private fun parse(text: String): PhoneCommand? =
    CommandRouter.parse(text, Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 20, 10, 5, 0) })

  // ---------------------------------------------------------------- visión

  @Test fun visionQuestions() {
    for (said in listOf(
      "¿Qué ves?", "que ves", "mira la pantalla", "JecAgent, mira la pantalla", "¿qué estas viendo?",
      "describe la pantalla", "¿qué dice esta foto?", "mira esto", "que hay en esta imagen",
    )) {
      assertEquals("\"$said\"", PhoneCommand.Vision(null), parse(said))
    }
    assertEquals(PhoneCommand.Vision("dime que dice el mensaje"), parse("mira la pantalla y dime qué dice el mensaje"))
  }

  @Test fun readingTheScreenStillReadsText() {
    assertEquals(PhoneCommand.ReadScreen, parse("¿qué hay en la pantalla?"))
    assertEquals(PhoneCommand.ReadScreen, parse("lee la pantalla"))
    assertEquals(PhoneCommand.Tap("enviar"), parse("toca Enviar"))
    assertEquals(PhoneCommand.ReadChat, parse("lee este chat"))
  }

  // ---------------------------------------------------------------- toque por coordenadas

  @Test fun tapAtCoordinates() {
    assertEquals(PhoneCommand.TapAt(500, 800), parse("toca en 500 800"))
    assertEquals(PhoneCommand.TapAt(300, 400), parse("toca 300 400"))
    assertEquals(PhoneCommand.TapAt(1080, 2000), parse("toca en la coordenada 1080 2000"))
    // Con un solo número no es coordenada: sigue siendo "tocar" el texto que diga eso.
    assertFalse(parse("toca en 500") is PhoneCommand.TapAt)
  }

  // ---------------------------------------------------------------- modo agente

  @Test fun agentTaskTakesTheWholeObjective() {
    assertEquals(
      PhoneCommand.AgentTask("abre whatsapp y escribele a mama que voy en camino"),
      parse("modo agente, abre WhatsApp y escríbele a mamá que voy en camino"),
    )
    assertEquals(
      PhoneCommand.AgentTask("abre chrome y busca recetas de pasteles"),
      parse("haz esta tarea: abre Chrome y busca recetas de pasteles"),
    )
    assertEquals(PhoneCommand.AgentTask("abre whatsapp y busca a mama"), parse("tarea abre WhatsApp y busca a mamá"))
    assertEquals(PhoneCommand.AgentTask("abre whatsapp y escribele hola"), parse("encárgate de abre WhatsApp y escríbele hola"))
    // Lo que ya era un comando sigue igual.
    assertEquals(PhoneCommand.OpenApp(PhoneApp.WHATSAPP), parse("abre WhatsApp"))
    assertEquals(PhoneCommand.AgentTask("abre whatsapp y prende la linterna"), parse("modo agente abre whatsapp y prende la linterna"))
  }

  @Test fun agentNamesApps() {
    assertEquals(PhoneApp.WHATSAPP, CommandRouter.appNamed("WhatsApp"))
    assertEquals(PhoneApp.WHATSAPP, CommandRouter.appNamed("wasap"))
    assertEquals(PhoneApp.CHROME, CommandRouter.appNamed("Chrome"))
    assertEquals(PhoneApp.SETTINGS, CommandRouter.appNamed("Ajustes"))
    assertEquals(PhoneApp.CHROME, CommandRouter.appNamed("abrir el navegador"))
    assertNull(CommandRouter.appNamed("inventada"))
  }

  // ---------------------------------------------------------------- confirmación antes de lo irreversible

  @Test fun confirmAndCancelWords() {
    for (said in listOf("sí", "Sí, dale", "dale", "confirmo", "hazlo", "mándalo", "envíalo", "ok", "de una", "sí confirmo")) {
      assertTrue("\"$said\"", AgentPolicy.isConfirm(said))
    }
    for (said in listOf("no", "no lo hagas", "mejor no", "cancela", "déjalo", "para")) {
      assertTrue("\"$said\"", AgentPolicy.isCancel(said))
    }
    assertFalse(AgentPolicy.isConfirm("prende la linterna"))
    assertFalse(AgentPolicy.isCancel("sí"))
  }

  @Test fun dangerButtonsAskFirst() {
    for (t in listOf("Enviar", "Send", "Pagar", "Comprar ahora", "Eliminar", "Confirmar", "Llamar", "Publicar")) {
      assertTrue(t, AgentPolicy.isDangerous(t))
    }
    for (t in listOf("WhatsApp", "Abrir", "Buscar", "Atrás", "Siguiente", "Escribir mensaje")) {
      assertFalse(t, AgentPolicy.isDangerous(t))
    }
  }
}
