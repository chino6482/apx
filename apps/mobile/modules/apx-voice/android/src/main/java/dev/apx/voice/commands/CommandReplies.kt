package dev.apx.voice.commands

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.util.Log
import dev.apx.voice.OfflineVoice
import dev.apx.voice.R
import java.util.Locale

/** How a phone command answers: said aloud (the offline voice of the app, or the phone's own) and left as a notice in the shade. */
object CommandReplies {
  private const val CHANNEL = "jec-commands"
  private const val ID = 7443

  fun notify(context: Context, reply: String) {
    try {
      val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Comandos del teléfono", NotificationManager.IMPORTANCE_DEFAULT))
      }
      val n = Notification.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.apx_voice_mic)
        .setContentTitle("JecAgent")
        .setContentText(reply)
        .setStyle(Notification.BigTextStyle().bigText(reply))
        .setAutoCancel(true)
        .build()
      nm.notify(ID, n)
    } catch (e: Exception) {
      Log.w(PhoneActions.TAG, "notice: $e")
    }
  }

  /** Hasta cuándo debería estar sonando la última respuesta (así el oído no se oye a sí mismo). */
  @Volatile private var speakingUntil = 0L
  fun speaking(): Boolean = android.os.SystemClock.uptimeMillis() < speakingUntil

  fun speak(context: Context, reply: String) {
    try {
      speakingUntil = android.os.SystemClock.uptimeMillis() + 700L + reply.length * 120L
      val main = Handler(Looper.getMainLooper())
      // A moment after the call ends, so its audio line is back to normal before the phone's own voice speaks.
      main.postDelayed({
        // 1. La voz offline de la app (Piper, dentro del teléfono): sin internet y con la PC apagada.
        if (OfflineVoice.ready() && OfflineVoice.speak(reply)) return@postDelayed
        // 2. Si todavía no está lista, la voz del sistema (y de paso se pide cargar la offline para la próxima).
        OfflineVoice.ensure(context)
        var tts: TextToSpeech? = null
        tts = TextToSpeech(context.applicationContext) { status ->
          val engine = tts
          if (engine == null || status != TextToSpeech.SUCCESS) {
            Log.w(PhoneActions.TAG, "tts not ready: $status")
            return@TextToSpeech
          }
          val es = engine.setLanguage(Locale.forLanguageTag("es-ES"))
          if (es == TextToSpeech.LANG_MISSING_DATA || es == TextToSpeech.LANG_NOT_SUPPORTED) engine.setLanguage(Locale.getDefault())
          engine.speak(reply, TextToSpeech.QUEUE_FLUSH, null, "jec-command")
        }
        // The engine is released once the sentence had time to be spoken.
        main.postDelayed({ runCatching { tts?.shutdown() } }, 20_000)
      }, 600)
    } catch (e: Exception) {
      Log.w(PhoneActions.TAG, "tts: $e")
    }
  }
}
