package dev.apx.car.responder

import android.app.Notification
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat

/**
 * "Respuestas JEC": sees the WhatsApp notifications that arrive (through ApxCarListener, which already has the
 * owner's notification access) and, after a short wait so a burst of messages is answered once, asks the model for a
 * reply and either shows it as a draft with Enviar / Editar / Descartar or, in automatic mode, sends it.
 *
 * Only one-to-one chats of customers are answered: groups, the blocked contacts, ongoing/summary notifications and
 * anything without a reply action are skipped. It runs only while the owner turned replies on in the app.
 */
object JecReplyListener {
  private const val TAG = "JecReply"
  /** WhatsApp and WhatsApp Business. */
  private val PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")
  /** A group's title is the group's name, sometimes with how many people ("Nombre (3)"). */
  private val GROUP_TITLE = Regex("""\(\d+\)\s*$""")
  /** Old-style group text: "Author: message". */
  private val LEGACY_AUTHOR = Regex("""^([^:\n]{1,40}):\s+(.+)$""", RegexOption.DOT_MATCHES_ALL)
  private const val RETRY_MS = 3_000L

  private val main = Handler(Looper.getMainLooper())
  /** Bursts waiting for their wait to end, per chat. */
  private val bursts = mutableMapOf<String, Burst>()
  /** Chats with a request or a send in flight. */
  private val busy = mutableSetOf<String>()

  private class Burst(
    val key: String,
    val title: String,
    val packageName: String,
    val texts: MutableList<String>,
    val fire: Runnable,
  )

  /** Called by ApxCarListener for every notification posted, before its own car-mode filter. */
  fun onPosted(context: Context, item: StatusBarNotification) {
    if (item.packageName !in PACKAGES) return
    val app = context.applicationContext
    val store = JecReplyStore(app)
    if (!store.enabled) return
    val message = read(item, store) ?: return
    val (title, text) = message
    val key = JecReplyMemory.chatKey(item.packageName, title)
    val fire = Runnable { fire(app, key) }
    val existing = bursts[key]
    val texts = existing?.texts ?: mutableListOf()
    texts.add(text)
    if (existing != null) main.removeCallbacks(existing.fire)
    bursts[key] = Burst(key, title, item.packageName, texts, fire)
    main.postDelayed(fire, store.delaySec.coerceAtLeast(1) * 1000L)
  }

  /** The wait is over for this chat: one reply for the whole burst, unless it is a repeat or one is already running. */
  private fun fire(app: Context, key: String) {
    val burst = bursts[key] ?: return
    if (!JecReplyStore(app).enabled) {
      bursts.remove(key)
      return
    }
    if (busy.contains(key)) {
      main.postDelayed(burst.fire, RETRY_MS)
      return
    }
    bursts.remove(key)
    val incoming = burst.texts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    if (incoming.isEmpty()) return
    if (JecReplyMemory.alreadyAnswered(key, incoming) || JecReplyMemory.isOwnReply(key, incoming)) return
    busy.add(key)
    JecReplyMemory.rememberBurst(key, incoming)
    Log.i(TAG, "asking for a reply")
    JecReplyEngine.generate(app, incoming) { outcome -> deliver(app, key, burst.title, burst.packageName, outcome) }
  }

  private fun deliver(app: Context, key: String, title: String, packageName: String, outcome: JecReplyEngine.Outcome) {
    busy.remove(key)
    if (outcome.silent) return
    if (!outcome.ok) {
      JecReplyNotify.showError(app, key, title, outcome.error)
      return
    }
    val store = JecReplyStore(app)
    if (!store.enabled) return
    if (store.mode == JecReplyStore.MODE_AUTO) {
      if (!JecReplyMemory.allowAuto(key)) {
        Log.i(TAG, "automatic replies for this chat reached the hourly limit")
        return
      }
      val error = JecReplySender.send(app, packageName, title, key, outcome.reply)
      if (error == null) JecReplyNotify.showSent(app, key, title, outcome.reply)
      else JecReplyNotify.showError(app, key, title, error, sendFailure = true)
    } else {
      JecReplyNotify.showDraft(app, key, title, packageName, outcome.reply)
    }
  }

  /** Filters the notification; `title to text` when it is an incoming message of a one-to-one chat the owner wants answered. */
  private fun read(item: StatusBarNotification, store: JecReplyStore): Pair<String, String>? {
    val notification = item.notification
    val extras = notification.extras ?: return null
    val flags = notification.flags
    if (flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
    if (flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE) != 0) return null
    val category = notification.category
    if (category != null && category != Notification.CATEGORY_MESSAGE && category != Notification.CATEGORY_SOCIAL) return null
    if (extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)) return null
    val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
    if (title.isEmpty()) return null
    if (GROUP_TITLE.containsMatchIn(title)) return null
    if (store.blocked.any { JecReplyMemory.norm(it) == JecReplyMemory.norm(title) }) return null
    if (!canReply(notification)) return null
    val text = messageText(notification, extras, title) ?: return null
    return title to text
  }

  /** Without a reply action there is no way to answer from here, so it is not answered at all. */
  private fun canReply(notification: Notification): Boolean =
    notification.actions?.any { action ->
      action.actionIntent != null && action.remoteInputs?.any { it != null } == true
    } == true

  private fun messageText(notification: Notification, extras: Bundle, title: String): String? {
    val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
    if (style != null) {
      val last = style.messages.lastOrNull() ?: return null
      val sender = last.person?.name?.toString()?.trim().orEmpty()
      // In a group the last message's person is whoever wrote, not the chat; in a 1:1 both are the contact.
      if (sender.isNotEmpty() && !sameName(sender, title)) return null
      return last.text?.toString()?.trim()?.ifEmpty { null }
    }
    var text = (extras.getCharSequence(Notification.EXTRA_TEXT)
      ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString()?.trim().orEmpty()
    val legacy = LEGACY_AUTHOR.matchEntire(text)
    if (legacy != null) {
      val author = legacy.groupValues[1].trim()
      if (!sameName(author, title)) return null
      text = legacy.groupValues[2].trim()
    }
    return text.ifEmpty { null }
  }

  private fun sameName(a: String, b: String): Boolean {
    val x = JecReplyMemory.norm(a)
    val y = JecReplyMemory.norm(b)
    if (x.isEmpty() || y.isEmpty()) return false
    return x == y || x.contains(y) || y.contains(x)
  }
}
