package dev.apx.voice.commands

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class CommandRouterTest {
  private fun now(): Calendar = Calendar.getInstance().apply {
    set(2026, Calendar.DECEMBER, 20, 10, 5, 0)
    set(Calendar.MILLISECOND, 0)
  }

  private fun parse(text: String): PhoneCommand? = CommandRouter.parse(text, now())

  @Test fun torchOnAndOff() {
    for (said in listOf("prende la linterna", "enciende la linterna", "activa la linterna", "prende el flash", "alumbra", "JecAgent, prende la linterna", "prende la linterna por favor")) {
      assertEquals("\"$said\"", PhoneCommand.Flashlight(true), parse(said))
    }
    for (said in listOf("apaga la linterna", "desactiva la linterna", "quita la linterna", "apaga el flash", "Oye JecAgent, apaga la linterna")) {
      assertEquals("\"$said\"", PhoneCommand.Flashlight(false), parse(said))
    }
  }

  @Test fun appsOpenByName() {
    assertEquals(PhoneCommand.OpenApp(PhoneApp.WHATSAPP), parse("abre WhatsApp"))
    assertEquals(PhoneCommand.OpenApp(PhoneApp.WHATSAPP), parse("Abre la app de wasap"))
    assertEquals(PhoneCommand.OpenApp(PhoneApp.WHATSAPP_BUSINESS), parse("abre WhatsApp Business"))
    assertEquals(PhoneCommand.OpenApp(PhoneApp.CAMERA), parse("abre la cámara"))
    assertEquals(PhoneCommand.OpenApp(PhoneApp.CHROME), parse("abre Chrome"))
    assertEquals(PhoneCommand.OpenApp(PhoneApp.SETTINGS), parse("abre ajustes"))
    assertEquals(PhoneCommand.OpenApp(PhoneApp.CLOCK), parse("abre el reloj"))
    assertEquals(PhoneCommand.OpenApp(PhoneApp.CALCULATOR), parse("abre la calculadora"))
    assertEquals(PhoneCommand.OpenApp(PhoneApp.YOUTUBE), parse("abre YouTube"))
    assertEquals(PhoneCommand.OpenApp(PhoneApp.TELEGRAM), parse("abre Telegram"))
    assertEquals(PhoneCommand.OpenApp(PhoneApp.PHONE), parse("abre el marcador"))
    assertEquals(PhoneCommand.OpenApp(PhoneApp.MESSAGES), parse("abre los mensajes"))
  }

  @Test fun batteryTimeAndDate() {
    assertEquals(PhoneCommand.Battery, parse("cuánta batería tengo"))
    assertEquals(PhoneCommand.Battery, parse("¿cómo está la batería?"))
    assertEquals(PhoneCommand.Battery, parse("nivel de batería"))
    assertEquals(PhoneCommand.Battery, parse("la batería se está cargando"))
    assertEquals(PhoneCommand.Clock(time = true, date = false), parse("¿qué hora es?"))
    assertEquals(PhoneCommand.Clock(time = true, date = false), parse("dime la hora"))
    assertEquals(PhoneCommand.Clock(time = false, date = true), parse("¿qué día es hoy?"))
    assertEquals(PhoneCommand.Clock(time = false, date = true), parse("dime la fecha"))
    assertEquals(PhoneCommand.Clock(time = true, date = true), parse("dime la hora y la fecha"))
  }

  @Test fun alarmsAtATimeOrInAWhile() {
    assertEquals(PhoneCommand.Alarm(7, 0), parse("alarma a las 7"))
    assertEquals(PhoneCommand.Alarm(7, 0), parse("ponme una alarma a las 7"))
    assertEquals(PhoneCommand.Alarm(7, 30), parse("pon una alarma a las 7:30"))
    assertEquals(PhoneCommand.Alarm(7, 30), parse("alarma a las siete y media de la mañana"))
    assertEquals(PhoneCommand.Alarm(7, 15), parse("alarma a las 7 y cuarto"))
    assertEquals(PhoneCommand.Alarm(6, 45), parse("alarma a las 7 menos cuarto"))
    assertEquals(PhoneCommand.Alarm(19, 0), parse("alarma a las 7 de la tarde"))
    assertEquals(PhoneCommand.Alarm(21, 0), parse("pon una alarma a las 9 de la noche"))
    assertEquals(PhoneCommand.Alarm(0, 0), parse("alarma a las 12 de la noche"))
    assertEquals(PhoneCommand.Alarm(10, 15), parse("pon una alarma en 10 minutos"))
    assertEquals(PhoneCommand.Alarm(10, 35), parse("alarma en media hora"))
    assertEquals(PhoneCommand.Alarm(11, 5), parse("alarma en una hora"))
    assertNull(parse("alarma"))
    assertNull(parse("alarma a las 25"))
  }

  @Test fun dialerWithANumberOrAName() {
    assertEquals(PhoneCommand.Dial("04141234567", "04141234567"), parse("marca el 04141234567"))
    assertEquals(PhoneCommand.Dial("0414 123 4567", "04141234567"), parse("llama al 0414 123 4567"))
    assertEquals(PhoneCommand.Dial("uno dos tres cuatro", "1234"), parse("marca uno dos tres cuatro"))
    assertEquals(PhoneCommand.Dial("juan", null), parse("llama a Juan"))
    assertEquals(PhoneCommand.Dial("juan perez", null), parse("llamar a Juan Pérez"))
    assertNull(parse("marca 12"))
    assertNull(parse("llama"))
    assertNull(parse("llama a Juan y dile que venga"))
  }

  @Test fun whereAmI() {
    assertEquals(PhoneCommand.WhereAmI, parse("¿dónde estoy?"))
    assertEquals(PhoneCommand.WhereAmI, parse("dime dónde estoy ahora"))
    assertEquals(PhoneCommand.WhereAmI, parse("cuál es mi ubicación"))
  }

  @Test fun sentencesThatAreNotACommandGoToTheAgent() {
    for (said in listOf(
      "abre WhatsApp y dime los mensajes de Juan",
      "prende la linterna y dime la hora",
      "activa el wifi",
      "qué hora es en Japón",
      "abre la nevera",
      "hola",
      "JecAgent",
      "dile a Pino que compre pan",
    )) {
      assertNull("\"$said\" must go to the agent", parse(said))
    }
  }

  @Test fun theRouterDescribesWhatItTook() {
    assertTrue(CommandRouter.describe(parse("prende la linterna")!!).contains("Linterna"))
    assertTrue(CommandRouter.describe(parse("abre WhatsApp")!!).contains("WhatsApp"))
    assertEquals("Alarma a las 7:00", CommandRouter.describe(parse("alarma a las 7")!!))
  }
}
