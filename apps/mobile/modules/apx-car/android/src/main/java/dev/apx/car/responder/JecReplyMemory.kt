package dev.apx.car.responder

import java.text.Normalizer
import java.util.Locale

/**
 * What the responder remembers per chat so it does not answer the same thing twice or talk to itself: the last burst
 * it answered, the last reply it sent (if that shows up as incoming, it is ignored) and the automatic sends of the
 * last hour (8 per chat). In memory: the listener's process is kept alive by Android while it has notification access.
 */
object JecReplyMemory {
  /** Automatic replies per chat in a rolling hour. Drafts have no limit. */
  const val AUTO_PER_HOUR = 8
  private const val HOUR_MS = 60 * 60_000L

  private val answered = mutableMapOf<String, String>()
  private val sent = mutableMapOf<String, String>()
  private val autoTimes = mutableMapOf<String, ArrayDeque<Long>>()

  /** Lowercase, no accents, single spaces: the form two names or texts are compared in. */
  fun norm(text: String): String {
    val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
    return decomposed.replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
  }

  fun chatKey(packageName: String, title: String): String = "$packageName|${norm(title)}"

  /** True when this exact burst already got a reply or a draft. */
  @Synchronized
  fun alreadyAnswered(key: String, burst: String): Boolean = answered[key] == norm(burst)

  /** True when what arrived is the responder's own last reply coming back as a notification. */
  @Synchronized
  fun isOwnReply(key: String, incoming: String): Boolean {
    val last = sent[key] ?: return false
    return last.isNotEmpty() && last == norm(incoming)
  }

  @Synchronized
  fun rememberBurst(key: String, burst: String) {
    answered[key] = norm(burst)
  }

  @Synchronized
  fun rememberSent(key: String, text: String) {
    sent[key] = norm(text)
  }

  /** Counts one automatic reply; false when the chat already used its 8 of the hour. */
  @Synchronized
  fun allowAuto(key: String): Boolean {
    val now = System.currentTimeMillis()
    val times = autoTimes.getOrPut(key) { ArrayDeque() }
    while (times.isNotEmpty() && now - times.first() > HOUR_MS) times.removeFirst()
    if (times.size >= AUTO_PER_HOUR) return false
    times.addLast(now)
    return true
  }

  @Synchronized
  fun clear() {
    answered.clear()
    sent.clear()
    autoTimes.clear()
  }
}
