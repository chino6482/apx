package dev.apx.car.responder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput

/**
 * The draft notification's buttons. Enviar sends the text as it is; Editar carries the text the owner typed in the
 * notification's reply field; Descartar drops it. Not exported: only JEC's own drafts can fire it.
 */
class JecReplyReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val app = context.applicationContext
    val id = intent.getIntExtra(EXTRA_ID, -1)
    val chatKey = intent.getStringExtra(EXTRA_KEY).orEmpty()
    val chatTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty()
    val packageName = intent.getStringExtra(EXTRA_PACKAGE).orEmpty()
    val draftText = intent.getStringExtra(EXTRA_TEXT).orEmpty()
    when (intent.action) {
      ACTION_DISCARD -> if (id >= 0) JecReplyNotify.cancelDraft(app, id)
      ACTION_SEND -> {
        val text = draftText.trim()
        if (text.isNotEmpty()) deliver(app, id, chatKey, chatTitle, packageName, draftText, text)
      }
      ACTION_EDIT -> {
        val edited = RemoteInput.getResultsFromIntent(intent)
          ?.getCharSequence(JecReplyNotify.KEY_EDIT)?.toString()?.trim().orEmpty()
        if (edited.isNotEmpty()) deliver(app, id, chatKey, chatTitle, packageName, draftText, edited)
      }
    }
  }

  /** Sends `text`; on success the draft goes away, on failure the draft stays (as it was) with a notice of why. */
  private fun deliver(
    app: Context,
    id: Int,
    chatKey: String,
    chatTitle: String,
    packageName: String,
    draftText: String,
    text: String,
  ) {
    val error = JecReplySender.send(app, packageName, chatTitle, chatKey, text)
    if (error == null) {
      if (id >= 0) JecReplyNotify.cancelDraft(app, id)
      JecReplyNotify.showSent(app, chatKey, chatTitle, text)
    } else {
      JecReplyNotify.showError(app, chatKey, chatTitle, error, sendFailure = true)
      // An inline edit leaves the notification in a "sending" look: put the draft back so the buttons work again.
      JecReplyNotify.showDraft(app, chatKey, chatTitle, packageName, draftText)
    }
  }

  companion object {
    const val ACTION_SEND = "dev.apx.car.jec.SEND"
    const val ACTION_EDIT = "dev.apx.car.jec.EDIT"
    const val ACTION_DISCARD = "dev.apx.car.jec.DISCARD"
    const val EXTRA_ID = "draft_id"
    const val EXTRA_KEY = "chat_key"
    const val EXTRA_TITLE = "chat_title"
    const val EXTRA_PACKAGE = "chat_package"
    const val EXTRA_TEXT = "draft_text"

    fun intent(
      context: Context,
      action: String,
      chatKey: String,
      chatTitle: String,
      packageName: String,
      text: String,
    ): Intent = Intent(context, JecReplyReceiver::class.java)
      .setAction(action)
      .putExtra(EXTRA_ID, JecReplyNotify.draftId(chatKey))
      .putExtra(EXTRA_KEY, chatKey)
      .putExtra(EXTRA_TITLE, chatTitle)
      .putExtra(EXTRA_PACKAGE, packageName)
      .putExtra(EXTRA_TEXT, text)
  }
}
