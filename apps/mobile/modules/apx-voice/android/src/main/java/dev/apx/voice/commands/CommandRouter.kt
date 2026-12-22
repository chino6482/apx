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

  private val OPENERS = setOf("abre", "abrir", "abreme", "abrime", "lanza", "lanzar", "inicia", "iniciar", "entra")
  private val OPEN_STOP = setOf("la", "el", "los", "las", "un", "una", "app", "aplicacion", "de", "del", "mi", "en", "a")
  private val LIGHT = setOf("linterna", "flash", "flashlight")
  private val LIGHT_NOISE = setOf("la", "el", "mi", "tu", "del", "de", "telefono", "celular", "movil", "por")
  private val LIGHT_ON = setOf(
    "prende", "prender", "prendela", "prendelo", "enciende", "encender", "enciendela", "enciendelo",
    "activa", "activar", "activela", "alumbra", "alumbrame", "ilumina", "iluminame", "on",
  )
  private val LIGHT_OFF = setOf(
    "apaga", "apagar", "apagala", "apagalo", "desactiva", "desactivar", "desactivela", "quita", "quitar",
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

  private val DIAL_WORDS = setOf("llama", "llamar", "llamale", "llamalo", "marca", "marcar", "marque", "marcame", "disca", "discar")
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
    val s = words.joinToString(" ")
    return flashlight(words) ?: openApp(words) ?: battery(words) ?: clock(words, s) ?: alarm(words, now)
      ?: remind(words, now) ?: noteCmd(words) ?: screen(words) ?: dial(words) ?: where(s) ?: files(words)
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
  private val GO_HOME = setOf("inicio", "ve a inicio", "ve al inicio", "vamos al inicio", "pantalla de inicio", "home", "ve a home", "vamos a inicio")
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
