package dev.apx.voice.commands

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.app.NotificationManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.Geocoder
import android.media.AudioManager
import android.os.Build
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Runs a parsed [PhoneCommand] on this phone and says what happened (the reply is what the phone speaks or shows).
 * Only the safe things: the torch, opening apps, reading battery / time / date / location, the dialer with a number
 * already typed (never placing the call) and the alarm clock. Nothing is sent, deleted or paid.
 */
class PhoneActions(private val context: Context) {
  data class Outcome(val ok: Boolean, val reply: String)

  /** Where the answer may take a few seconds (the location), it comes back through the callback. */
  fun run(command: PhoneCommand, done: (Outcome) -> Unit) {
    when (command) {
      PhoneCommand.WhereAmI -> whereAmI(done)
      // Varios comandos en una frase: de a uno, con una pausa corta para que la pantalla se asiente.
      is PhoneCommand.Chain -> runChain(command.parts, 0, mutableListOf(), true, done)
      // La pantalla se lee y se toca en el hilo principal, como pide Android.
      is PhoneCommand.ReadScreen, is PhoneCommand.Tap, is PhoneCommand.TypeText, is PhoneCommand.ScrollScreen,
      PhoneCommand.GoBack, PhoneCommand.GoHome, PhoneCommand.ReadChat -> Handler(Looper.getMainLooper()).post {
        val out = try {
          access(command)
        } catch (e: Exception) {
          Log.w(TAG, "accessibility: $e")
          Outcome(false, "No pude hacerlo en la pantalla.")
        }
        done(out)
      }
      // Responder en el chat: escribe, espera un momento a que el botón Enviar aparezca y lo toca.
      is PhoneCommand.ReplyChat -> Handler(Looper.getMainLooper()).post { replyInChat(command.text, done) }
      // Los ojos: captura de pantalla + Gemini. Y el modo agente: bucle de varios pasos.
      is PhoneCommand.Vision -> Handler(Looper.getMainLooper()).post { ScreenVision.see(context, command.question) { done(it) } }
      is PhoneCommand.TapAt -> Handler(Looper.getMainLooper()).post { done(tapAtNow(command)) }
      is PhoneCommand.AgentTask -> Handler(Looper.getMainLooper()).post { PhoneAgent.run(context, command.objective) { done(it) } }
      is PhoneCommand.SearchChat -> Handler(Looper.getMainLooper()).post { searchChat(command, done) }
      else -> done(runNow(command))
    }
  }

  fun runNow(command: PhoneCommand): Outcome = when (command) {
    is PhoneCommand.Flashlight -> flashlight(command.on)
    is PhoneCommand.OpenApp -> openApp(command.app)
    PhoneCommand.Battery -> battery()
    is PhoneCommand.Clock -> clock(command.time, command.date)
    is PhoneCommand.Dial -> dial(command)
    is PhoneCommand.Alarm -> setAlarm(command.hour, command.minute)
    PhoneCommand.WhereAmI -> Outcome(false, "Consultando la ubicación…")
    is PhoneCommand.Remind -> remind(command)
    is PhoneCommand.AddNote -> addNote(command.text)
    PhoneCommand.ReadNotes -> readNotes()
    PhoneCommand.DeleteLastNote -> deleteLastNote()
    PhoneCommand.ListFiles -> listFiles()
    is PhoneCommand.ReadFile -> readFile(command.name)
    is PhoneCommand.SaveFile -> saveFile(command.name, command.text)
    is PhoneCommand.Timer -> startTimer(command.seconds)
    PhoneCommand.ReadNotifications -> readNotifications()
    is PhoneCommand.Agenda -> agenda(command.day)
    is PhoneCommand.Chain -> Outcome(false, "Los comandos encadenados van de a uno.")
    is PhoneCommand.Volume -> volume(command)
    is PhoneCommand.Ringer -> ringer(command.mode)
    is PhoneCommand.Airplane -> airplane(command.on)
    is PhoneCommand.NotifSummary -> notifSummary(command)
    PhoneCommand.ReadChat -> access(command)
    is PhoneCommand.ReplyChat -> Outcome(false, "Para responder necesito la pantalla del chat abierta.")
    is PhoneCommand.TapAt -> tapAtNow(command)
    is PhoneCommand.Vision -> Outcome(false, "Mirar la pantalla va por su cuenta.")
    is PhoneCommand.AgentTask -> Outcome(false, "La tarea va por su cuenta.")
    is PhoneCommand.SearchChat -> Outcome(false, "Buscar el chat va por su cuenta.")
    is PhoneCommand.ReadScreen, is PhoneCommand.Tap, is PhoneCommand.TypeText, is PhoneCommand.ScrollScreen,
    PhoneCommand.GoBack, PhoneCommand.GoHome -> access(command)
  }

  /** "abre WhatsApp y prende la linterna": each part is run and answered in order, then the replies go out together. */
  private fun runChain(
    parts: List<PhoneCommand>,
    index: Int,
    replies: MutableList<String>,
    allOk: Boolean,
    done: (Outcome) -> Unit,
  ) {
    if (index >= parts.size) {
      done(Outcome(allOk, replies.joinToString(" ")))
      return
    }
    val main = Handler(Looper.getMainLooper())
    val step = Runnable {
      run(parts[index]) { out ->
        replies.add(out.reply)
        main.postDelayed({ runChain(parts, index + 1, replies, allOk && out.ok, done) }, 400)
      }
    }
    if (index == 0) step.run() else main.postDelayed(step, 400)
  }

  private fun flashlight(on: Boolean): Outcome = try {
    val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
      ?: return Outcome(false, "Este teléfono no tiene linterna.")
    cm.setTorchMode(id, on)
    Outcome(true, if (on) "Linterna encendida." else "Linterna apagada.")
  } catch (e: Exception) {
    Log.w(TAG, "torch: $e")
    Outcome(false, if (on) "No pude encender la linterna." else "No pude apagar la linterna.")
  }

  private fun openApp(app: PhoneApp): Outcome {
    val pm = context.packageManager
    val direct: Intent? = when (app) {
      PhoneApp.SETTINGS -> Intent(Settings.ACTION_SETTINGS)
      PhoneApp.PHONE -> Intent(Intent.ACTION_DIAL)
      PhoneApp.CLOCK -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
      PhoneApp.CAMERA -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
      PhoneApp.MESSAGES -> app.packages.firstNotNullOfOrNull { pm.getLaunchIntentForPackage(it) } ?: Intent(Intent.ACTION_VIEW, Uri.parse("sms:"))
      else -> app.packages.firstNotNullOfOrNull { pm.getLaunchIntentForPackage(it) }
    }
    if (direct == null) return Outcome(false, "No encontré ${app.label} en este teléfono.")
    return try {
      context.startActivity(direct.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
      Outcome(true, "Abrí ${app.article}${app.label}.")
    } catch (e: Exception) {
      Log.w(TAG, "open ${app.label}: $e")
      Outcome(false, "No encontré ${app.label} en este teléfono.")
    }
  }

  private fun battery(): Outcome {
    val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
      ?: return Outcome(false, "No pude leer la batería.")
    val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).takeIf { it > 0 } ?: 100
    if (level < 0) return Outcome(false, "No pude leer la batería.")
    val pct = level * 100 / scale
    val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
    val full = status == BatteryManager.BATTERY_STATUS_FULL
    val charging = plugged || status == BatteryManager.BATTERY_STATUS_CHARGING
    val tail = when {
      full -> " y está llena"
      charging -> " y se está cargando"
      else -> " y no está cargando"
    }
    return Outcome(true, "La batería está al $pct%$tail.")
  }

  private fun clock(time: Boolean, date: Boolean): Outcome {
    val now = Calendar.getInstance()
    val h = now.get(Calendar.HOUR_OF_DAY)
    val m = now.get(Calendar.MINUTE)
    val what = String.format(Locale.US, "%d:%02d", h, m)
    val said = if (h == 1) "Es la $what." else "Son las $what."
    val day = SimpleDateFormat("EEEE d 'de' MMMM 'de' yyyy", Locale("es", "ES")).format(Date(now.timeInMillis))
    return when {
      time && date -> Outcome(true, "$said Hoy es $day.")
      date -> Outcome(true, "Hoy es $day.")
      else -> Outcome(true, said)
    }
  }

  private fun dial(cmd: PhoneCommand.Dial): Outcome {
    val number = cmd.number ?: findContactNumber(cmd.who) ?: return noContact(cmd.who)
    return try {
      // ACTION_DIAL only opens the dialer with the number typed: the owner taps call, the phone never calls by itself.
      context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
      val who = if (cmd.number == null) "Encontré a ${cmd.who}: " else "Te abrí el marcador con el número "
      Outcome(true, "${who}$number. Toca llamar para marcar.")
    } catch (e: Exception) {
      Log.w(TAG, "dial: $e")
      Outcome(false, "No pude abrir el marcador.")
    }
  }

  private fun noContact(who: String): Outcome {
    val allowed = context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    return if (!allowed) {
      Outcome(
        false,
        "No puedo buscar contactos por nombre: no tengo permiso de contactos. Dime el número y te lo abro en el marcador.",
      )
    } else {
      Outcome(false, "No encontré a $who en tus contactos. Dime el número y te lo abro en el marcador.")
    }
  }

  /** A contact's number by name ("llama a Juan"): the name as it is, else one that starts with it (READ_CONTACTS). */
  private fun findContactNumber(who: String): String? {
    if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
    // Se compara sin tildes ni mayúsculas ("mama" encuentra "Mamá"): LIKE de SQLite no perdona la tilde.
    val want = dev.apx.voice.JecWake.plain(who)
    if (want.isEmpty()) return null
    var exact: String? = null
    var starts: String? = null
    var partial: String? = null
    try {
      val proj = arrayOf(
        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER,
      )
      context.contentResolver.query(
        ContactsContract.CommonDataKinds.Phone.CONTENT_URI, proj, null, null,
        "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC",
      )?.use { c ->
        while (c.moveToNext() && exact == null) {
          val name = dev.apx.voice.JecWake.plain(c.getString(0).orEmpty())
          val num = c.getString(1)?.replace(" ", "")?.replace("-", "")?.trim().orEmpty()
          if (name.isEmpty() || num.isEmpty()) continue
          when {
            name == want -> exact = num
            starts == null && name.startsWith(want) -> starts = num
            partial == null && want.length >= 3 && name.contains(want) -> partial = num
          }
        }
      }
    } catch (e: Exception) {
      Log.w(TAG, "contacts: $e")
    }
    return exact ?: starts ?: partial
  }

  private fun startTimer(seconds: Int): Outcome {
    val set = Intent(AlarmClock.ACTION_SET_TIMER)
      .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
      .putExtra(AlarmClock.EXTRA_MESSAGE, "JecAgent")
      .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
      context.startActivity(set)
      Outcome(true, "Temporizador puesto: ${CommandRouter.durationText(seconds)}.")
    } catch (e: Exception) {
      Log.w(TAG, "timer: $e")
      try {
        context.startActivity(Intent(AlarmClock.ACTION_SHOW_TIMERS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Outcome(false, "No pude poner el temporizador; te abrí el reloj para que lo pongas.")
      } catch (e2: Exception) {
        Log.w(TAG, "timer: $e2")
        Outcome(false, "No pude abrir el reloj.")
      }
    }
  }

  private fun setAlarm(hour: Int, minute: Int): Outcome {
    val label = String.format(Locale.US, "%d:%02d", hour, minute)
    val set = Intent(AlarmClock.ACTION_SET_ALARM)
      .putExtra(AlarmClock.EXTRA_HOUR, hour)
      .putExtra(AlarmClock.EXTRA_MINUTES, minute)
      .putExtra(AlarmClock.EXTRA_MESSAGE, "JecAgent")
      .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
      context.startActivity(set)
      Outcome(true, "Alarma puesta para las $label.")
    } catch (e: Exception) {
      Log.w(TAG, "alarm: $e")
      try {
        context.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Outcome(false, "No pude poner la alarma; te abrí el reloj para que la pongas.")
      } catch (e2: Exception) {
        Log.w(TAG, "clock: $e2")
        Outcome(false, "No pude abrir el reloj.")
      }
    }
  }

  @SuppressLint("MissingPermission")
  private fun whereAmI(done: (Outcome) -> Unit) {
    val granted = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
      context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    if (!granted) {
      done(Outcome(false, "No tengo permiso de ubicación en este teléfono."))
      return
    }
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
    val last = providers.mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
    val fresh = last.filter { System.currentTimeMillis() - it.time < 5 * 60 * 1000 }.maxByOrNull { it.time }
    if (fresh != null) {
      describe(fresh, done)
      return
    }
    val provider = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
      .firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
    if (provider == null) {
      val stale = last.maxByOrNull { it.time }
      if (stale != null) describe(stale, done)
      else done(Outcome(false, "La ubicación está apagada en este teléfono."))
      return
    }
    requestOnce(lm, provider) { loc ->
      if (loc != null) describe(loc, done)
      else done(Outcome(false, "No pude obtener tu ubicación ahora. Revisa que la ubicación esté encendida."))
    }
  }

  @SuppressLint("MissingPermission")
  private fun requestOnce(lm: LocationManager, provider: String, done: (Location?) -> Unit) {
    val main = Handler(Looper.getMainLooper())
    var settled = false
    val listener = object : LocationListener {
      override fun onLocationChanged(location: Location) {
        if (settled) return
        settled = true
        runCatching { lm.removeUpdates(this) }
        done(location)
      }
      override fun onProviderEnabled(provider: String) {}
      override fun onProviderDisabled(provider: String) {}
      @Deprecated("Deprecated in Java")
      override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
    }
    try {
      lm.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
    } catch (e: Exception) {
      Log.w(TAG, "location: $e")
      done(null)
      return
    }
    main.postDelayed({
      if (settled) return@postDelayed
      settled = true
      runCatching { lm.removeUpdates(listener) }
      done(null)
    }, 9_000)
  }

  private fun describe(loc: Location, done: (Outcome) -> Unit) {
    val coords = String.format(Locale.US, "%.5f, %.5f", loc.latitude, loc.longitude)
    val acc = if (loc.hasAccuracy()) " ±${Math.round(loc.accuracy)} m" else ""
    Thread {
      var place: String? = null
      try {
        if (Geocoder.isPresent()) {
          @Suppress("DEPRECATION")
          val found = Geocoder(context, Locale("es", "ES")).getFromLocation(loc.latitude, loc.longitude, 1)
          place = found?.firstOrNull()?.getAddressLine(0)?.takeIf { it.isNotBlank() }
        }
      } catch (e: Exception) {
        Log.d(TAG, "geocoder: $e")
      }
      val reply = if (place != null) "Estás en $place."
      else "Estás en $coords$acc. Mapa: https://maps.google.com/?q=${loc.latitude},${loc.longitude}"
      done(Outcome(true, reply))
    }.start()
  }

  // ---------------------------------------------------------------- recordatorios y notas

  private fun remind(c: PhoneCommand.Remind): Outcome {
    if (c.at <= System.currentTimeMillis()) return Outcome(false, "Esa hora ya pasó.")
    val r = RemindersStore(context).add(c.text, c.at)
    Reminders.schedule(context, r)
    return Outcome(true, "Listo. Te recuerdo ${whenText(c.at)}: ${c.text}")
  }

  private fun whenText(at: Long): String {
    val cal = Calendar.getInstance().apply { timeInMillis = at }
    val now = Calendar.getInstance()
    val hm = String.format(Locale.US, "%d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
    val tomorrow = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
    return when {
      cal.get(Calendar.YEAR) == now.get(Calendar.YEAR) && cal.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR) ->
        "a las $hm"
      cal.get(Calendar.YEAR) == tomorrow.get(Calendar.YEAR) && cal.get(Calendar.DAY_OF_YEAR) == tomorrow.get(Calendar.DAY_OF_YEAR) ->
        "mañana a las $hm"
      else -> "el ${cal.get(Calendar.DAY_OF_MONTH)}/${cal.get(Calendar.MONTH) + 1} a las $hm"
    }
  }

  private fun addNote(text: String): Outcome {
    NotesStore(context).add(text)
    return Outcome(true, "Anotado: $text")
  }

  private fun readNotes(): Outcome {
    val all = NotesStore(context).all()
    if (all.isEmpty()) return Outcome(true, "No tenés notas.")
    val last = all.takeLast(5)
    val body = last.mapIndexed { i, n -> "${i + 1}) ${n.text}" }.joinToString("\n")
    val head = if (all.size == 1) "Tenés una nota:" else "Tenés ${all.size} notas. Las últimas:"
    return Outcome(true, "$head\n$body")
  }

  private fun deleteLastNote(): Outcome {
    val n = NotesStore(context).removeLast() ?: return Outcome(false, "No tenés notas para borrar.")
    return Outcome(true, "Borré la última nota: ${n.text}")
  }

  // ---------------------------------------------------------------- la pantalla (servicio de accesibilidad)

  private fun noAccessibility(): Outcome = Outcome(
    false,
    "La accesibilidad de JecAgent está apagada. Andá a Ajustes, Accesibilidad y actívala.",
  )

  private fun access(command: PhoneCommand): Outcome {
    val svc = JecAccessService.instance ?: return noAccessibility()
    return when (command) {
      PhoneCommand.ReadScreen -> {
        val text = svc.screenText()
        if (text.isBlank()) Outcome(false, "No pude leer nada en la pantalla.") else Outcome(true, text)
      }
      is PhoneCommand.Tap ->
        if (svc.tap(command.target)) Outcome(true, "Toqué «${command.target}».")
        else Outcome(false, "No encontré «${command.target}» en la pantalla.")
      is PhoneCommand.TypeText ->
        if (svc.typeText(command.text)) Outcome(true, "Escribí: ${command.text}")
        else Outcome(false, "No encontré dónde escribir en la pantalla.")
      is PhoneCommand.ScrollScreen ->
        if (svc.scroll(command.down)) Outcome(true, if (command.down) "Bajé la pantalla." else "Subí la pantalla.")
        else Outcome(false, "No pude desplazar la pantalla.")
      PhoneCommand.GoBack ->
        if (svc.global(AccessibilityService.GLOBAL_ACTION_BACK)) Outcome(true, "Volví atrás.")
        else Outcome(false, "No pude volver atrás.")
      PhoneCommand.GoHome ->
        if (svc.global(AccessibilityService.GLOBAL_ACTION_HOME)) Outcome(true, "Fui al inicio.")
        else Outcome(false, "No pude ir al inicio.")
      PhoneCommand.ReadChat -> readChat()
      else -> Outcome(false, "Eso no es de la pantalla.")
    }
  }

  // ---------------------------------------------------------------- archivos en la carpeta elegida

  private fun noFolder(): Outcome = Outcome(
    false,
    "Todavía no elegí carpeta. Andá a Comandos del teléfono y toca Elegir carpeta.",
  )

  private fun listFiles(): Outcome {
    val fs = FilesStore(context)
    if (fs.tree == null) return noFolder()
    val names = fs.names()
    if (names.isEmpty()) return Outcome(true, "La carpeta ${fs.folderName} está vacía.")
    val shown = names.take(20).joinToString(", ")
    return Outcome(true, "En ${fs.folderName} hay ${names.size} archivos: $shown")
  }

  private fun readFile(name: String): Outcome {
    val fs = FilesStore(context)
    if (fs.tree == null) return noFolder()
    val text = fs.read(name) ?: return Outcome(false, "No encontré el archivo $name en ${fs.folderName}.")
    return Outcome(true, text)
  }

  private fun saveFile(name: String, text: String): Outcome {
    val fs = FilesStore(context)
    if (fs.tree == null) return noFolder()
    val saved = fs.save(name, text) ?: return Outcome(false, "No pude guardar el archivo $name.")
    return Outcome(true, "Guardé $saved en ${fs.folderName}.")
  }

  // ---------------------------------------------------------------- notificaciones y agenda

  private fun readNotifications(): Outcome {
    if (!JecNotifsService.connected() && !JecNotifsService.enabledInSettings(context)) {
      return Outcome(false, "No tengo acceso a las notificaciones. Anda a Ajustes, Acceso a notificaciones, y activa JecAgent.")
    }
    val items = JecNotifsService.current()
    if (items.isEmpty()) return Outcome(true, "No tienes notificaciones.")
    val pm = context.packageManager
    val now = System.currentTimeMillis()
    val lines = items.take(6).mapNotNull { sbn ->
      val extras = sbn.notification.extras ?: return@mapNotNull null
      val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
      val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
        ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
      val body = when {
        title.isNotEmpty() && text.isNotEmpty() -> "${cut(title, 40)}: ${cut(text, 90)}"
        title.isNotEmpty() -> cut(title, 90)
        else -> cut(text, 110)
      }
      if (body.isEmpty()) null else "${appName(sbn.packageName, pm)}, $body (${ago(now - sbn.postTime)})"
    }
    if (lines.isEmpty()) return Outcome(true, "No tienes notificaciones que leer.")
    val head = if (items.size == 1) "Tienes una notificación:" else "Tienes ${items.size} notificaciones. Las últimas:"
    return Outcome(true, "$head\n" + lines.joinToString(".\n"))
  }

  private fun cut(s: String, max: Int): String = if (s.length <= max) s else s.substring(0, max).trimEnd() + "…"

  private fun appName(pkg: String, pm: PackageManager): String = try {
    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
  } catch (e: Exception) {
    pkg
  }

  private fun ago(ms: Long): String = when {
    ms < 60_000 -> "recién"
    ms < 120_000 -> "hace un minuto"
    ms < 3_600_000 -> "hace ${ms / 60_000} minutos"
    ms < 7_200_000 -> "hace una hora"
    ms < 86_400_000 -> "hace ${ms / 3_600_000} horas"
    else -> "hace ${ms / 86_400_000} días"
  }

  /**
   * The calendar: "qué tengo hoy" (day 0), "qué tengo mañana" (1) or "cuál es mi próxima reunión" (-1).
   * Reads the phone's own calendars; nothing is written.
   */
  private fun agenda(day: Int): Outcome {
    if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
      return Outcome(false, "No tengo permiso de calendario. Abre los ajustes de JecAgent, Permisos, y activa Calendario.")
    }
    val now = Calendar.getInstance()
    val from = now.clone() as Calendar
    val to = now.clone() as Calendar
    when (day) {
      1 -> {
        from.add(Calendar.DAY_OF_YEAR, 1)
        from.set(Calendar.HOUR_OF_DAY, 0); from.set(Calendar.MINUTE, 0); from.set(Calendar.SECOND, 0)
        from.set(Calendar.MILLISECOND, 0)
        to.timeInMillis = from.timeInMillis
        to.set(Calendar.HOUR_OF_DAY, 23); to.set(Calendar.MINUTE, 59); to.set(Calendar.SECOND, 59)
      }
      -1 -> to.add(Calendar.DAY_OF_YEAR, 30)
      else -> { to.set(Calendar.HOUR_OF_DAY, 23); to.set(Calendar.MINUTE, 59); to.set(Calendar.SECOND, 59) }
    }
    val events = mutableListOf<String>()
    try {
      val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
        .appendPath(from.timeInMillis.toString()).appendPath(to.timeInMillis.toString()).build()
      val cols = arrayOf(
        CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY,
        CalendarContract.Instances.EVENT_LOCATION,
      )
      val limit = if (day == -1) 1 else 6
      context.contentResolver.query(uri, cols, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
        while (c.moveToNext() && events.size < limit) {
          val title = c.getString(0)?.trim().orEmpty().ifEmpty { "Evento" }
          val begin = c.getLong(1)
          val allDay = c.getInt(2) == 1
          val place = c.getString(3)?.trim().orEmpty()
          val t = Calendar.getInstance().apply { timeInMillis = begin }
          val hm = String.format(Locale.US, "%d:%02d", t.get(Calendar.HOUR_OF_DAY), t.get(Calendar.MINUTE))
          val whenPart = if (allDay) "todo el día: " else "a las $hm: "
          events.add(whenPart + title + if (place.isNotEmpty()) " ($place)" else "")
        }
      }
    } catch (e: Exception) {
      Log.w(TAG, "agenda: $e")
      return Outcome(false, "No pude leer el calendario.")
    }
    val count = if (events.size == 1) "un evento" else "${events.size} eventos"
    return when {
      events.isEmpty() && day == 1 -> Outcome(true, "No tienes eventos mañana.")
      events.isEmpty() && day == -1 -> Outcome(true, "No tienes eventos en los próximos 30 días.")
      events.isEmpty() -> Outcome(true, "No te quedan eventos hoy.")
      day == 1 -> Outcome(true, "Mañana tienes $count: " + events.joinToString("; "))
      day == -1 -> Outcome(true, "Tu próximo evento es " + events[0])
      else -> Outcome(true, "Hoy te quedan $count: " + events.joinToString("; "))
    }
  }

  // ---------------------------------------------------------------- volumen, sonido y modo avión

  private fun volume(c: PhoneCommand.Volume): Outcome {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val stream = AudioManager.STREAM_MUSIC
    val max = am.getStreamMaxVolume(stream)
    val cur = am.getStreamVolume(stream)
    if (max <= 0) return Outcome(false, "No pude leer el volumen.")
    val step = Math.max(1, max / 5)
    val target = when {
      c.level != null -> max * c.level.coerceIn(0, 100) / 100
      c.direction > 0 -> (cur + step).coerceAtMost(max)
      else -> (cur - step).coerceAtLeast(0)
    }
    return try {
      am.setStreamVolume(stream, target, 0)
      val pct = target * 100 / max
      Outcome(true, if (target == 0) "Silencié el sonido." else "Volumen al $pct%.")
    } catch (e: Exception) {
      Log.w(TAG, "volume: $e")
      Outcome(false, "No pude cambiar el volumen.")
    }
  }

  private fun ringer(mode: Int): Outcome {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    // Silenciar o vibrar pide el acceso a "No molestar" del teléfono; el volumen no.
    if (mode != AudioManager.RINGER_MODE_NORMAL && Build.VERSION.SDK_INT >= 23) {
      val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      if (!nm.isNotificationPolicyAccessGranted) {
        return Outcome(
          false,
          "Para silenciar o poner vibrador necesito acceso a No molestar. Tócalo en Comandos del teléfono, o en Ajustes, Sonido y vibración, No molestar, Acceso.",
        )
      }
    }
    return try {
      am.ringerMode = mode
      Outcome(
        true,
        when (mode) {
          AudioManager.RINGER_MODE_SILENT -> "Teléfono en silencio."
          AudioManager.RINGER_MODE_VIBRATE -> "Teléfono en vibrador."
          else -> "Sonido del teléfono activado."
        },
      )
    } catch (e: SecurityException) {
      Log.w(TAG, "ringer: $e")
      Outcome(false, "El teléfono no me dejó cambiar el modo de sonido.")
    } catch (e: Exception) {
      Log.w(TAG, "ringer: $e")
      Outcome(false, "No pude cambiar el modo de sonido.")
    }
  }

  private fun airplane(on: Boolean?): Outcome {
    // Escribir el ajuste del modo avión pide el permiso de ajustes seguros (se da una vez por computadora con adb).
    val granted = context.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED
    if (!granted) {
      return Outcome(
        false,
        "No tengo permiso para cambiar el modo avión. Se me da una vez por computadora; o ábrelo en Ajustes, Conexiones, Modo avión.",
      )
    }
    return try {
      val current = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
      val target = on ?: !current
      Settings.Global.putInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, if (target) 1 else 0)
      try {
        context.sendBroadcast(Intent(Intent.ACTION_AIRPLANE_MODE_CHANGED).putExtra("state", target))
      } catch (e: Exception) {
        Log.d(TAG, "airplane broadcast: $e")
      }
      Outcome(true, if (target) "Modo avión activado." else "Modo avión desactivado.")
    } catch (e: Exception) {
      Log.w(TAG, "airplane: $e")
      Outcome(false, "No pude cambiar el modo avión.")
    }
  }

  // ---------------------------------------------------------------- aviso de notificaciones nuevas

  private fun notifSummary(c: PhoneCommand.NotifSummary): Outcome {
    val store = NotifSummaryStore(context)
    if (!c.on) {
      store.enabled = false
      store.clear()
      return Outcome(true, "Listo. Ya no te aviso de las notificaciones.")
    }
    if (!JecNotifsService.connected() && !JecNotifsService.enabledInSettings(context)) {
      return Outcome(false, "No tengo acceso a las notificaciones. Ve a Ajustes, Acceso a notificaciones, y activa JecAgent.")
    }
    val every = (c.everyMin ?: 5).coerceIn(1, 240)
    store.enabled = true
    store.everyMin = every
    val whenText = when {
      every < 60 -> if (every == 1) "cada minuto" else "cada $every minutos"
      every % 60 == 0 -> {
        val h = every / 60
        if (h == 1) "cada hora" else "cada $h horas"
      }
      else -> "cada $every minutos"
    }
    return Outcome(true, "Listo. Te aviso de las notificaciones nuevas $whenText.")
  }

  // ---------------------------------------------------------------- el chat abierto (WhatsApp, Telegram)

  private fun readChat(): Outcome {
    val svc = JecAccessService.instance ?: return noAccessibility()
    if (svc.chatText() == null) {
      return Outcome(false, "No veo un chat abierto. Abre la conversación en WhatsApp y pídemelo otra vez.")
    }
    val text = svc.chatText().orEmpty()
    if (text.isBlank()) return Outcome(false, "No pude leer mensajes en este chat.")
    return Outcome(true, "En el chat dice: $text")
  }

  private fun replyInChat(text: String, done: (Outcome) -> Unit) {
    val svc = JecAccessService.instance
    if (svc == null) {
      done(noAccessibility())
      return
    }
    if (svc.chatText() == null) {
      done(Outcome(false, "No veo un chat abierto. Abre la conversación en WhatsApp y repítemelo."))
      return
    }
    svc.replyInChat(text) { typed, sent ->
      done(
        when {
          !typed -> Outcome(false, "No encontré dónde escribir en el chat.")
          sent -> Outcome(true, "Respondí en el chat: $text")
          else -> Outcome(false, "Escribí el mensaje pero no encontré el botón Enviar. Está en la caja, revísalo.")
        },
      )
    }
  }

  /**
   * "busca a mamá en WhatsApp": si no hay un chat abierto abre la app pedida (o WhatsApp) y después busca la
   * conversación adentro con accesibilidad (lupa, nombre, tocar el resultado). No escribe ni manda nada.
   */
  private fun searchChat(c: PhoneCommand.SearchChat, done: (Outcome) -> Unit) {
    val main = Handler(Looper.getMainLooper())
    val svc = JecAccessService.instance ?: return done(noAccessibility())
    val pk = JecAccessService.currentPackage
    fun look() {
      svc.findChat(c.who) { ok -> done(searchChatOutcome(c, ok)) }
    }
    if (pk in JecAccessService.CHAT_PACKAGES) {
      look()
      return
    }
    val out = openApp(c.app ?: PhoneApp.WHATSAPP)
    if (!out.ok) return done(out)
    main.postDelayed({ look() }, 2200)
  }

  private fun searchChatOutcome(c: PhoneCommand.SearchChat, ok: Boolean): Outcome =
    if (ok) Outcome(true, "Listo, abrí el chat de ${c.who}.")
    else Outcome(false, "Abrí la app pero no encontré el chat de ${c.who}. ¿Lo busco y te digo qué toco?")

  private fun tapAtNow(c: PhoneCommand.TapAt): Outcome {
    val svc = JecAccessService.instance ?: return noAccessibility()
    return if (svc.tapAt(c.x, c.y)) Outcome(true, "Toqué en ${c.x}, ${c.y}.")
    else Outcome(false, "No pude tocar ahí.")
  }

  companion object {
    const val TAG = "jec-commands"
  }
}
