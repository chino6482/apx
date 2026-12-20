package dev.apx.car.responder

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.util.Log
import dev.apx.car.ApxCarListener
import dev.apx.car.R

/**
 * Sends a reply into WhatsApp the way the phone's own reply button does: through the RemoteInput of the chat's current
 * notification. Nothing is typed into another app and no accessibility service is used.
 *
 * If the chat's notification is gone (the owner opened WhatsApp and read it), there is nothing to reply into: that is
 * reported as "WhatsApp ya está abierto, no envié" and nothing is sent.
 */
object JecReplySender {
  private const val TAG = "JecReply"

  /** null when it went out; otherwise what went wrong, in words for the owner. */
  fun send(context: Context, packageName: String, chatTitle: String, chatKey: String, text: String): String? {
    val app = context.applicationContext
    val listener = ApxCarListener.current() ?: return app.getString(R.string.jec_whatsapp_open)
    val active = listener.activeItems() ?: return app.getString(R.string.jec_whatsapp_open)
    val wanted = JecReplyMemory.norm(chatTitle)
    var target: StatusBarNotification? = null
    for (item in active) {
      if (item.packageName != packageName) continue
      if (JecReplyMemory.norm(titleOf(item)) != wanted) continue
      if (replyAction(item) == null) continue
      if (target == null || item.postTime > target.postTime) target = item
    }
    val item = target ?: return app.getString(R.string.jec_whatsapp_open)
    val action = replyAction(item) ?: return app.getString(R.string.jec_whatsapp_open)
    val inputs = action.remoteInputs?.filterNotNull().orEmpty()
    val input = inputs.firstOrNull { it.allowFreeFormInput } ?: inputs.firstOrNull()
      ?: return app.getString(R.string.jec_whatsapp_open)
    val resultKey = input.resultKey
    val fill = Intent()
    val results = Bundle().apply { putCharSequence(resultKey, text) }
    RemoteInput.addResultsToIntent(arrayOf(input), fill, results)
    return try {
      action.actionIntent.send(app, 0, fill)
      // Names and texts never go to the log: only that something was sent.
      Log.i(TAG, "reply sent through the chat notification")
      JecReplyMemory.rememberSent(chatKey, text)
      null
    } catch (error: SecurityException) {
      Log.w(TAG, "send refused: SecurityException")
      app.getString(R.string.jec_send_failed, error.javaClass.simpleName)
    } catch (error: RuntimeException) {
      // Includes PendingIntent.CanceledException and the immutable-intent refusal of Android 12+.
      Log.w(TAG, "send failed: ${error.javaClass.simpleName}")
      app.getString(R.string.jec_send_failed, error.javaClass.simpleName)
    }
  }

  private fun titleOf(item: StatusBarNotification): String =
    item.notification.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()

  /** The notification's reply action: one that carries a RemoteInput the system can fill in. */
  private fun replyAction(item: StatusBarNotification): Notification.Action? {
    val actions = item.notification.actions ?: return null
    val usable = actions.filter { action ->
      action.actionIntent != null && action.remoteInputs?.any { it != null } == true
    }
    return usable.firstOrNull { action -> action.remoteInputs?.any { it?.allowFreeFormInput == true } == true }
      ?: usable.firstOrNull()
  }
}
