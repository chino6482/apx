package dev.apx.car.responder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import dev.apx.car.CarNotifications
import dev.apx.car.R

/**
 * The responder's notifications: the draft (a heads-up with Enviar / Editar / Descartar), what was sent, and what
 * went wrong. Its own channels, apart from car mode's, so turning one off never silences the other.
 */
object JecReplyNotify {
  /** Drafts: important, vibrates, no sound (same recipe as the car alerts: One UI drops a silent, still channel). */
  const val CHANNEL = "jec_reply"
  /** Sent confirmations and failures: low, quiet, no heads-up. */
  const val INFO_CHANNEL = "jec_reply_info"
  /** The RemoteInput of the draft's "Editar": what the owner typed comes back under this key. */
  const val KEY_EDIT = "jec_reply_edit"
  // Notification ids of our own: car mode uses 7200-7899 (trip, conversation, alerts).
  private const val DRAFT_BASE = 8100
  private const val INFO_BASE = 8300
  private const val DRAFT_SLOTS = 100
  private const val INFO_SLOTS = 100

  fun ensureChannels(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    val drafts = NotificationChannel(
      CHANNEL,
      context.getString(R.string.jec_reply_channel),
      NotificationManager.IMPORTANCE_HIGH,
    ).apply {
      description = context.getString(R.string.jec_reply_channel_description)
      setSound(null, null)
      enableVibration(true)
      vibrationPattern = longArrayOf(0, 250)
      lockscreenVisibility = Notification.VISIBILITY_PUBLIC
    }
    val info = NotificationChannel(
      INFO_CHANNEL,
      context.getString(R.string.jec_info_channel),
      NotificationManager.IMPORTANCE_LOW,
    ).apply {
      description = context.getString(R.string.jec_info_channel_description)
      setSound(null, null)
      enableVibration(false)
    }
    manager.createNotificationChannel(drafts)
    manager.createNotificationChannel(info)
  }

  fun draftId(chatKey: String): Int = DRAFT_BASE + Math.floorMod(chatKey.hashCode(), DRAFT_SLOTS)

  private fun infoId(chatKey: String, error: Boolean): Int =
    INFO_BASE + Math.floorMod(chatKey.hashCode() + if (error) 37 else 0, INFO_SLOTS)

  fun cancelDraft(context: Context, id: Int) {
    NotificationManagerCompat.from(context).cancel(id)
  }

  /** "Borrador para <Nombre>": the text, with Enviar, Editar (inline text field) and Descartar. */
  fun showDraft(context: Context, chatKey: String, chatTitle: String, packageName: String, text: String) {
    ensureChannels(context)
    val id = draftId(chatKey)
    val send = actionIntent(context, JecReplyReceiver.ACTION_SEND, id * 10 + 1, chatKey, chatTitle, packageName, text)
    val discard = actionIntent(
      context, JecReplyReceiver.ACTION_DISCARD, id * 10 + 3, chatKey, chatTitle, packageName, "",
    )
    // Mutable: the system fills in what the owner types in the reply field.
    val edit = PendingIntent.getBroadcast(
      context,
      id * 10 + 2,
      JecReplyReceiver.intent(context, JecReplyReceiver.ACTION_EDIT, chatKey, chatTitle, packageName, text),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )
    val editInput = RemoteInput.Builder(KEY_EDIT).setLabel(context.getString(R.string.jec_edit_label)).build()
    val editAction = NotificationCompat.Action.Builder(0, context.getString(R.string.jec_action_edit), edit)
      .addRemoteInput(editInput)
      .setAllowGeneratedReplies(false)
      .setShowsUserInterface(false)
      .build()
    val notification = NotificationCompat.Builder(context, CHANNEL)
      .setSmallIcon(R.drawable.ic_apx_car)
      .setContentTitle(context.getString(R.string.jec_draft_title, chatTitle))
      .setContentText(text)
      .setStyle(NotificationCompat.BigTextStyle().bigText(text))
      .setCategory(NotificationCompat.CATEGORY_MESSAGE)
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
      .setAutoCancel(true)
      .setContentIntent(CarNotifications.openApp(context, id))
      .addAction(0, context.getString(R.string.jec_action_send), send)
      .addAction(editAction)
      .addAction(0, context.getString(R.string.jec_action_discard), discard)
      .build()
    CarNotifications.notify(context, id, notification)
  }

  /** Quiet confirmation of what went out: "Respondí a <Nombre>" with the text. */
  fun showSent(context: Context, chatKey: String, chatTitle: String, text: String) {
    ensureChannels(context)
    val id = infoId(chatKey, error = false)
    val notification = NotificationCompat.Builder(context, INFO_CHANNEL)
      .setSmallIcon(R.drawable.ic_apx_car)
      .setContentTitle(context.getString(R.string.jec_sent_title, chatTitle))
      .setContentText(text)
      .setStyle(NotificationCompat.BigTextStyle().bigText(text))
      .setCategory(NotificationCompat.CATEGORY_STATUS)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setSilent(true)
      .setAutoCancel(true)
      .setContentIntent(CarNotifications.openApp(context, id))
      .build()
    NotificationManagerCompat.from(context).notify(id, notification)
  }

  /** A quiet notice when no reply could be written or sent. Nothing was sent to WhatsApp in that case. */
  fun showError(context: Context, chatKey: String, chatTitle: String, error: String, sendFailure: Boolean = false) {
    ensureChannels(context)
    val id = infoId(chatKey, error = true)
    val title =
      if (sendFailure) context.getString(R.string.jec_error_send, chatTitle)
      else context.getString(R.string.jec_error_generate)
    val detail = if (chatTitle.isBlank()) error else "$chatTitle · $error"
    val notification = NotificationCompat.Builder(context, INFO_CHANNEL)
      .setSmallIcon(R.drawable.ic_apx_car)
      .setContentTitle(title)
      .setContentText(detail)
      .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
      .setCategory(NotificationCompat.CATEGORY_ERROR)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setSilent(true)
      .setAutoCancel(true)
      .setContentIntent(CarNotifications.openApp(context, id))
      .build()
    NotificationManagerCompat.from(context).notify(id, notification)
  }

  private fun actionIntent(
    context: Context,
    action: String,
    requestCode: Int,
    chatKey: String,
    chatTitle: String,
    packageName: String,
    text: String,
  ): PendingIntent = PendingIntent.getBroadcast(
    context,
    requestCode,
    JecReplyReceiver.intent(context, action, chatKey, chatTitle, packageName, text),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
  )
}
