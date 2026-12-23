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
    assertEquals("Abrir WhatsApp y Linterna: encender", CommandRouter.describe(parse("abre WhatsApp y prende la linterna")!!))
    assertEquals("Temporizador: 5 minutos", CommandRouter.describe(parse("temporizador de 5 minutos")!!))
    assertEquals("Agenda de hoy", CommandRouter.describe(parse("qué tengo hoy")!!))
  }

  @Test fun twoOrThreeCommandsInOneSentence() {
    assertEquals(
      PhoneCommand.Chain(listOf(PhoneCommand.OpenApp(PhoneApp.WHATSAPP), PhoneCommand.Flashlight(true))),
      parse("abre WhatsApp y prende la linterna"),
    )
    assertEquals(
      PhoneCommand.Chain(listOf(PhoneCommand.Tap("enviar"), PhoneCommand.GoBack)),
      parse("toca Enviar y vuelve atrás"),
    )
    assertEquals(
      PhoneCommand.Chain(listOf(PhoneCommand.Flashlight(true), PhoneCommand.Clock(time = true, date = false))),
      parse("prende la linterna y dime la hora"),
    )
    assertEquals(
      PhoneCommand.Chain(listOf(PhoneCommand.Battery, PhoneCommand.GoHome)),
      parse("cuánta batería tengo y luego ve a inicio"),
    )
    assertEquals(
      PhoneCommand.Chain(listOf(PhoneCommand.Timer(300), PhoneCommand.OpenApp(PhoneApp.CHROME), PhoneCommand.ScrollScreen(true))),
      parse("pon un temporizador de 5 minutos y abre Chrome y baja la pantalla"),
    )
    // Un "y" que es parte de un solo comando no parte la frase.
    assertEquals(PhoneCommand.AddNote("comprar pan y leche"), parse("anota comprar pan y leche"))
    assertEquals(PhoneCommand.TypeText("hola y chau"), parse("escribe hola y chau"))
    assertEquals(PhoneCommand.Alarm(7, 15), parse("alarma a las 7 y cuarto"))
    assertNull(parse("abre WhatsApp y dime los mensajes de Juan"))
  }

  @Test fun timerForAMoment() {
    assertEquals(PhoneCommand.Timer(300), parse("pon un temporizador de 5 minutos"))
    assertEquals(PhoneCommand.Timer(300), parse("temporizador de cinco minutos"))
    assertEquals(PhoneCommand.Timer(3600), parse("ponme un temporizador de una hora"))
    assertEquals(PhoneCommand.Timer(1800), parse("temporizador de media hora"))
    assertEquals(PhoneCommand.Timer(90), parse("pon un temporizador de 1 minuto y 30 segundos"))
    assertNull(parse("temporizador"))
    assertNull(parse("pon un temporizador"))
    assertNull(parse("el temporizador de la cocina"))
  }

  @Test fun notificationsOnTheShade() {
    assertEquals(PhoneCommand.ReadNotifications, parse("¿qué notificaciones tengo?"))
    assertEquals(PhoneCommand.ReadNotifications, parse("léeme las notificaciones"))
    assertEquals(PhoneCommand.ReadNotifications, parse("¿quién me escribió?"))
    assertEquals(PhoneCommand.ReadNotifications, parse("dime qué notificaciones tengo"))
    assertEquals(PhoneCommand.ReadNotifications, parse("¿qué me llegó?"))
    assertNull(parse("pon una notificación"))
  }

  @Test fun agendaFromTheCalendar() {
    assertEquals(PhoneCommand.Agenda(0), parse("¿qué tengo hoy?"))
    assertEquals(PhoneCommand.Agenda(0), parse("qué tengo en el calendario"))
    assertEquals(PhoneCommand.Agenda(1), parse("¿qué tengo mañana?"))
    assertEquals(PhoneCommand.Agenda(-1), parse("¿cuál es mi próxima reunión?"))
    assertEquals(PhoneCommand.Agenda(-1), parse("cuándo es mi próxima cita"))
    assertNull(parse("qué tengo"))
  }

  private fun at(hour: Int, minute: Int, day: Int = 20): Long = Calendar.getInstance().apply {
    set(2026, Calendar.DECEMBER, day, hour, minute, 0)
    set(Calendar.MILLISECOND, 0)
  }.timeInMillis

  @Test fun remindersWithTheTextAndWhen() {
    assertEquals(PhoneCommand.Remind("llamar a juan", at(17, 0)), parse("recuérdame a las 5 llamar a Juan"))
    assertEquals(PhoneCommand.Remind("llamar a juan", at(17, 0)), parse("Oye JecAgent, recuérdame que llamar a Juan a las 5"))
    assertEquals(PhoneCommand.Remind("sacar la basura", at(10, 25)), parse("recuérdame en 20 minutos sacar la basura"))
    assertEquals(PhoneCommand.Remind("sacar la basura", at(10, 35)), parse("recuérdame en media hora sacar la basura"))
    assertEquals(PhoneCommand.Remind("pagar el internet", at(21, 0)), parse("recuérdame a las 9 de la noche pagar el internet"))
    assertEquals(PhoneCommand.Remind("pagar el internet", at(19, 30)), parse("recuérdame a las 7 y media de la tarde pagar el internet"))
    assertEquals(PhoneCommand.Remind("llamar al cliente", at(9, 0, day = 21)), parse("recuérdame mañana a las 9 llamar al cliente"))
    assertEquals(PhoneCommand.Remind("llamar al cliente", at(8, 0, day = 21)), parse("recuérdame a las 8 de la mañana llamar al cliente"))
    assertNull(parse("recuérdame a las 5"))
    assertNull(parse("recuérdame"))
  }

  @Test fun notes() {
    assertEquals(PhoneCommand.AddNote("el cliente paga el viernes"), parse("anota que el cliente paga el viernes"))
    assertEquals(PhoneCommand.AddNote("llamar al proveedor"), parse("toma nota: llamar al proveedor"))
    assertEquals(PhoneCommand.AddNote("pasear al perro"), parse("toma nota de pasear al perro"))
    assertEquals(PhoneCommand.AddNote("comprar cable tipo c"), parse("agrega a mis notas comprar cable tipo C"))
    assertEquals(PhoneCommand.ReadNotes, parse("léeme las notas"))
    assertEquals(PhoneCommand.ReadNotes, parse("¿qué notas tengo?"))
    assertEquals(PhoneCommand.DeleteLastNote, parse("borra la última nota"))
  }

  @Test fun screenCommands() {
    assertEquals(PhoneCommand.ReadScreen, parse("¿qué hay en la pantalla?"))
    assertEquals(PhoneCommand.ReadScreen, parse("léeme la pantalla"))
    assertEquals(PhoneCommand.Tap("enviar"), parse("toca Enviar"))
    assertEquals(PhoneCommand.Tap("aceptar"), parse("haz clic en Aceptar"))
    assertEquals(PhoneCommand.Tap("buscador"), parse("presiona el buscador"))
    assertEquals(PhoneCommand.TypeText("hola mundo"), parse("escribe hola mundo"))
    assertEquals(PhoneCommand.ScrollScreen(true), parse("baja la pantalla"))
    assertEquals(PhoneCommand.ScrollScreen(false), parse("desliza hacia arriba"))
    assertEquals(PhoneCommand.GoBack, parse("vuelve atrás"))
    assertEquals(PhoneCommand.GoHome, parse("ve a inicio"))
    assertNull(parse("escribe a Pino que revise los mensajes"))
    assertNull(parse("toca"))
  }

  @Test fun filesInTheChosenFolder() {
    assertEquals(PhoneCommand.ListFiles, parse("¿qué archivos tengo?"))
    assertEquals(PhoneCommand.ReadFile("clientes"), parse("lee el archivo clientes"))
    assertEquals(PhoneCommand.ReadFile("notas de hoy"), parse("léeme el archivo notas de hoy"))
    assertEquals(PhoneCommand.SaveFile("notas", "hola mundo"), parse("crea el archivo notas con hola mundo"))
    assertEquals(PhoneCommand.SaveFile("pendientes", "llamar a juan"), parse("guarda el archivo pendientes con llamar a Juan"))
    assertNull(parse("crea un archivo con el texto hola"))
  }

  @Test fun volumeAndRinger() {
    assertEquals(PhoneCommand.Volume(1, null), parse("sube el volumen"))
    assertEquals(PhoneCommand.Volume(1, null), parse("JecAgent, sube el volumen de la música"))
    assertEquals(PhoneCommand.Volume(-1, null), parse("baja el volumen"))
    assertEquals(PhoneCommand.Volume(-1, null), parse("bájale el volumen"))
    assertEquals(PhoneCommand.Volume(0, 50), parse("volumen al 50"))
    assertEquals(PhoneCommand.Volume(0, 30), parse("pon el volumen al 30 por ciento"))
    assertEquals(PhoneCommand.Volume(0, 100), parse("volumen al máximo"))
    assertEquals(PhoneCommand.Volume(0, 0), parse("volumen al mínimo"))
    assertEquals(PhoneCommand.Volume(0, 50), parse("pon el volumen a la mitad"))
    assertEquals(PhoneCommand.Ringer(0), parse("silencia el teléfono"))
    assertEquals(PhoneCommand.Ringer(0), parse("modo silencio"))
    assertEquals(PhoneCommand.Ringer(0), parse("pon el teléfono en silencio"))
    assertEquals(PhoneCommand.Ringer(1), parse("modo vibrador"))
    assertEquals(PhoneCommand.Ringer(2), parse("quita el silencio"))
    assertNull(parse("sube el techo"))
    assertNull(parse("el volumen de la música está alto"))
  }

  @Test fun airplaneMode() {
    assertEquals(PhoneCommand.Airplane(true), parse("activa el modo avión"))
    assertEquals(PhoneCommand.Airplane(true), parse("prende el modo avión"))
    assertEquals(PhoneCommand.Airplane(false), parse("quita el modo avión"))
    assertEquals(PhoneCommand.Airplane(false), parse("desactiva el modo avión"))
    assertEquals(PhoneCommand.Airplane(null), parse("modo avión"))
    assertEquals(PhoneCommand.Airplane(null), parse("cambia el modo avión"))
    assertNull(parse("el avión de la foto"))
  }

  @Test fun notificationSummaries() {
    assertEquals(PhoneCommand.NotifSummary(true, 5), parse("avísame de las notificaciones"))
    assertEquals(PhoneCommand.NotifSummary(true, 5), parse("avísame de las notificaciones nuevas"))
    assertEquals(PhoneCommand.NotifSummary(true, 15), parse("avísame de las notificaciones cada 15 minutos"))
    assertEquals(PhoneCommand.NotifSummary(true, 30), parse("avísame cuando lleguen notificaciones cada media hora"))
    assertEquals(PhoneCommand.NotifSummary(true, 60), parse("avísame de las notificaciones cada hora"))
    assertEquals(PhoneCommand.NotifSummary(true, 5), parse("activa el resumen de notificaciones"))
    assertEquals(PhoneCommand.NotifSummary(false, null), parse("apaga el aviso de notificaciones"))
    assertEquals(PhoneCommand.NotifSummary(false, null), parse("no me avises de las notificaciones"))
    assertNull(parse("pon una notificación"))
  }

  // Lo que Jose dice por voz cuando quiere escribir en WhatsApp: el encargo entero va al modo agente (varios pasos)
  // y "busca a mamá en WhatsApp" solo abre la conversación adentro de la app, sin escribir.
  @Test fun chatRequestsInPlainSpeech() {
    assertTrue(parse("abre whatsapp business y busca a mama y escribele hola mama") is PhoneCommand.AgentTask)
    assertTrue((parse("abre whatsapp business y busca a mama y escribele hola mama") as PhoneCommand.AgentTask).objective.contains("escribele"))
    assertTrue(parse("escribele a mama que ya voy") is PhoneCommand.AgentTask)
    assertTrue(parse("dile a mama que voy en camino") is PhoneCommand.AgentTask)
    assertTrue(parse("manda un mensaje a mama por whatsapp") is PhoneCommand.AgentTask)
    assertTrue(parse("abre whatsapp y escribele a mama hola") is PhoneCommand.AgentTask)
    assertEquals(PhoneCommand.SearchChat("mama", PhoneApp.WHATSAPP_BUSINESS), parse("en whatsapp business busca a mama"))
    assertEquals(PhoneCommand.SearchChat("mama", PhoneApp.WHATSAPP_BUSINESS), parse("abre whatsapp business y busca a mama"))
    assertEquals(PhoneCommand.SearchChat("mama", PhoneApp.WHATSAPP), parse("abre whatsapp y busca a mama"))
    assertEquals(PhoneCommand.SearchChat("mama", null), parse("busca en el chat a mama"))
    assertEquals(PhoneCommand.Dial("mama", null), parse("busca a mama"))
    assertEquals(PhoneCommand.Dial("mama", null), parse("llama a mama"))
    assertEquals(PhoneCommand.TypeText("hola mundo"), parse("escribe hola mundo"))
    assertEquals(PhoneCommand.ReadChat, parse("lee el whatsapp"))
    assertNull(parse("abre contactos y busca a mama")?.let { if (it is PhoneCommand.SearchChat) it else null })
  }

  @Test fun readAndReplyInTheOpenChat() {
    assertEquals(PhoneCommand.ReadChat, parse("lee el whatsapp"))
    assertEquals(PhoneCommand.ReadChat, parse("léeme el chat"))
    assertEquals(PhoneCommand.ReadChat, parse("¿qué dice el chat?"))
    assertEquals(PhoneCommand.ReadChat, parse("léeme el último mensaje"))
    assertEquals(PhoneCommand.ReplyChat("manana te pago"), parse("responde que mañana te pago"))
    assertEquals(PhoneCommand.ReplyChat("ya voy"), parse("contesta ya voy"))
    assertEquals(PhoneCommand.ReplyChat("listo ya voy"), parse("JecAgent, respóndele que listo, ya voy"))
    assertNull(parse("responde"))
    assertNull(parse("responde que"))
    // Se encadena con otros comandos.
    assertEquals(
      PhoneCommand.Chain(listOf(PhoneCommand.OpenApp(PhoneApp.WHATSAPP), PhoneCommand.ReadChat)),
      parse("abre WhatsApp y lee el chat"),
    )
    // El texto libre no se parte en el "y".
    assertEquals(PhoneCommand.ReplyChat("si y manana paso"), parse("responde que sí y mañana paso"))
  }

  @Test fun appNameAloneOpensIt() {
    assertEquals(PhoneCommand.OpenApp(PhoneApp.WHATSAPP), parse("whatsapp"))
    assertEquals(PhoneCommand.OpenApp(PhoneApp.WHATSAPP), parse("Wasap"))
    assertEquals(PhoneCommand.OpenApp(PhoneApp.CALCULATOR), parse("la calculadora"))
    assertEquals(PhoneCommand.OpenApp(PhoneApp.CAMERA), parse("cámara"))
    // Una frase larga que solo menciona la app no se toma como comando.
    assertNull(parse("hoy voy a revisar whatsapp con calma"))
  }

  @Test fun contactLookupByName() {
    assertEquals(PhoneCommand.Dial("mama", null), parse("búscame en los contactos a mamá"))
    // Tal como lo oye el modelo offline, con "busca me" separado y "contacto" en singular.
    assertEquals(PhoneCommand.Dial("mama", null), parse("busca me en el los contacto a mama"))
    assertEquals(PhoneCommand.Dial("juan perez", null), parse("busca a Juan Pérez en los contactos"))
    assertEquals(PhoneCommand.OpenApp(PhoneApp.CONTACTS), parse("abre los contactos"))
    assertNull(parse("mis contactos tienen muchos números"))
  }

  @Test fun politePhrasingsStillWork() {
    assertEquals(PhoneCommand.Flashlight(true), parse("puedes encender la linterna"))
    assertEquals(PhoneCommand.Flashlight(true), parse("me puedes prender la linterna"))
    assertEquals(PhoneCommand.Flashlight(false), parse("puedes apagar la linterna por favor"))
    assertEquals(PhoneCommand.OpenApp(PhoneApp.WHATSAPP), parse("me puedes abrir whatsapp"))
    assertEquals(PhoneCommand.Dial("jesus", null), parse("puedes llamar a jesus"))
    assertEquals(PhoneCommand.Dial("mama", null), parse("quiero que llames a mama"))
  }

  @Test fun dialAsHeardByGoogle() {
    assertEquals(PhoneCommand.Dial("jesus", null), parse("llame a jesus"))
    assertEquals(PhoneCommand.Dial("mama", null), parse("llama a mama"))
  }

  @Test fun contactNameWithoutTheWordContacts() {
    assertEquals(PhoneCommand.Dial("mama", null), parse("busca a mama"))
    assertEquals(PhoneCommand.Dial("mama", null), parse("buscame a mama"))
    assertEquals(PhoneCommand.Dial("mama", null), parse("el numero de mama"))
    assertEquals(
      PhoneCommand.Chain(listOf(PhoneCommand.OpenApp(PhoneApp.CONTACTS), PhoneCommand.Dial("mama", null))),
      parse("abre contactos y busca a mama"),
    )
    // Lo que no es un contacto sigue yendo al modelo.
    assertEquals(PhoneCommand.SearchChat("jesus", null), parse("busca el chat de jesus"))
    assertNull(parse("dime un chiste"))
  }

  @Test fun closeAppGoesHome() {
    assertEquals(PhoneCommand.GoHome, parse("cierra whatsapp"))
    assertEquals(PhoneCommand.GoHome, parse("cierra la app"))
    assertEquals(PhoneCommand.GoHome, parse("ve al home"))
    assertEquals(PhoneCommand.GoHome, parse("vuelve al inicio"))
  }

  @Test fun takeAPhotoOpensTheCamera() {
    assertEquals(PhoneCommand.OpenApp(PhoneApp.CAMERA), parse("toma una foto"))
    assertEquals(PhoneCommand.OpenApp(PhoneApp.CAMERA), parse("saca una foto"))
  }
}
