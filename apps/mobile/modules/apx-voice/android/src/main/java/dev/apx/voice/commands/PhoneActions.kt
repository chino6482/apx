package dev.apx.voice.commands

import android.Manifest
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

  companion object {
    const val TAG = "jec-commands"
  }
}
