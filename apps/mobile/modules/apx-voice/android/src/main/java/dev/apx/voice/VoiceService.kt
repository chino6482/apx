package dev.apx.voice

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import android.util.Base64
import android.util.Log
import dev.apx.voice.commands.CommandReplies
import dev.apx.voice.commands.LocalVoice
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Keeps the voice alive with the app closed: listens for its name (when the owner turned that on) and carries the call
 * it opens, from the lock screen too. A foreground service, so the system shows the microphone is in use.
 */
class VoiceService : Service() {
  private val main = Handler(Looper.getMainLooper())
  private val work = Executors.newSingleThreadExecutor()
  private lateinit var settings: Settings
  private var wake: WakeListener? = null
  @Volatile private var call: CallSession? = null
  /** La llamada rápida: saludo, orden y respuesta en el teléfono, sin pasar por la PC. */
  @Volatile private var fast: FastCall? = null
  @Volatile private var callFromWake = false
  private var lock: PowerManager.WakeLock? = null
  @Volatile private var checking = false
  private var lastCheck = 0L
  private val starts = VoiceStartGate()
  private var pending: VoiceStartGate.Ticket? = null
  /**
   * Cada pocos segundos: si debe estar escuchando y el micrófono se le perdió (lo tomó otra app, una llamada, el
   * reconocedor de Google al terminar), levanta el oído otra vez. Antes había que apagar y encender el interruptor.
   */
  private val keeper = object : Runnable {
    override fun run() {
      if (settings.wake && call == null && fast == null && pending == null && wake?.running() != true) {
        Log.i(TAG, "wake keeper: relistening")
        listen()
      }
      main.postDelayed(this, 4000)
    }
  }


  override fun onBind(intent: Intent?): IBinder? = null

  override fun onCreate() {
    super.onCreate()
    settings = Settings(this)
    channels()
    current = this
    main.postDelayed(keeper, 4000)
  }

  override fun onDestroy() {
    starts.close()
    main.removeCallbacksAndMessages(null)
    current = null
    wake?.stop()
    call?.hangUp()
    lock?.let { if (it.isHeld) it.release() }
    work.shutdownNow()
    VoiceState.set(phase = "off")
    super.onDestroy()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (!foreground()) {
      stopSelf()
      return START_NOT_STICKY
    }
    when (intent?.action) {
      ACTION_CALL -> startCall(intent.getStringExtra("mode") ?: "call", intent.getStringExtra("agent"),
        intent.getStringExtra("thread"), intent.getBooleanExtra("full", true))
      ACTION_HANGUP -> hangUp()
      ACTION_STOP_WAKE -> {
        settings.wake = false
        stopWake()
      }
      else -> settle()
    }
    return START_STICKY
  }

  /** Listening for its name when it should, between calls; nothing to do and the service goes. */
  private fun settle() {
    if (!starts.valid(starts.ticket())) return
    // Una llamada por el núcleo necesita la PC; el despertar y la llamada rápida no.
    if (!settings.paired() && call != null) {
      starts.cancel()
      call?.hangUp()
    }
    if (call != null || fast != null || pending?.let { starts.valid(it) } == true) return
    // El despertar es del teléfono: escucha aunque la PC esté apagada o la app no esté emparejada.
    if (settings.wake) {
      listen()
      notify(notification(false))
    } else {
      starts.cancelWake()
      main.removeCallbacks(warm)
      wake?.stop()
      wake = null
      VoiceState.set(phase = "off")
      stopForeground(STOP_FOREGROUND_REMOVE)
      stopSelf()
    }
  }

  private fun listen() {
    if (wake?.running() == true) return
    if (lock == null) {
      lock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "apx:voice-wake").apply { setReferenceCounted(false) }
    }
    lock?.acquire(12 * 60 * 60 * 1000L)
    wake = WakeListener { clip, ms -> check(clip, ms) }.also { it.start() }
    VoiceState.set(phase = "wake")
    // El oído offline (Vosk) se carga una vez; mientras tanto los clips se descartan sin romper nada.
    LocalStt.ensure(this)
    // La voz offline (Piper) también se deja cargando: para cuando llegue la primera frase ya está lista.
    OfflineVoice.ensure(this)
    main.removeCallbacks(warm)
    main.post(warm)
  }

  /**
   * Lo que se hace de vez en cuando mientras escucha, sin tocar el micrófono: si la PC está, baja la memoria del
   * superagente y entrega lo que quedó en la cola (mensajes para Pino y notas) cuando estuvo apagada.
   */
  private val warm: Runnable = object : Runnable {
    override fun run() {
      if (wake?.running() != true) return
      val ticket = starts.ticket(wake = true)
      work.execute {
        if (!starts.valid(ticket) || !settings.wake) return@execute
        val core = JecLocal.coreOf(this@VoiceService) ?: return@execute
        try { MemorySync.refresh(this@VoiceService, core) } catch (_: Exception) {}
        try {
          val sent = Outbox.flush(this@VoiceService, core)
          if (sent > 0 && fast == null && call == null) {
            CommandReplies.notify(this@VoiceService, "Listo, le pasé a Pino lo que dejaste anotado.")
          }
        } catch (_: Exception) {}
      }
      main.postDelayed(this, 2 * 60 * 1000L)
    }
  }

  /**
   * ¿El clip que se oyó fue su nombre? Se decide en el teléfono con el modelo offline (Vosk): la PC ya no está en el
   * medio, así que "Jec" despierta con la computadora apagada y sin internet, en menos de un segundo.
   */
  private fun check(clip: ByteArray, ms: Int) {
    val now = System.currentTimeMillis()
    if (checking || now - lastCheck < 700 || call != null || fast != null || !settings.wake) return
    checking = true
    lastCheck = now
    work.execute {
      try {
        val model = LocalStt.model
        if (model == null) {
          if (!LocalStt.loading) LocalStt.ensure(this@VoiceService)
          return@execute
        }
        // La gramatica de solo nombres no aporta con el modelo chico (devuelve ): va el texto normal.
        val text = LocalStt.textOfWav(clip)
        val jec = JecWake.matches(text)
        val denied = JecWake.denied(text)
        Log.d(TAG, "wake local ${ms}ms: text=\"$text\" jec=${jec ?: "-"} denied=$denied")
        if (jec != null && !denied) {
          val quick = FastCall.canRun(this@VoiceService)
          main.post {
            if (!settings.wake) return@post
            if (quick) startFast() else startCall("quick", null, null, false, greet = true, prepared = null)
          }
        }
      } catch (e: Exception) {
        Log.d(TAG, "wake check failed: $e")
      } finally {
        checking = false
      }
    }
  }

  /**
   * La llamada rápida que abre el nombre dicho: el teléfono saluda, escucha con su reconocimiento de voz y contesta
   * con el modelo guardado en la app; los comandos del teléfono los hace él mismo y lo que es para Pino se le manda.
   */
  private fun startFast() {
    if (call != null || fast != null) return settle()
    if (!settings.wake) return settle()
    starts.cancel()
    val ticket = starts.ticket(wake = true)
    pending = ticket
    wake?.stop()
    wake = null
    main.removeCallbacks(warm)
    notify(notification(true))
    show(false)
    // El escucha del nombre suelta el micrófono antes de que el reconocedor lo tome.
    main.postDelayed({
      starts.run(ticket) {
        pending = null
        if (!settings.wake) return@run
        var started: FastCall? = null
        val fc = FastCall(this, settings) { reason ->
          main.post {
            if (fast === started) fast = null
            Log.i(TAG, "back from the fast call: $reason")
            main.postDelayed({ if (call == null && fast == null) settle() }, 700)
          }
        }
        started = fc
        fast = fc
        fc.start()
      }
    }, 250)
  }

  private fun startCall(mode: String, agent: String?, thread: String?, full: Boolean, greet: Boolean = false, prepared: ByteArray? = null) {
    if (call != null) {
      show(full)
      return
    }
    fast?.cancel()
    if (!settings.paired() || (greet && !settings.wake)) return settle()
    starts.cancel()
    val ticket = starts.ticket(wake = greet)
    pending = ticket
    wake?.stop()
    wake = null
    main.removeCallbacks(warm)
    notify(notification(true))
    show(full)
    // The wake listener lets go of the microphone before the call takes it.
    main.postDelayed({
      starts.run(ticket) {
        pending = null
        if (!settings.paired() || (greet && !settings.wake)) return@run
        val greeting = if (greet) prepared else null
        callFromWake = greet
        // Comandos del teléfono: una frase que el teléfono reconoce como suya (linterna, batería, hora, alarma…)
        // la hace él y contesta; lo demás sigue al agente como siempre. Con el interruptor apagado no toma nada.
        val local = LocalHook({ LocalVoice.matches(it) }, { LocalVoice.handle(this, it) })
        call = CallSession(this, Core(settings.url, settings.token), mode, agent, thread, greeting, local) { reason ->
          main.post {
            call = null
            Log.i(TAG, "back from the call: $reason")
            main.postDelayed({ if (call == null) settle() }, 700)
          }
        }.also { it.start() }
      }
    }, 250)
  }

  /** The call's screen: a floating card for a request said by name, the phone-call screen otherwise. */
  private fun show(full: Boolean) {
    val i = Intent(this, CallActivity::class.java)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
      .putExtra("full", full)
    val front = ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }.importance <=
      ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    val canPop = front || Build.VERSION.SDK_INT < 23 || AndroidSettings.canDrawOverlays(this) || CallActivity.visible
    if (canPop) {
      try {
        startActivity(i)
        return
      } catch (e: Exception) {
        Log.w(TAG, "call screen: $e")
      }
    }
    // Without "display over other apps" the system lets a full-screen notice open it (always on the lock screen).
    val pi = PendingIntent.getActivity(this, 2, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val n = Notification.Builder(this, CHANNEL_CALL)
      .setSmallIcon(R.drawable.apx_voice_phone)
      .setContentTitle(settings.agentName.ifEmpty { "APX" })
      .setContentText(settings.label("listening", "Listening…"))
      .setCategory(Notification.CATEGORY_CALL)
      .setFullScreenIntent(pi, true)
      .setContentIntent(pi)
      .setAutoCancel(true)
      .build()
    (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(ID_POP, n)
  }

  private fun foreground(): Boolean = try {
    val n = notification(call != null || fast != null)
    if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
    else startForeground(ID, n)
    true
  } catch (e: Exception) {
    // Android lets a microphone service start only while the app is on screen.
    Log.w(TAG, "foreground: $e")
    false
  }

  private fun notify(n: Notification) = (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(ID, n)

  private fun notification(inCall: Boolean): Notification {
    val open = packageManager.getLaunchIntentForPackage(packageName)
      ?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) }
    val name = settings.agentName.ifEmpty { "APX" }
    val b = Notification.Builder(this, CHANNEL)
      .setSmallIcon(if (inCall) R.drawable.apx_voice_phone else R.drawable.apx_voice_mic)
      .setOngoing(true)
      .setContentIntent(open)
      .setContentTitle(if (inCall) settings.label("inCallTitle", "Talking with {name}").replace("{name}", name)
        else settings.label("wakeTitle", "Say \"ok {name}\"").replace("{name}", name))
      .setContentText(if (inCall) settings.label("inCallText", "By voice") else settings.label("wakeText", "Listening for its name"))
    val action = if (inCall) ACTION_HANGUP else ACTION_STOP_WAKE
    val pi = PendingIntent.getService(this, if (inCall) 1 else 3, Intent(this, VoiceService::class.java).setAction(action),
      PendingIntent.FLAG_IMMUTABLE)
    b.addAction(Notification.Action.Builder(null, if (inCall) settings.label("hangUp", "Hang up")
      else settings.label("stopWake", "Stop listening"), pi).build())
    return b.build()
  }

  private fun channels() {
    val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
    nm.createNotificationChannel(NotificationChannel(CHANNEL, settings.label("channel", "Voice"), NotificationManager.IMPORTANCE_LOW))
    nm.createNotificationChannel(NotificationChannel(CHANNEL_CALL, settings.label("channelCall", "Voice requests"),
      NotificationManager.IMPORTANCE_HIGH))
  }

  fun stopWake() {
    starts.cancelWake()
    fast?.cancel()
    if (callFromWake) call?.cancelPendingStart()
    main.post {
      wake?.stop()
      wake = null
      main.removeCallbacks(warm)
      settle()
    }
  }

  fun hangUp() {
    starts.cancel()
    fast?.cancel()
    call?.hangUp()
    main.post {
      settle()
    }
  }

  fun forget() {
    starts.close()
    fast?.cancel()
    call?.hangUp()
    main.post {
      main.removeCallbacksAndMessages(null)
      wake?.stop()
      call?.hangUp()
      stopSelf()
    }
  }
  fun mute(on: Boolean) = call?.setMuted(on)

  companion object {
    const val TAG = "apx-voice"
    const val ACTION_CALL = "dev.apx.voice.CALL"
    const val ACTION_HANGUP = "dev.apx.voice.HANGUP"
    const val ACTION_STOP_WAKE = "dev.apx.voice.STOP_WAKE"
    const val CHANNEL = "apx-voice"
    const val CHANNEL_CALL = "apx-voice-call"
    const val ID = 7441
    const val ID_POP = 7442
    @Volatile var current: VoiceService? = null

    fun start(context: Context, intent: Intent = Intent(context, VoiceService::class.java)) {
      context.startForegroundService(intent.setClass(context, VoiceService::class.java))
    }
  }
}
