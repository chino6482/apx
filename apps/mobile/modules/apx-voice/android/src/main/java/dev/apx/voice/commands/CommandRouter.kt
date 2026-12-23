package dev.apx.voice.commands

import dev.apx.voice.JecWake
import java.util.Calendar
import java.util.Locale

/** A phone's own app the router can open, with the packages it may have on Android. */
enum class PhoneApp(val label: String, val article: String, val aliases: List<String>, val packages: List<String>) {
  WHATSAPP_BUSINESS(
    "WhatsApp Business", "",
    listOf("whatsapp business", "whatsappbusiness", "whatsapp busines", "business", "wasap business", "guasap business"),
    listOf("com.whatsapp.w4b"),
  ),
  WHATSAPP(
    "WhatsApp", "",
    listOf("whatsapp", "wasap", "guasap", "watsap", "whatsap", "whats", "wasab"),
    listOf("com.whatsapp"),
  ),
  CAMERA(
    "Cámara", "la ",
    listOf("camara de fotos", "camara", "camera"),
    listOf("com.sec.android.app.camera", "com.android.camera2", "com.google.android.GoogleCamera"),
  ),
  CHROME(
    "Chrome", "",
    listOf("google chrome", "chrome", "navegador"),
    listOf("com.android.chrome"),
  ),
  SETTINGS(
    "Ajustes", "los ",
    listOf("ajustes del telefono", "ajustes", "configuracion", "opciones", "settings"),
    listOf("com.android.settings"),
  ),
  PHONE(
    "Teléfono", "el ",
    listOf("marcador", "telefono", "llamadas", "dialer"),
    listOf("com.samsung.android.dialer", "com.android.dialer"),
  ),
  MESSAGES(
    "Mensajes", "los ",
    listOf("mensajes", "sms", "mensajeria"),
    listOf("com.samsung.android.messaging", "com.google.android.apps.messaging", "com.android.mms"),
  ),
  CLOCK(
    "Reloj", "el ",
    listOf("reloj", "alarmas", "alarma", "despertador"),
    listOf("com.sec.android.app.clockpackage", "com.google.android.deskclock", "com.android.deskclock"),
  ),
  CALCULATOR(
    "Calculadora", "la ",
    listOf("calculadora", "calc"),
    listOf("com.sec.android.app.popupcalculator", "com.google.android.calculator"),
  ),
  GALLERY(
    "Galería", "la ",
    listOf("galeria de fotos", "galeria", "imagenes", "photos"),
    listOf("com.sec.android.gallery3d", "com.google.android.apps.photos"),
  ),
  CONTACTS(
    "Contactos", "los ",
    listOf("contactos", "agenda"),
    listOf("com.samsung.android.app.contacts", "com.android.contacts"),
  ),
  YOUTUBE(
    "YouTube", "",
    listOf("youtube", "you tube"),
    listOf("com.google.android.youtube"),
  ),
  MAPS(
    "Mapas", "",
    listOf("google maps", "mapas", "mapa", "maps"),
    listOf("com.google.android.apps.maps"),
  ),
  TELEGRAM(
    "Telegram", "",
    listOf("telegram"),
    listOf("org.telegram.messenger"),
  ),
}

/** A command the phone understands by itself, without the computer. Parsing only: nothing here touches Android. */
sealed class PhoneCommand {
  data class Flashlight(val on: Boolean) : PhoneCommand()
  data class OpenApp(val app: PhoneApp) : PhoneCommand()
  object Battery : PhoneCommand()
  data class Clock(val time: Boolean, val date: Boolean) : PhoneCommand()
  data class Dial(val who: String, val number: String?) : PhoneCommand()
  data class Alarm(val hour: Int, val minute: Int) : PhoneCommand()
  object WhereAmI : PhoneCommand()
  /** "recuérdame a las 5 llamar a Juan": the text and when it has to sound (ms since epoch). */
  data class Remind(val text: String, val at: Long) : PhoneCommand()
  data class AddNote(val text: String) : PhoneCommand()
  object ReadNotes : PhoneCommand()
  object DeleteLastNote : PhoneCommand()
  object ReadScreen : PhoneCommand()
  data class Tap(val target: String) : PhoneCommand()
  data class TypeText(val text: String) : PhoneCommand()
  data class ScrollScreen(val down: Boolean) : PhoneCommand()
  object GoBack : PhoneCommand()
  object GoHome : PhoneCommand()
  object ListFiles : PhoneCommand()
  data class ReadFile(val name: String) : PhoneCommand()
  data class SaveFile(val name: String, val text: String) : PhoneCommand()
  /** "pon un temporizador de 5 minutos": a countdown the phone's own clock app runs. */
  data class Timer(val seconds: Int) : PhoneCommand()
  object ReadNotifications : PhoneCommand()
  /** "qué tengo hoy" (0), "qué tengo mañana" (1), "cuál es mi próxima reunión" (-1). */
  data class Agenda(val day: Int) : PhoneCommand()
  /** Two or three commands said in one sentence ("abre WhatsApp y prende la linterna"), run one after the other. */
  data class Chain(val parts: List<PhoneCommand>) : PhoneCommand()
  /** Mirar la pantalla con los ojos del modelo: "¿qué ves?", "mira la pantalla" (question null = describir). */
  data class Vision(val question: String?) : PhoneCommand()
  /** Tocar en un punto de la pantalla, en píxeles: "toca en 500 800". */
  data class TapAt(val x: Int, val y: Int) : PhoneCommand()
  /** Un encargo de varios pasos para el modo agente: "modo agente, abre WhatsApp y escríbele a mamá". */
  data class AgentTask(val objective: String) : PhoneCommand()
  /** "busca a mamá en WhatsApp": abre el buscador de la app de chat y entra a la conversación. */
  data class SearchChat(val who: String, val app: PhoneApp?) : PhoneCommand()
  /** "sube el volumen" (+1), "baja el volumen" (-1) o "volumen al 50" (direction 0, level 0..100). */
  data class Volume(val direction: Int, val level: Int?) : PhoneCommand()
  /** "silencia el teléfono" (0), "modo vibrador" (1), "quita el silencio" (2): like AudioManager's ringer modes. */
  data class Ringer(val mode: Int) : PhoneCommand()
  /** "activa el modo avión" (true), "quita el modo avión" (false), "modo avión" a secas (null: lo cambia). */
  data class Airplane(val on: Boolean?) : PhoneCommand()
  /** "avísame de las notificaciones cada 15 minutos" (on) o "apaga el aviso de notificaciones" (off). */
  data class NotifSummary(val on: Boolean, val everyMin: Int?) : PhoneCommand()
  /** "lee el WhatsApp": lo que se ve en la conversación abierta, sin tocar nada. */
  object ReadChat : PhoneCommand()
  /** "responde que mañana te pago": escribe el mensaje en el chat abierto y toca Enviar. */
  data class ReplyChat(val text: String) : PhoneCommand()
}

/**
 * Reads a dictated (or typed) sentence and says whether it is a phone command: the safe ones only — torch, opening
 * apps, battery, time and date, the dialer with a number, the alarm clock and where you are. Nothing is sent, deleted,
 * paid or called by itself. The sentence must be the whole command ("abre WhatsApp y dime…" goes to the agent).
 * Spanish only for now; the examples the screen shows are the phrases this reads.
 */
object CommandRouter {
  private val WAKE_CALLS = setOf("ok", "oka", "okey", "okay", "oye", "hola", "hey", "ey")
  private val FILLER = setOf("por", "favor", "gracias", "porfa", "ya", "ahora")

  private val OPENERS = setOf("abre", "abres", "abras", "abrir", "abreme", "abrime", "abrirme", "lanza", "lanzar", "inicia", "iniciar", "entra")
  private val OPEN_STOP = setOf("la", "el", "los", "las", "un", "una", "app", "aplicacion", "de", "del", "mi", "en", "a")
  private val LIGHT = setOf("linterna", "flash", "flashlight")
  private val LIGHT_NOISE = setOf("la", "el", "mi", "tu", "del", "de", "telefono", "celular", "movil", "por")
  private val LIGHT_ON = setOf(
    "prende", "prendas", "prendeme", "prendele", "prender", "prendela", "prendelo", "enciende", "enciendas", "encender",
    "enciendela", "enciendelo", "activa", "activar", "activela", "alumbra", "alumbrame", "ilumina", "iluminame", "on",
  )
  private val LIGHT_OFF = setOf(
    "apaga", "apagues", "apagala", "apagalo", "apagar", "desactiva", "desactivar", "desactivela", "quita", "quitar",
    "quitala", "saca", "sacar", "off",
  )
  private val ALONE_LIGHT = setOf("alumbra", "alumbrame", "ilumina", "iluminame")

  private val BATTERY = setOf("bateria", "battery", "pila")
  private val BATTERY_NOISE = setOf(
    "la", "el", "mi", "tu", "cuanta", "cuanto", "como", "esta", "estan", "tienes", "tiene", "nivel", "porcentaje",
    "de", "del", "carga", "cargando", "cargada", "llena", "hay", "queda", "tengo", "me", "dime", "sabes", "cual",
    "es", "un", "una", "y", "se", "si", "telefono", "celular", "bateria", "battery", "pila",
  )

  private val WHEN_WORDS = setOf(
    "que", "hora", "horas", "dia", "dias", "fecha", "es", "son", "hoy", "dime", "decime", "me", "dices", "decis",
    "sabes", "la", "cual", "tienes", "tiene", "estamos", "de", "del", "en", "y", "ahora", "mes", "ano", "el",
  )

  private val ALARM_WORDS = setOf(
    "pon", "ponme", "poner", "crea", "crear", "agrega", "agregar", "programa", "programar", "fija", "fijar",
    "despierta", "despiertame", "despertarme", "alarma", "alarmas", "despertador", "a", "la", "las", "para",
    "el", "en", "de", "del", "y", "media", "cuarto", "menos", "manana", "tarde", "noche", "madrugada", "un", "una",
    "minuto", "minutos", "hora", "horas", "hoy", "proxima", "siguiente", "punto", "am", "pm",
  )

  private val DIAL_WORDS = setOf("llama", "llame", "llamen", "llames", "llamar", "llamale", "llamalo", "marca", "marcar", "marque", "marcame", "disca", "discar")
  private val DIAL_STOP = setOf("a", "al", "el", "la", "numero", "telefono", "celular", "movil", "de", "del", "senor", "senora")
  private val DIAL_BREAK = setOf("y", "que", "dile", "diles", "para", "porque", "cuando", "si")
  private val DIGIT_WORDS = mapOf(
    "cero" to "0", "uno" to "1", "un" to "1", "dos" to "2", "tres" to "3", "cuatro" to "4",
    "cinco" to "5", "seis" to "6", "siete" to "7", "ocho" to "8", "nueve" to "9",
  )
  private val NUMBER_WORDS = mapOf(
    "cero" to 0, "uno" to 1, "un" to 1, "una" to 1, "dos" to 2, "tres" to 3, "cuatro" to 4, "cinco" to 5, "seis" to 6,
    "siete" to 7, "ocho" to 8, "nueve" to 9, "diez" to 10, "once" to 11, "doce" to 12, "trece" to 13, "catorce" to 14,
    "quince" to 15, "dieciseis" to 16, "diecisiete" to 17, "dieciocho" to 18, "diecinueve" to 19, "veinte" to 20,
    "veintiuno" to 21, "veintiun" to 21, "veintiuna" to 21, "veintidos" to 22, "veintitres" to 23, "veinticuatro" to 24,
    "veinticinco" to 25, "veintiseis" to 26, "veintisiete" to 27, "veintiocho" to 28, "veintinueve" to 29, "treinta" to 30,
  )
  private val WHERE = listOf(
    "donde estoy", "en donde estoy", "donde me encuentro", "ubicame", "mi ubicacion", "cual es mi ubicacion",
    "cual es mi posicion", "dime mi ubicacion", "dame mi ubicacion", "donde estoy ubicado", "donde estoy ubicada",
    "dime donde estoy", "decime donde estoy", "me dices donde estoy", "me decis donde estoy",
  )

  /** The sentence without the wake words ("JecAgent, …") and "por favor" around it, lower case and unaccented. */
  fun clean(text: String): String {
    val words = JecWake.plain(text).split(" ").filter { it.isNotEmpty() }.toMutableList()
    var wake = true
    while (wake && words.isNotEmpty()) {
      wake = false
      when {
        words[0] == "jecagent" -> {
          words.removeAt(0)
          wake = true
        }
        words.size >= 2 && words[0] == "jec" && words[1] == "agent" -> {
          words.removeAt(0)
          words.removeAt(0)
          wake = true
        }
        words.size >= 2 && words[0] in WAKE_CALLS && words[1] == "jecagent" -> {
          words.removeAt(0)
          words.removeAt(0)
          wake = true
        }
        words.size >= 3 && words[0] in WAKE_CALLS && words[1] == "jec" && words[2] == "agent" -> {
          words.removeAt(0)
          words.removeAt(0)
          words.removeAt(0)
          wake = true
        }
      }
    }
    if (words.size >= 2 && words[0] == "por" && words[1] == "favor") {
      words.removeAt(0)
      words.removeAt(0)
    }
    while (words.isNotEmpty() && words.last() in FILLER) words.removeAt(words.size - 1)
    return words.joinToString(" ")
  }

  /** The command in the sentence, or null when it is not one (it then goes to the agent as always). */
  fun parse(text: String, now: Calendar = Calendar.getInstance()): PhoneCommand? {
    val words = clean(text).split(" ").filter { it.isNotEmpty() }
    if (words.isEmpty()) return null
    // Lo que se pide por voz para escribir o buscar en WhatsApp ("abre WhatsApp y busca a mamá") es un encargo
    // del modo agente, no una cadena de comandos sueltos.
    chatTask(words)?.let { return it }
    return parseChain(words, now, 2)
  }

  /** Exactly one command, with no chaining: "abre WhatsApp", "prende la linterna". */
  private fun parseOne(words: List<String>, now: Calendar): PhoneCommand? {
    if (words.isEmpty()) return null
    val w = stripPolite(words)
    val s = w.joinToString(" ")
    return vision(w) ?: agentTask(w) ?: tapAt(w) ?: flashlight(w) ?: openApp(w) ?: battery(w) ?: clock(w, s) ?: timer(w)
      ?: alarm(w, now) ?: remind(w, now) ?: noteCmd(w) ?: photo(w) ?: screen(w) ?: dial(w) ?: where(s)
      ?: notifications(s) ?: notifSummary(w) ?: volume(w) ?: ringer(s) ?: airplane(w) ?: chat(w)
      ?: agenda(s) ?: files(w) ?: contacts(w) ?: closeApp(w) ?: bareApp(w)
  }

  private val POLITE_LEAD = setOf("puedes", "puede", "podrias", "podria", "quiero", "necesito", "deseo", "ayudame")
  private val ME_VERBS = setOf("abres", "abras", "abrir", "prendes", "prendas", "enciendes", "enciendas", "llamas", "buscas", "pones", "dices")
  private val FAVOR_LEAD = listOf(
    listOf("hazme", "el", "favor", "de"), listOf("hazme", "el", "favor"), listOf("haz", "el", "favor", "de"),
    listOf("haz", "el", "favor"), listOf("por", "favor"),
  )

  /** "puedes encender la linterna" → "encender la linterna"; "me puedes abrir whatsapp" → "abrir whatsapp". */
  private fun stripPolite(words: List<String>): List<String> {
    var w = words
    var changed = true
    while (changed && w.isNotEmpty()) {
      changed = false
      val favor = FAVOR_LEAD.firstOrNull { f -> w.size > f.size && w.subList(0, f.size) == f }
      when {
        favor != null -> {
          w = w.drop(favor.size)
          changed = true
        }
        w.size >= 2 && w[0] == "me" && w[1] in POLITE_LEAD -> {
          w = w.drop(2)
          changed = true
        }
        w.size >= 2 && w[0] == "me" && w[1] in ME_VERBS -> {
          w = w.drop(1)
          changed = true
        }
        w.size >= 2 && w[0] in POLITE_LEAD && w[1] == "que" -> {
          w = w.drop(2)
          changed = true
        }
        w.size >= 2 && w[0] in POLITE_LEAD -> {
          w = w.drop(1)
          changed = true
        }
      }
    }
    return w
  }

  private val PHOTO = setOf(
    "toma una foto", "toma foto", "saca una foto", "saca foto", "haz una foto", "hazme una foto", "toma la foto",
    "saca la foto", "abre la camara para una foto", "toma una foto con la camara",
  )

  /** "toma una foto": abre la cámara; el disparador lo toca Jose (el teléfono no toca la cámara solo). */
  private fun photo(words: List<String>): PhoneCommand? =
    if (words.joinToString(" ") in PHOTO) PhoneCommand.OpenApp(PhoneApp.CAMERA) else null

  private val CLOSE_VERBS = setOf("cierra", "cerrar", "cierrame", "cierra", "sal", "salir", "salte", "sali")

  /** "cierra whatsapp", "cierra la app", "sal de esto": vuelve al inicio (botón Inicio), que no mata nada. */
  private fun closeApp(words: List<String>): PhoneCommand? {
    if (words.firstOrNull() !in CLOSE_VERBS) return null
    val rest = words.drop(1).filter { it !in OPEN_STOP }.joinToString(" ")
    if (rest.isEmpty() || rest in setOf("esto", "esta app", "la app", "app", "aplicacion", "lo")) return PhoneCommand.GoHome
    return if (PhoneApp.values().any { app -> app.aliases.any { it == rest } }) PhoneCommand.GoHome else null
  }

  private val JOINERS = setOf("y", "luego", "despues", "enseguida", "tambien")

  /**
   * One command, or up to three in the same sentence ("abre WhatsApp y prende la linterna", "baja y toca Aceptar").
   * It is only cut at " y " / " luego " / " despues " when what comes before is a whole command by itself; otherwise
   * the sentence goes on to the agent ("abre WhatsApp y dime los mensajes de Juan"). splits = how many cuts are left.
   */
  private fun parseChain(words: List<String>, now: Calendar, splits: Int): PhoneCommand? {
    val one = parseOne(words, now)
    // Si toda la frase ya es un comando completo ("dime la hora y la fecha", "alarma a las 7 y cuarto"), se queda
    // entera. Los que toman texto libre ("toca …", "escribe …", "anota …", "recuérdame …") se parten si ambos lados
    // son comandos por sí solos: "toca Enviar y baja" es tocar y bajar; "anota comprar pan y leche" es una sola nota.
    if (one != null && !freeText(one)) return one
    if (splits > 0) {
      for (i in 1 until words.size - 1) {
        if (words[i] !in JOINERS) continue
        var start = i + 1
        if (words[i] == "y" && words.getOrNull(start) in setOf("luego", "despues", "tambien", "enseguida")) start++
        val first = parseOne(words.subList(0, i), now) ?: continue
        val rest = parseChain(words.subList(start, words.size), now, splits - 1) ?: continue
        return PhoneCommand.Chain(listOf(first) + if (rest is PhoneCommand.Chain) rest.parts else listOf(rest))
      }
    }
    return one
  }

  private fun freeText(c: PhoneCommand): Boolean = when (c) {
    is PhoneCommand.Tap, is PhoneCommand.TypeText, is PhoneCommand.AddNote, is PhoneCommand.Remind,
    is PhoneCommand.SaveFile, is PhoneCommand.ReplyChat -> true
    else -> false
  }

  /** A length of time as it is said: "5 minutos", "1 hora y 30 minutos". */
  fun durationText(seconds: Int): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    val parts = listOfNotNull(
      if (h > 0) if (h == 1) "1 hora" else "$h horas" else null,
      if (m > 0) if (m == 1) "1 minuto" else "$m minutos" else null,
      if (s > 0) if (s == 1) "1 segundo" else "$s segundos" else null,
    )
    return parts.joinToString(" ")
  }

  /** How the phone describes the command it took, for the log and the try-out box. */
  fun describe(c: PhoneCommand): String = when (c) {
    is PhoneCommand.Flashlight -> if (c.on) "Linterna: encender" else "Linterna: apagar"
    is PhoneCommand.OpenApp -> "Abrir ${c.app.label}"
    PhoneCommand.Battery -> "Estado de la batería"
    is PhoneCommand.Clock -> when {
      c.time && c.date -> "Hora y fecha"
      c.date -> "Fecha"
      else -> "Hora"
    }
    is PhoneCommand.Dial -> "Marcador: ${c.number ?: c.who}"
    is PhoneCommand.Alarm -> String.format(Locale.US, "Alarma a las %d:%02d", c.hour, c.minute)
    PhoneCommand.WhereAmI -> "Ubicación"
    is PhoneCommand.Remind -> "Recordatorio: ${c.text}"
    is PhoneCommand.AddNote -> "Nota: ${c.text}"
    PhoneCommand.ReadNotes -> "Leer las notas"
    PhoneCommand.DeleteLastNote -> "Borrar la última nota"
    PhoneCommand.ReadScreen -> "Leer la pantalla"
    is PhoneCommand.Tap -> "Tocar: ${c.target}"
    is PhoneCommand.TypeText -> "Escribir: ${c.text}"
    is PhoneCommand.ScrollScreen -> if (c.down) "Bajar la pantalla" else "Subir la pantalla"
    PhoneCommand.GoBack -> "Atrás"
    PhoneCommand.GoHome -> "Inicio"
    PhoneCommand.ListFiles -> "Listar archivos"
    is PhoneCommand.ReadFile -> "Leer el archivo ${c.name}"
    is PhoneCommand.SaveFile -> "Guardar el archivo ${c.name}"
    is PhoneCommand.Timer -> "Temporizador: ${durationText(c.seconds)}"
    PhoneCommand.ReadNotifications -> "Leer las notificaciones"
    is PhoneCommand.Agenda -> when (c.day) {
      1 -> "Agenda de mañana"
      -1 -> "Próximo evento"
      else -> "Agenda de hoy"
    }
    is PhoneCommand.Chain -> c.parts.joinToString(" y ") { describe(it) }
    is PhoneCommand.Volume -> when {
      c.level != null -> "Volumen al ${c.level}%"
      c.direction > 0 -> "Subir el volumen"
      else -> "Bajar el volumen"
    }
    is PhoneCommand.Ringer -> when (c.mode) {
      0 -> "Silenciar el teléfono"
      1 -> "Modo vibrador"
      else -> "Activar el sonido"
    }
    is PhoneCommand.Airplane -> when (c.on) {
      true -> "Modo avión: activar"
      false -> "Modo avión: desactivar"
      null -> "Modo avión: cambiar"
    }
    is PhoneCommand.NotifSummary ->
      if (c.on) "Aviso de notificaciones cada ${c.everyMin ?: 5} minutos" else "Apagar el aviso de notificaciones"
    PhoneCommand.ReadChat -> "Leer el chat en pantalla"
    is PhoneCommand.Vision -> "Mirar la pantalla"
    is PhoneCommand.TapAt -> "Tocar en ${c.x}, ${c.y}"
    is PhoneCommand.AgentTask -> "Tarea: ${c.objective}"
    is PhoneCommand.SearchChat -> "Buscar chat: ${c.who}"
    is PhoneCommand.ReplyChat -> "Responder en el chat: ${c.text}"
  }

  private fun number(word: String): Int? = word.toIntOrNull() ?: NUMBER_WORDS[word]

  private fun flashlight(words: List<String>): PhoneCommand? {
    // The torch is named ("linterna", "flash") with a verb saying on or off, and nothing else in the sentence:
    // "activa el wifi" alone proves nothing.
    if (words.any { it in LIGHT }) {
      val extra = words.filter { it !in LIGHT && it !in LIGHT_NOISE && it !in LIGHT_ON && it !in LIGHT_OFF }
      if (extra.isNotEmpty()) return null
      if (words.any { it in LIGHT_OFF }) return PhoneCommand.Flashlight(false)
      if (words.any { it in LIGHT_ON }) return PhoneCommand.Flashlight(true)
      return null
    }
    // "alumbra" / "ilumina" with nothing else after it: the torch.
    if (words.size <= 2 && words[0] in ALONE_LIGHT) return PhoneCommand.Flashlight(true)
    return null
  }

  private fun openApp(words: List<String>): PhoneCommand? {
    if (words[0] !in OPENERS) return null
    val target = words.drop(1).filter { it !in OPEN_STOP }.joinToString(" ")
    if (target.isEmpty()) return null
    return PhoneApp.values().firstOrNull { app -> app.aliases.any { it == target } }?.let { PhoneCommand.OpenApp(it) }
  }

  /**
   * El nombre de la app a secas, sin "abre": "whatsapp", "la calculadora", "wasap". Hasta tres palabras. Las palabras
   * que ya son parte de otros comandos ("alarma", "teléfono", "agenda") no abren nada solas.
   */
  private fun bareApp(words: List<String>): PhoneCommand? {
    if (words.size > 3) return null
    val target = words.filter { it !in OPEN_STOP }.joinToString(" ")
    if (target.isEmpty() || target in BARE_SKIP) return null
    return PhoneApp.values().firstOrNull { app -> app.aliases.any { it == target } }?.let { PhoneCommand.OpenApp(it) }
  }

  private val BARE_SKIP = setOf("alarma", "alarmas", "despertador", "telefono", "agenda")

  private val CONTACT_WORDS = setOf("contacto", "contactos")
  private val CONTACT_NOISE = setOf(
    "busca", "buscame", "buscar", "buscalo", "buscala", "encuentra", "encuentrame", "dime", "dame", "muestrame",
    "me", "el", "la", "los", "las", "un", "una", "a", "al", "de", "del", "en", "mi", "mis", "tu", "tus", "su", "sus",
    "numero", "telefono", "celular", "contacto", "contactos", "agenda", "por", "favor", "que", "tiene", "tengo",
    "cual", "es", "como", "se", "llama",
  )

  /**
   * "búscame en los contactos a mamá", "busca a Juan en contactos", "el número de mamá en los contactos": el nombre
   * que queda es el contacto, y se abre en el marcador igual que "llama a mamá". "abre contactos" ya es openApp.
   */
  private fun contacts(words: List<String>): PhoneCommand? {
    val hasWord = words.any { it in CONTACT_WORDS }
    val hasNumber = words.any { it == "numero" || it == "telefono" || it == "celular" }
    val pure = words.firstOrNull() in CONTACT_SEARCH
    // Sin la palabra "contactos" solo vale si es una búsqueda ("busca a mamá") o si pide el número/contacto
    // ("el número de mamá"); con "contactos" tiene que empezar por "busca…", "dime…", "dame…".
    if (hasWord) {
      if (words.firstOrNull() !in CONTACT_LOOKUP) return null
    } else {
      val ok = pure || (hasNumber && (words.firstOrNull() in CONTACT_LOOKUP || words.firstOrNull() in setOf("el", "cual")))
      if (!ok) return null
    }
    if (words.any { it in NOT_CONTACT }) return null
    val who = words.filter { it !in CONTACT_NOISE }
    if (who.isEmpty() || who.size > 4) return null
    return PhoneCommand.Dial(who.joinToString(" "), null)
  }

  private val CONTACT_LOOKUP = setOf(
    "busca", "buscame", "buscar", "buscalo", "buscala", "encuentra", "encuentrame", "dime", "dame", "muestrame", "pasame",
  )
  private val CONTACT_SEARCH = setOf("busca", "buscame", "buscar", "buscalo", "buscala", "encuentra", "encuentrame", "ubicame", "ubica")
  private val NOT_CONTACT = setOf(
    "internet", "google", "web", "precio", "precios", "cliente", "clientes", "mensaje", "mensajes", "chat", "chats",
    "conversacion", "grupo", "foto", "fotos", "imagen", "video", "musica", "cancion", "chiste", "noticia", "noticias",
  )

  private fun battery(words: List<String>): PhoneCommand? {
    if (words.none { it in BATTERY }) return null
    if (words.any { it !in BATTERY_NOISE }) return null
    return PhoneCommand.Battery
  }

  private fun clock(words: List<String>, s: String): PhoneCommand? {
    if (words.any { it == "alarma" || it == "alarmas" || it == "despertador" || it == "despiertame" }) return null
    if (words.any { it !in WHEN_WORDS }) return null
    val time = words.any { it == "hora" || it == "horas" }
    val date = words.any { it == "fecha" } ||
      (words.any { it == "dia" || it == "dias" } &&
        (s.contains("que dia") || s.contains("dia es") || s.contains("dia estamos") || s.contains("dia de hoy")))
    if (!time && !date) return null
    return PhoneCommand.Clock(time = time, date = date)
  }

  private fun alarm(words: List<String>, now: Calendar): PhoneCommand? {
    if (words.none { it == "alarma" || it == "alarmas" || it == "despertador" || it == "despiertame" || it == "despertarme" }) {
      return null
    }
    if (words.any { it !in ALARM_WORDS && number(it) == null }) return null
    // In a while: "en 10 minutos", "en media hora", "en una hora", "en 2 horas".
    val en = words.indexOf("en")
    if (en >= 0) {
      val q = words.getOrNull(en + 1)
      val unit = words.getOrNull(en + 2) ?: ""
      val minutes = when {
        q == "media" && unit.startsWith("hora") -> 30
        (q == "un" || q == "una" || q == "1") && unit.startsWith("hora") -> 60
        unit.startsWith("minuto") -> number(q ?: "")?.takeIf { it > 0 }
        unit.startsWith("hora") -> number(q ?: "")?.takeIf { it > 0 }?.let { it * 60 }
        else -> null
      }
      if (minutes != null) {
        val at = (now.clone() as Calendar).apply { add(Calendar.MINUTE, minutes) }
        return PhoneCommand.Alarm(at.get(Calendar.HOUR_OF_DAY), at.get(Calendar.MINUTE))
      }
    }
    // At a time: "a las 7", "a las 7 30", "a las siete y media", "a las 7 de la tarde".
    var at = -1
    for (i in 0 until words.size - 1) {
      if ((words[i] == "las" || words[i] == "la") && number(words[i + 1]) != null) {
        at = i + 1
        break
      }
    }
    if (at < 0) return null
    var hour = number(words[at]) ?: return null
    var minute = 0
    val after = words.getOrNull(at + 1)
    if (after != null && after.length <= 2 && after.all { it.isDigit() }) {
      minute = after.toInt()
    } else if (after == "y" || after == "menos") {
      val q = words.getOrNull(at + 2)
      val amount = when (q) {
        "media" -> 30
        "cuarto" -> 15
        else -> number(q ?: "")
      }
      if (amount != null && amount in 1..59) {
        if (after == "y") minute = amount
        else {
          hour -= 1
          minute = 60 - amount
        }
      }
    }
    if (words.any { it == "tarde" || it == "noche" }) {
      if (hour in 1..11) hour += 12
      else if (hour == 12) hour = 0
    } else if (words.any { it == "madrugada" || it == "manana" }) {
      if (hour == 12) hour = 0
    }
    if (hour !in 0..23 || minute !in 0..59) return null
    return PhoneCommand.Alarm(hour, minute)
  }

  private fun dial(words: List<String>): PhoneCommand? {
    if (words.firstOrNull() !in DIAL_WORDS) return null
    var rest = words.drop(1)
    while (rest.isNotEmpty() && rest.first() in DIAL_STOP) rest = rest.drop(1)
    if (rest.isEmpty() || rest.size > 4) return null
    if (rest.any { it in DIAL_BREAK }) return null
    val digits = StringBuilder()
    var numeric = true
    for (w in rest) {
      when {
        w.all { it.isDigit() } -> digits.append(w)
        w in DIGIT_WORDS -> digits.append(DIGIT_WORDS[w])
        else -> {
          numeric = false
          break
        }
      }
    }
    // A number: three digits or more ("marca el 0414 123 4567", "marca uno dos tres cuatro").
    if (numeric && digits.length >= 3) return PhoneCommand.Dial(rest.joinToString(" "), digits.toString())
    if (numeric) return null
    // A contact's name: the phone has no contacts permission in this version (PhoneActions says so).
    return PhoneCommand.Dial(rest.joinToString(" "), null)
  }

  private fun where(s: String): PhoneCommand? {
    if (WHERE.any { s == it || s.startsWith("$it ") }) return PhoneCommand.WhereAmI
    if (s.startsWith("donde estoy")) return PhoneCommand.WhereAmI
    return null
  }

  // ---------------------------------------------------------------- recordatorios, notas, pantalla, archivos

  private data class TimeHit(val at: Long, val start: Int, val end: Int)

  private val REMIND_VERBS = setOf("recuerdame", "recordarme", "recuerda", "recordar", "recuerdes", "recuerde", "avisame", "avisa", "avisar")
  private val NOTE_READ = setOf(
    "leeme las notas", "leeme mis notas", "mis notas", "que notas tengo", "dime mis notas", "dime las notas",
    "cuales son mis notas", "lee mis notas", "lee las notas", "que tengo anotado", "lista de notas",
  )
  private val NOTE_DELETE = setOf("borra la ultima nota", "elimina la ultima nota", "borra mi ultima nota", "borra la nota")
  private val SCREEN_READ = setOf(
    "que hay en la pantalla", "que se ve en la pantalla", "leeme la pantalla", "lee la pantalla",
    "dime que hay en la pantalla", "que tengo en la pantalla", "que dice la pantalla",
    "leeme lo que hay en la pantalla", "lee lo que hay en la pantalla",
  )
  private val SCROLL_DOWN = setOf(
    "baja", "baja la pantalla", "baja un poco", "desliza hacia abajo", "desliza para abajo", "bajar",
    "ve para abajo", "baja la pagina",
  )
  private val SCROLL_UP = setOf(
    "sube", "sube la pantalla", "sube un poco", "desliza hacia arriba", "desliza para arriba", "subir",
    "ve para arriba", "sube la pagina",
  )
  private val GO_BACK = setOf("atras", "vuelve atras", "volve atras", "volver atras", "regresa", "boton atras", "ve atras", "vuelve", "volver")
  private val GO_HOME = setOf(
    "inicio", "ve a inicio", "ve al inicio", "vamos al inicio", "pantalla de inicio", "home", "ve a home", "ve al home",
    "vamos a inicio", "vamos al home", "vuelve al inicio", "vuelve al home", "volver al inicio", "volver al home",
    "regresa al inicio", "regresa al home", "vuelve a la pantalla de inicio", "al inicio", "al home",
    "ve a la pantalla de inicio", "pantalla principal", "sal al inicio", "salir al inicio",
  )
  private val TAP_VERBS = setOf("toca", "tocar", "presiona", "presionar", "pulsa", "pulsar", "aprieta")
  private val TAP_STOP = setOf("en", "a", "al", "el", "la", "los", "las", "sobre", "ahi", "ese", "esa", "eso")
  private val TYPE_VERBS = setOf("escribe", "escribi", "tipea", "teclea", "escribime")
  private val TYPE_NOT = setOf("a", "al", "un", "una", "le", "les", "por", "para")
  private val FILES_LIST = setOf(
    "que archivos tengo", "mis archivos", "lista de archivos", "que archivos hay", "dime mis archivos",
    "lista mis archivos", "que archivos hay en mi carpeta", "que tengo en mi carpeta", "que archivos tengo en mi carpeta",
  )
  private val FILE_READ_VERBS = setOf("lee", "leeme", "leer", "muestra", "muestrame")
  private val FILE_SAVE_VERBS = setOf("crea", "crear", "guarda", "guardar")

  private fun remind(words: List<String>, now: Calendar): PhoneCommand? {
    if (words[0] !in REMIND_VERBS) return null
    var rest = words.drop(1)
    while (rest.isNotEmpty() && rest[0] == "que") rest = rest.drop(1)
    if (rest.isEmpty()) return null
    val hit = findTime(rest, now) ?: return null
    val before = rest.subList(0, hit.start.coerceIn(0, rest.size)).filter { it != "que" }
    val after = rest.subList(hit.end.coerceIn(0, rest.size), rest.size).filter { it != "que" }
    val payload = (if (before.isNotEmpty()) before else after).joinToString(" ").trim()
    if (payload.isEmpty()) return null
    return PhoneCommand.Remind(payload, hit.at)
  }

  /** The moment said in a reminder ("en 20 minutos", "a las 5 de la tarde", "mañana a las 9") and the words it takes. */
  private fun findTime(w: List<String>, now: Calendar): TimeHit? {
    // En un rato: "en 10 minutos", "en media hora", "en una hora", "en 2 horas".
    for (i in w.indices) {
      if (w[i] != "en") continue
      val q = w.getOrNull(i + 1) ?: continue
      val unit = w.getOrNull(i + 2) ?: ""
      val minutes = when {
        q == "media" && unit.startsWith("hora") -> 30
        q == "un" && unit.startsWith("minuto") -> 1
        q == "una" && unit.startsWith("hora") -> 60
        (q == "un" || q == "una" || q == "1") && unit.startsWith("hora") -> 60
        unit.startsWith("minuto") -> number(q)?.takeIf { it > 0 }
        unit.startsWith("hora") -> number(q)?.takeIf { it > 0 }?.let { it * 60 }
        else -> null
      }
      if (minutes != null) return TimeHit(now.timeInMillis + minutes * 60_000L, i, i + 3)
    }
    // A una hora: "a las 5", "a las 5 30", "a las 5 y cuarto", "a las 7 de la tarde", "mañana a las 9".
    for (i in 0 until w.size - 1) {
      if ((w[i] != "las" && w[i] != "la") || number(w[i + 1]) == null) continue
      var hour = number(w[i + 1]) ?: continue
      var minute = 0
      var end = i + 2
      val next = w.getOrNull(end)
      if (next != null && next.length <= 2 && next.all { it.isDigit() } && next.toInt() in 0..59) {
        minute = next.toInt()
        end++
      } else if (next == "y" || next == "menos") {
        val amount = when (w.getOrNull(end + 1)) {
          "media" -> 30
          "cuarto" -> 15
          else -> number(w.getOrNull(end + 1) ?: "")
        }
        if (amount != null && amount in 1..59) {
          if (next == "y") minute = amount else {
            hour -= 1
            minute = 60 - amount
          }
          end += 2
        }
      }
      var meridiem: String? = null
      val mer = w.getOrNull(end)
      if (mer == "de" && w.getOrNull(end + 1) == "la" &&
        w.getOrNull(end + 2) in setOf("tarde", "noche", "madrugada", "manana")
      ) {
        meridiem = w.getOrNull(end + 2)
        end += 3
      } else if (mer in setOf("am", "pm", "tarde", "noche", "madrugada")) {
        meridiem = mer
        end += 1
      }
      when (meridiem) {
        "tarde", "noche", "pm" -> if (hour in 1..11) hour += 12 else if (hour == 12) hour = 0
        "madrugada", "manana", "am" -> if (hour == 12) hour = 0
      }
      if (hour !in 0..23 || minute !in 0..59) continue
      var start = i
      if (start > 0 && w[start - 1] == "a") start--
      var dayOffset = 0
      if (start > 0 && w[start - 1] == "hoy") start--
      if (start > 0 && w[start - 1] == "manana") {
        dayOffset = 1
        start--
      }
      if (dayOffset == 1 && start > 0 && w[start - 1] == "pasado") {
        dayOffset = 2
        start--
      }
      val cal = now.clone() as Calendar
      cal.set(Calendar.HOUR_OF_DAY, hour)
      cal.set(Calendar.MINUTE, minute)
      cal.set(Calendar.SECOND, 0)
      cal.set(Calendar.MILLISECOND, 0)
      if (dayOffset > 0) cal.add(Calendar.DAY_OF_YEAR, dayOffset)
      if (cal.timeInMillis <= now.timeInMillis) {
        // Sin "de la tarde/noche" y con hora de 1 a 11: la próxima vez que den esa hora (las 5 → hoy 17:00).
        val later = (cal.clone() as Calendar)
        if (meridiem == null && dayOffset == 0 && hour in 1..11) later.add(Calendar.HOUR_OF_DAY, 12)
        if (meridiem == null && dayOffset == 0 && hour in 1..11 && later.timeInMillis > now.timeInMillis) {
          return TimeHit(later.timeInMillis, start, end)
        }
        cal.add(Calendar.DAY_OF_YEAR, 1)
      }
      return TimeHit(cal.timeInMillis, start, end)
    }
    // Solo el día: "mañana llamar a Juan" (a las 9), "hoy …".
    val dayIdx = w.indexOfFirst { it == "manana" || it == "hoy" }
    if (dayIdx >= 0) {
      val cal = now.clone() as Calendar
      cal.set(Calendar.HOUR_OF_DAY, 9)
      cal.set(Calendar.MINUTE, 0)
      cal.set(Calendar.SECOND, 0)
      cal.set(Calendar.MILLISECOND, 0)
      var start = dayIdx
      var offset = if (w[dayIdx] == "manana") 1 else 0
      if (dayIdx > 0 && w[dayIdx - 1] == "pasado" && offset == 1) {
        offset = 2
        start = dayIdx - 1
      }
      cal.add(Calendar.DAY_OF_YEAR, offset)
      if (cal.timeInMillis <= now.timeInMillis) return null
      return TimeHit(cal.timeInMillis, start, dayIdx + 1)
    }
    return null
  }

  private fun noteCmd(words: List<String>): PhoneCommand? {
    val s = words.joinToString(" ")
    if (s in NOTE_READ) return PhoneCommand.ReadNotes
    if (s in NOTE_DELETE) return PhoneCommand.DeleteLastNote
    val prefixes = listOf(
      listOf("toma", "nota"), listOf("toma", "notas"), listOf("toma", "nota", "de"),
      listOf("anota"), listOf("anotar"), listOf("apunta"), listOf("apuntar"),
      listOf("agrega", "a", "mis", "notas"), listOf("agrega", "a", "las", "notas"), listOf("agrega", "a", "mi", "nota"),
      listOf("guarda", "en", "mis", "notas"), listOf("guarda", "en", "las", "notas"),
      listOf("nueva", "nota"), listOf("nueva", "nota", "de"),
    )
    for (p in prefixes) {
      if (words.size > p.size && words.subList(0, p.size) == p) {
        var rest = words.subList(p.size, words.size).toMutableList()
        while (rest.isNotEmpty() && rest[0] in setOf("que", "de")) rest = rest.drop(1).toMutableList()
        val text = rest.joinToString(" ").trim()
        if (text.isNotEmpty()) return PhoneCommand.AddNote(text)
      }
    }
    return null
  }

  private fun screen(words: List<String>): PhoneCommand? {
    val s = words.joinToString(" ")
    if (s in SCREEN_READ) return PhoneCommand.ReadScreen
    if (s in SCROLL_DOWN) return PhoneCommand.ScrollScreen(true)
    if (s in SCROLL_UP) return PhoneCommand.ScrollScreen(false)
    if (s in GO_BACK) return PhoneCommand.GoBack
    if (s in GO_HOME) return PhoneCommand.GoHome
    if (words[0] in TAP_VERBS) {
      var rest = words.drop(1)
      while (rest.isNotEmpty() && rest[0] in TAP_STOP) rest = rest.drop(1)
      val target = rest.joinToString(" ").trim()
      if (target.isNotEmpty() && rest.size <= 8) return PhoneCommand.Tap(target)
    }
    if (words[0] == "haz" && words.getOrNull(1) in setOf("clic", "click", "tap")) {
      var rest = words.drop(2)
      while (rest.isNotEmpty() && rest[0] in TAP_STOP) rest = rest.drop(1)
      val target = rest.joinToString(" ").trim()
      if (target.isNotEmpty() && rest.size <= 8) return PhoneCommand.Tap(target)
    }
    if (words[0] in TYPE_VERBS) {
      val rest = words.drop(1)
      if (rest.isEmpty() || rest[0] in TYPE_NOT) return null
      return PhoneCommand.TypeText(rest.joinToString(" "))
    }
    return null
  }

  // ---------------------------------------------------------------- visión y modo agente

  private val VISION_SAID = setOf(
    "que ves", "que ves en la pantalla", "que estas viendo", "que esta viendo", "que se ve aca", "que se ve aqui",
    "que ves aca", "que ves aqui", "mira la pantalla", "mira esto", "mira esto en la pantalla",
    "mira lo que hay en la pantalla", "dime que ves", "dime que ves en la pantalla", "describe la pantalla",
    "describe lo que ves", "describe esta imagen", "que hay en esta imagen", "que hay en esta foto",
    "que dice esta imagen", "que dice esta foto", "que dice la foto", "lee esta imagen", "lee esta foto",
    "mirale la pantalla", "echa un ojo a la pantalla", "que dice esto", "que hay aqui", "que hay aca", "mira a ver",
  )
  private val VISION_ASK_LEAD = "mira la pantalla y "

  /** "¿Qué ves?", "mira la pantalla", "mira la pantalla y dime qué dice": mirar con captura + Gemini. */
  private fun vision(words: List<String>): PhoneCommand? {
    val s = words.joinToString(" ")
    if (s in VISION_SAID) return PhoneCommand.Vision(null)
    if (s.startsWith(VISION_ASK_LEAD) && s.length > VISION_ASK_LEAD.length + 5) {
      return PhoneCommand.Vision(s.removePrefix(VISION_ASK_LEAD).trim())
    }
    return null
  }

  private val AGENT_LEADS = listOf(
    listOf("modo", "agente"), listOf("agente"),
    listOf("haz", "esta", "tarea"), listOf("hazme", "esta", "tarea"), listOf("haz", "la", "tarea"), listOf("hazme", "la", "tarea"),
    listOf("ponme", "una", "tarea"), listOf("nueva", "tarea"), listOf("nueva", "mision"),
    listOf("haz", "lo", "siguiente"), listOf("hazme", "lo", "siguiente"), listOf("encargate", "de"), listOf("resuelve", "esto"),
    listOf("tarea"), listOf("mision"),
  )
  private val AGENT_SKIP = setOf("de", "que", "esto", "en", "el", "telefono", "celular", "por", "favor", "para", "a")

  // ---------------------------------------------------------------- encargos de chat dichos como se habla

  private val CHAT_CONTEXT = setOf(
    "whatsapp", "wasap", "guasap", "watsap", "whatsap", "whats", "whatsab", "wasab", "business", "busines", "telegram", "chat", "chats",
  )
  private val CHAT_SEND_LE = setOf(
    "escribele", "escribile", "escribale", "escribeles", "mandale", "mandales", "mandele", "enviale", "enviales", "enviele", "dile", "digale",
  )
  private val CHAT_SEND_PLAIN = setOf("manda", "envia", "escribe", "mandar", "enviar")
  private val CHAT_FIND = setOf("busca", "buscame", "buscar", "buscalo", "buscala", "encuentra", "encuentrame")
  private val CHAT_WHO_NOISE = setOf(
    "busca", "buscame", "buscar", "buscalo", "buscala", "encuentra", "encuentrame", "abre", "abrir", "entra", "entrar",
    "a", "al", "el", "la", "los", "las", "un", "una", "en", "de", "del", "con", "por", "favor", "y", "e", "luego",
    "chat", "chats", "whatsapp", "wasap", "guasap", "watsap", "whatsap", "whats", "wasab", "business", "busines",
    "telegram", "conversacion", "mensaje",
  )

  private fun wordsToChatApp(words: List<String>): PhoneApp? = when {
    words.any { it == "business" || it == "busines" } -> PhoneApp.WHATSAPP_BUSINESS
    words.any { it == "telegram" } -> PhoneApp.TELEGRAM
    words.any { it == "whatsapp" || it == "wasap" || it == "guasap" || it == "watsap" || it == "whatsap" || it == "whats" || it == "wasab" } -> PhoneApp.WHATSAPP
    else -> null
  }

  /**
   * Lo que Jose dice de verdad para escribir en WhatsApp: "abre WhatsApp Business y busca a mamá y escríbele hola",
   * "escríbele a mamá que ya voy", "manda un mensaje a mamá por WhatsApp". Va entero al modo agente en vez de partirse
   * en comandos sueltos (que abrían el marcador). Si solo pide buscar la conversación ("busca a mamá en WhatsApp") es
   * SearchChat: buscar y abrir el chat, sin escribir nada. "escribe hola mundo", "lee el whatsapp" y "responde que…"
   * siguen su camino de siempre.
   */
  private fun chatTask(words: List<String>): PhoneCommand? {
    if (AGENT_LEADS.any { lead -> words.size > lead.size && words.subList(0, lead.size) == lead }) return null
    val s = words.joinToString(" ")
    if (s in CHAT_READ) return null
    if (words.firstOrNull() in REPLY_VERBS) return null
    if (words.firstOrNull() in setOf("lee", "leeme", "leer")) return null
    // "dile a Pino que compre pan" es un recado para el superagente, no un mensaje de WhatsApp; "llama a Juan y
    // dile que venga" es una llamada con un recado (va al modelo como siempre).
    if (words.any { it == "pino" }) return null
    if (words.firstOrNull() in setOf("llama", "llamale", "llamar", "llamalo")) return null
    val ctx = words.any { it in CHAT_CONTEXT }
    val sendLe = words.any { it in CHAT_SEND_LE }
    val plain = words.firstOrNull() in CHAT_SEND_PLAIN
    val sendPlain = plain && ctx
    val sendMessage = plain && words.any { it == "mensaje" || it == "mensajito" }
    val find = words.any { it in CHAT_FIND }
    if (!(sendLe || sendPlain || sendMessage)) {
      if (!(ctx && find)) return null
      val who = words.filter { it !in CHAT_WHO_NOISE }.joinToString(" ").trim()
      return if (who.isNotEmpty() && who.length <= 30) PhoneCommand.SearchChat(who, wordsToChatApp(words)) else PhoneCommand.AgentTask(s)
    }
    return PhoneCommand.AgentTask(s)
  }

  /** "modo agente, abre WhatsApp y escríbele a mamá": el encargo entero, tal cual, para el bucle del modo agente. */
  private fun agentTask(words: List<String>): PhoneCommand? {
    for (lead in AGENT_LEADS) {
      if (words.size <= lead.size + 1 || words.subList(0, lead.size) != lead) continue
      val rest = words.drop(lead.size).dropWhile { it in AGENT_SKIP }.joinToString(" ").trim()
      if (rest.length >= 8) return PhoneCommand.AgentTask(rest)
    }
    return null
  }

  private val TAPAT_SKIP = setOf("en", "a", "al", "la", "el", "coordenada", "coordenadas", "posicion", "punto", "pantalla", "de")

  /** "toca en 500 800": tocar en un punto de la pantalla (los números son píxeles). */
  private fun tapAt(words: List<String>): PhoneCommand? {
    if (words.firstOrNull() !in TAP_VERBS) return null
    val rest = words.drop(1).filter { it !in TAPAT_SKIP && it != "x" && it != "y" }
    if (rest.size != 2) return null
    val x = rest[0].toIntOrNull() ?: return null
    val y = rest[1].toIntOrNull() ?: return null
    if (x < 0 || y < 0 || x > 4000 || y > 4000) return null
    return PhoneCommand.TapAt(x, y)
  }

  /** La app que se llama así ("whatsapp", "wasap", "cámara"): la del enum cuyos alias coinciden. */
  fun appNamed(name: String): PhoneApp? {
    val n = JecWake.plain(name).trim()
    if (n.isEmpty()) return null
    val bare = n.removePrefix("la ").removePrefix("el ").removePrefix("los ").removePrefix("las ").trim()
    return PhoneApp.values().firstOrNull { it.aliases.any { a -> a == n || a == bare } }
      ?: PhoneApp.values().firstOrNull { p -> p.aliases.any { a -> a.length >= 4 && (bare.contains(a) || n.contains(a)) } }
  }

  // ---------------------------------------------------------------- temporizador, notificaciones, agenda

  private val TIMER_WORD = setOf("temporizador", "timer")
  private val TIMER_SAID = setOf(
    "pon", "ponme", "poner", "un", "una", "el", "la", "temporizador", "timer", "de", "para", "en", "minuto", "minutos",
    "hora", "horas", "segundo", "segundos", "y", "media", "medio", "por", "favor", "inicia", "iniciar", "iniciame",
    "empieza", "cuenta", "regresiva", "atras", "con", "hazme", "haz", "ahora",
  )

  private fun timer(words: List<String>): PhoneCommand? {
    if (words.none { it in TIMER_WORD }) return null
    if (words.any { it !in TIMER_SAID && number(it) == null }) return null
    var total = 0
    var found = false
    var i = 0
    while (i < words.size) {
      val w = words[i]
      val next = words.getOrNull(i + 1) ?: ""
      val n = number(w)
      when {
        w == "media" && next.startsWith("hora") -> { total += 1800; found = true; i += 2 }
        n != null && next.startsWith("hora") -> { total += n * 3600; found = true; i += 2 }
        n != null && next.startsWith("minuto") -> { total += n * 60; found = true; i += 2 }
        n != null && next.startsWith("segundo") -> { total += n; found = true; i += 2 }
        else -> i++
      }
    }
    if (!found || total <= 0 || total > 24 * 3600) return null
    return PhoneCommand.Timer(total)
  }

  private val NOTIF_SAID = setOf(
    "que notificaciones tengo", "que notificaciones hay", "leeme las notificaciones", "lee las notificaciones",
    "dime las notificaciones", "dime que notificaciones tengo", "dime que notificaciones hay", "mis notificaciones",
    "notificaciones", "que me llego", "que me ha llegado", "quien me escribio", "quien me ha escrito",
    "que mensajes tengo", "tengo notificaciones", "tengo mensajes nuevos", "que hay de nuevo", "novedades del telefono",
  )

  private fun notifications(s: String): PhoneCommand? = if (s in NOTIF_SAID) PhoneCommand.ReadNotifications else null

  private val AGENDA_TODAY = setOf(
    "que tengo hoy", "que tengo hoy en el calendario", "que tengo en el calendario", "que tengo en mi calendario",
    "que hay en mi calendario hoy", "que hay hoy en mi calendario", "mi agenda de hoy", "dime mi agenda de hoy",
    "que tengo en la agenda", "que tengo pendiente hoy", "cuales son mis eventos de hoy", "que eventos tengo hoy",
  )
  private val AGENDA_TOMORROW = setOf(
    "que tengo manana", "que tengo manana en el calendario", "mi agenda de manana", "que eventos tengo manana",
    "que hay manana en mi calendario",
  )
  private val AGENDA_NEXT = setOf(
    "cual es mi proxima reunion", "cuando es mi proxima reunion", "mi proxima reunion", "cual es mi proxima cita",
    "cuando es mi proxima cita", "cual es mi siguiente evento", "cuando es mi siguiente evento", "proximo evento",
    "proxima reunion", "mi proximo evento", "que tengo proximo",
  )

  private fun agenda(s: String): PhoneCommand? = when (s) {
    in AGENDA_TODAY -> PhoneCommand.Agenda(0)
    in AGENDA_TOMORROW -> PhoneCommand.Agenda(1)
    in AGENDA_NEXT -> PhoneCommand.Agenda(-1)
    else -> null
  }

  // ---------------------------------------------------------------- volumen, sonido, modo avión

  private val VOL_UP = setOf("sube", "subele", "subile", "subir", "subilo", "subeme", "aumenta", "aumentale", "aumentar", "alza", "alzale", "mas")
  private val VOL_DOWN = setOf("baja", "bajale", "bajale", "bajar", "bajame", "disminuye", "disminuyele", "disminuir", "menos")
  private val VOL_NOISE = setOf(
    "el", "la", "los", "las", "un", "una", "de", "del", "al", "a", "en", "por", "ciento", "porciento",
    "volumen", "vol", "sonido", "telefono", "celular", "musica", "multimedia", "poco", "poquito",
    "pon", "ponme", "poner", "deja", "dejame", "coloca", "subele",
  )
  private val VOL_MAX = setOf("maximo", "maxima", "tope", "full")
  private val VOL_MIN = setOf("minimo", "minima", "cero", "nada", "silencio")

  private fun volume(words: List<String>): PhoneCommand? {
    if ("volumen" !in words && "vol" !in words) return null
    val allowed = VOL_NOISE + VOL_UP + VOL_DOWN + VOL_MAX + VOL_MIN + setOf("mitad")
    if (words.any { it !in allowed && number(it) == null }) return null
    val s = words.joinToString(" ")
    val pct: Int? = when {
      words.any { it in VOL_MAX } -> 100
      words.any { it in VOL_MIN } -> 0
      s.contains("mitad") -> 50
      else -> {
        val ai = words.indexOfFirst { it == "al" || it == "a" }
        if (ai >= 0) words.getOrNull(ai + 1)?.takeIf { w -> w.all { it.isDigit() } }?.toIntOrNull()?.takeIf { it in 0..100 }
        else null
      }
    }
    if (pct != null) return PhoneCommand.Volume(0, pct)
    if (words.any { it in VOL_UP }) return PhoneCommand.Volume(1, null)
    if (words.any { it in VOL_DOWN }) return PhoneCommand.Volume(-1, null)
    return null
  }

  private val RINGER_SILENT = setOf(
    "silencio", "modo silencio", "modo silencioso", "pon el telefono en silencio", "pon el celular en silencio",
    "silencia el telefono", "silencia el celular", "pon el telefono en modo silencio", "activa el modo silencio",
    "ponme el telefono en silencio", "silencio total",
  )
  private val RINGER_VIBRATE = setOf(
    "modo vibrador", "vibrador", "modo vibrar", "pon el telefono en vibrador", "pon el celular en vibrador",
    "activa el modo vibrador", "pon el telefono en modo vibrador",
  )
  private val RINGER_NORMAL = setOf(
    "modo sonido", "sonido normal", "modo normal", "quita el silencio", "quitame el silencio", "quitar el silencio",
    "quita el modo silencio", "desactiva el silencio", "quita el modo vibrador", "activa el sonido",
    "pon el telefono con sonido", "pon el celular con sonido",
  )

  private fun ringer(s: String): PhoneCommand? = when (s) {
    in RINGER_SILENT -> PhoneCommand.Ringer(0)
    in RINGER_VIBRATE -> PhoneCommand.Ringer(1)
    in RINGER_NORMAL -> PhoneCommand.Ringer(2)
    else -> null
  }

  private val AIR_ON = setOf("activa", "activar", "activalo", "prende", "prender", "prendelo", "enciende", "encender", "pon", "ponme", "poner")
  private val AIR_OFF = setOf("quita", "quitar", "quitalo", "desactiva", "desactivar", "apaga", "apagar", "apagalo", "saca", "sacar")
  private val AIR_TOGGLE = setOf("cambia", "cambiar", "cambiale", "alterna", "alternar")
  private val AIR_NOISE = setOf("el", "modo", "avion", "de", "del", "en", "tu", "mi")

  private fun airplane(words: List<String>): PhoneCommand? {
    if ("avion" !in words) return null
    val verbs = AIR_ON + AIR_OFF + AIR_TOGGLE + AIR_NOISE
    if (words.any { it !in verbs }) return null
    return when {
      words.any { it in AIR_OFF } -> PhoneCommand.Airplane(false)
      words.any { it in AIR_ON } -> PhoneCommand.Airplane(true)
      words.any { it in AIR_TOGGLE } -> PhoneCommand.Airplane(null)
      words.size <= 2 -> PhoneCommand.Airplane(null)
      else -> null
    }
  }

  // ---------------------------------------------------------------- aviso de notificaciones nuevas

  private val NOTIF_OFF = setOf("apaga", "apagar", "quita", "quitar", "desactiva", "desactivar", "para", "parar", "elimina", "suspende", "corta")
  private val NOTIF_ON = setOf("avisame", "avisa", "avisar", "resumen", "resumeme", "resume", "dime", "activa", "activar", "prende", "prendeme", "aviso", "avisos")

  private fun notifSummary(words: List<String>): PhoneCommand? {
    if (words.none { it.startsWith("notificacion") }) return null
    val s = words.joinToString(" ")
    if (words.any { it in NOTIF_OFF } || s.startsWith("no me avis") || s.startsWith("no me avise")) {
      return PhoneCommand.NotifSummary(false, null)
    }
    if (words.any { it in NOTIF_ON } || words.any { it == "cada" }) {
      return PhoneCommand.NotifSummary(true, everyMinutes(words) ?: 5)
    }
    return null
  }

  /** "cada 15 minutos", "cada media hora", "cada hora", "cada rato". */
  private fun everyMinutes(words: List<String>): Int? {
    val ci = words.indexOf("cada")
    if (ci < 0) return null
    val q = words.getOrNull(ci + 1) ?: return null
    val unit = words.getOrNull(ci + 2).orEmpty()
    return when {
      q == "media" && unit.startsWith("hora") -> 30
      (q == "un" || q == "una" || q == "1") && unit.startsWith("hora") -> 60
      unit.startsWith("hora") -> number(q)?.takeIf { it in 1..24 }?.let { it * 60 }
      unit.startsWith("minuto") -> number(q)?.takeIf { it in 1..600 }
      q.startsWith("hora") -> 60
      q.startsWith("minuto") -> 1
      q == "rato" -> 5
      else -> null
    }
  }

  // ---------------------------------------------------------------- el chat abierto (WhatsApp, Telegram)

  private val CHAT_READ = setOf(
    "lee el whatsapp", "leeme el whatsapp", "lee el chat", "leeme el chat", "lee este chat", "leeme este chat",
    "lee la conversacion", "leeme la conversacion", "lee esta conversacion", "leeme esta conversacion",
    "que dice el chat", "que dice el whatsapp", "que dice la conversacion", "que me escribio", "que me escribieron",
    "lee los mensajes de la pantalla", "leeme los mensajes de la pantalla", "lee el mensaje", "leeme el mensaje",
    "lee el ultimo mensaje", "leeme el ultimo mensaje", "que dice el ultimo mensaje", "que me dijo", "que me dijeron",
  )
  private val REPLY_VERBS = setOf("responde", "respondeme", "respondele", "contesta", "contestale", "contestame", "contestar", "responder")
  private val REPLY_STOP = setOf("que", "le", "lo", "con", "a", "el")

  private fun chat(words: List<String>): PhoneCommand? {
    val s = words.joinToString(" ")
    if (s in CHAT_READ) return PhoneCommand.ReadChat
    if (words[0] in REPLY_VERBS) {
      var rest = words.drop(1)
      while (rest.isNotEmpty() && rest[0] in REPLY_STOP) rest = rest.drop(1)
      val text = rest.joinToString(" ").trim()
      if (text.isNotEmpty() && rest.size <= 60) return PhoneCommand.ReplyChat(text)
    }
    return null
  }

  private fun files(words: List<String>): PhoneCommand? {
    val s = words.joinToString(" ")
    if (s in FILES_LIST) return PhoneCommand.ListFiles
    if (words.size >= 3 && words[0] in FILE_READ_VERBS) {
      var i = 1
      if (words.getOrNull(i) in setOf("el", "mi")) i++
      if (words.getOrNull(i) == "archivo") {
        val name = words.drop(i + 1).joinToString(" ").trim()
        if (name.isNotEmpty()) return PhoneCommand.ReadFile(name)
      }
    }
    if (words[0] in FILE_SAVE_VERBS && words.getOrNull(1) in setOf("el", "un", "la") && words.getOrNull(2) == "archivo") {
      val conIdx = words.indexOf("con")
      if (conIdx > 3) {
        val name = words.subList(3, conIdx).joinToString(" ").trim()
        val text = words.drop(conIdx + 1).joinToString(" ").trim()
        if (name.isNotEmpty() && text.isNotEmpty()) return PhoneCommand.SaveFile(name, text)
      }
    }
    return null
  }
}
