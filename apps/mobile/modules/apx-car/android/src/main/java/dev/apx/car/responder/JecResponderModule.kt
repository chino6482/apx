package dev.apx.car.responder

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import dev.apx.car.ApxCarListener
import expo.modules.kotlin.Promise
import expo.modules.kotlin.exception.Exceptions
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

/**
 * The JS side of "Respuestas JEC" (src/responder/native.ts): the settings, a try-out with the same engine as a real
 * message, and the notification access Android needs for the listener to see WhatsApp.
 */
class JecResponderModule : Module() {
  private val context: Context
    get() = appContext.reactContext?.applicationContext ?: throw Exceptions.ReactContextLost()

  override fun definition() = ModuleDefinition {
    Name("JecResponder")

    AsyncFunction("getConfig") {
      val store = JecReplyStore(context)
      store.snapshot() + mapOf("listener" to hasAccess(context))
    }

    AsyncFunction("setConfig") { values: Map<String, Any?> ->
      JecReplyStore(context).update(values)
      JecReplyNotify.ensureChannels(context)
    }

    AsyncFunction("test") { text: String, promise: Promise ->
      JecReplyEngine.generate(context, text.trim()) { outcome ->
        promise.resolve(
          mapOf(
            "ok" to outcome.ok,
            "reply" to outcome.reply,
            "error" to outcome.error,
            "silent" to outcome.silent,
          ),
        )
      }
    }

    AsyncFunction("isNotificationAccess") { hasAccess(context) }

    AsyncFunction("openNotificationAccess") {
      val app = context
      val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
          Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
          ComponentName(app, ApxCarListener::class.java).flattenToString(),
        )
      } else {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
      }
      intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      try {
        app.startActivity(intent)
      } catch (_: RuntimeException) {
        app.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
      }
    }
  }

  /** The owner granted this app access to notifications (the listener ApxCarListener runs under it). */
  private fun hasAccess(context: Context): Boolean =
    NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
}
