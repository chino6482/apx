package dev.apx.voice.commands

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import dev.apx.voice.VoiceModelStore
import expo.modules.kotlin.Promise
import expo.modules.kotlin.exception.Exceptions
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

/**
 * The JS side of "Comandos del teléfono" (src/commands/native.ts): the general switch, the last command the phone
 * took, the try-out box that runs a typed command for real, and what the phone needs to do the rest: the
 * accessibility service, the files folder and the reminders/notes that are kept.
 */
class JecCommandsModule : Module() {
  private val context: Context
    get() = appContext.reactContext?.applicationContext ?: throw Exceptions.ReactContextLost()

  private var folderPromise: Promise? = null

  override fun definition() = ModuleDefinition {
    Name("JecCommands")

    AsyncFunction("getConfig") {
      CommandsStore(context).snapshot()
    }

    AsyncFunction("setConfig") { values: Map<String, Any?> ->
      val enabled = values["enabled"]
      if (enabled is Boolean) CommandsStore(context).enabled = enabled
    }

    AsyncFunction("test") { text: String, promise: Promise ->
      LocalVoice.test(context, text) { result -> promise.resolve(result) }
    }

    AsyncFunction("getAgentStatus") {
      val eyes = VoiceModelStore.eyes(context)
      val eyesKey = eyes.apiKey
      mapOf<String, Any>(
        "accessibility" to (JecAccessService.instance != null),
        "accessibilityOn" to JecAccessService.enabledInSettings(context),
        "notes" to NotesStore(context).all().size,
        "reminders" to RemindersStore(context).all().size,
        "folder" to FilesStore(context).folderName,
        "exactAlarms" to Reminders.canExact(context),
        "notifications" to JecNotifsService.connected(),
        "notificationAccess" to JecNotifsService.enabledInSettings(context),
        "contacts" to granted(android.Manifest.permission.READ_CONTACTS),
        "calendar" to granted(android.Manifest.permission.READ_CALENDAR),
        "dnd" to dndGranted(),
        "airplane" to granted(android.Manifest.permission.WRITE_SECURE_SETTINGS),
        "summary" to NotifSummaryStore(context).enabled,
        "summaryEvery" to NotifSummaryStore(context).everyMin,
        "vision" to eyesKey.isNotEmpty(),
        "visionHint" to (if (eyesKey.length >= 8) eyesKey.takeLast(4) else ""),
      )
    }

    /** La clave de Gemini solo para los ojos (ver la pantalla). Nunca sale de vuelta hacia la pantalla. */
    AsyncFunction("setVisionKey") { key: String ->
      VoiceModelStore.saveVisionKey(context, key)
    }

    /** Ajustes > No molestar > Acceso: ahí se permite silenciar y poner el teléfono en vibrador. */
    AsyncFunction("openDndAccessSettings") {
      if (Build.VERSION.SDK_INT >= 23) {
        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
      }
    }

    /** Ajustes > Acceso a notificaciones: ahí se enciende JecAgent para leer las notificaciones cuando se lo pida. */
    AsyncFunction("openNotificationAccessSettings") {
      context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** La ficha de JecAgent en Ajustes: ahí están los permisos de Contactos y Calendario. */
    AsyncFunction("openAppSettings") {
      val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
      context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    AsyncFunction("openAccessibilitySettings") {
      context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    AsyncFunction("openExactAlarmSettings") {
      val intent = if (Build.VERSION.SDK_INT >= 31) {
        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + context.packageName))
      } else {
        Intent(Settings.ACTION_SETTINGS)
      }
      context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** The system picker: the owner chooses one folder; JecAgent keeps read/write inside it. */
    AsyncFunction("pickFolder") { promise: Promise ->
      val activity = appContext.currentActivity
      if (activity == null) {
        promise.resolve(mapOf("ok" to false, "folder" to ""))
        return@AsyncFunction
      }
      folderPromise?.resolve(mapOf("ok" to false, "folder" to ""))
      folderPromise = promise
      val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
          Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
      )
      try {
        @Suppress("DEPRECATION")
        activity.startActivityForResult(intent, FOLDER_REQUEST)
      } catch (e: Exception) {
        Log.w(PhoneActions.TAG, "pick folder: $e")
        folderPromise = null
        promise.resolve(mapOf("ok" to false, "folder" to ""))
      }
    }

    OnActivityResult { _, payload ->
      if (payload.requestCode != FOLDER_REQUEST) return@OnActivityResult
      val promise = folderPromise ?: return@OnActivityResult
      folderPromise = null
      val uri = payload.data?.data
      if (payload.resultCode != Activity.RESULT_OK || uri == null) {
        promise.resolve(mapOf("ok" to false, "folder" to ""))
        return@OnActivityResult
      }
      try {
        context.contentResolver.takePersistableUriPermission(
          uri,
          Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
      } catch (e: Exception) {
        Log.w(PhoneActions.TAG, "folder permission: $e")
      }
      FilesStore(context).tree = uri
      promise.resolve(mapOf("ok" to true, "folder" to FilesStore(context).folderName))
    }
  }

  private fun granted(permission: String): Boolean =
    context.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED

  /** Whether the owner gave JecAgent access to Do Not Disturb (to silence or vibrate the phone). */
  private fun dndGranted(): Boolean = try {
    if (Build.VERSION.SDK_INT < 23) true
    else (context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).isNotificationPolicyAccessGranted
  } catch (e: Exception) {
    false
  }

  companion object {
    private const val FOLDER_REQUEST = 7421
  }
}
