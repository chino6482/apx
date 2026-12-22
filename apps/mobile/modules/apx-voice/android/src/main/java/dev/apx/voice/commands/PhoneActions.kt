package dev.apx.voice.commands

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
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
      // La pantalla se lee y se toca en el hilo principal, como pide Android.
      is PhoneCommand.ReadScreen, is PhoneCommand.Tap, is PhoneCommand.TypeText, is PhoneCommand.ScrollScreen,
      PhoneCommand.GoBack, PhoneCommand.GoHome -> Handler(Looper.getMainLooper()).post {
        val out = try {
          access(command)
        } catch (e: Exception) {
          Log.w(TAG, "accessibility: $e")
          Outcome(false, "No pude hacerlo en la pantalla.")
        }
        done(out)
      }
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
    is PhoneCommand.ReadScreen, is PhoneCommand.Tap, is PhoneCommand.TypeText, is PhoneCommand.ScrollScreen,
    PhoneCommand.GoBack, PhoneCommand.GoHome -> access(command)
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
    val number = cmd.number
      ?: return Outcome(
        false,
        "No puedo buscar contactos por nombre en esta versión: no tengo permiso de contactos. " +
          "Dime el número y te lo abro en el marcador.",
      )
    return try {
      // ACTION_DIAL only opens the dialer with the number typed: the owner taps call, the phone never calls by itself.
      context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
      Outcome(true, "Te abrí el marcador con el número $number. Toca llamar para marcar.")
    } catch (e: Exception) {
      Log.w(TAG, "dial: $e")
      Outcome(false, "No pude abrir el marcador.")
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

  companion object {
    const val TAG = "jec-commands"
  }
}
