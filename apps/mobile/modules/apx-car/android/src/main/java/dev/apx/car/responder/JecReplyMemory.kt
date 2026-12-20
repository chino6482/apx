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
  fun allowAuto(key: String): Boolean = allowAuto(key, System.currentTimeMillis())

  /** The same, at a given moment: the tests do not have to wait an hour. */
  @Synchronized
  fun allowAuto(key: String, now: Long): Boolean {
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

  // --- The notification's text, without Android: what the listener decides with and the unit tests check. ---

  /** A group's title is the group's name, sometimes with how many people ("Nombre (3)"). */
  private val GROUP_TITLE = Regex("""\(\d+\)\s*$""")

  /** Old-style group text: "Author: message". */
  private val LEGACY_AUTHOR = Regex("""^([^:\n]{1,40}):\s+(.+)$""", RegexOption.DOT_MATCHES_ALL)

  /** True for a title that names a group ("Familia (3)"), which is never answered. */
  fun isGroupTitle(title: String): Boolean = GROUP_TITLE.containsMatchIn(title.trim())

  /** True when the chat's name is in the owner's "never answer" list, accents and case aside. */
  fun isBlocked(title: String, blocked: List<String>): Boolean {
    val wanted = norm(title)
    return wanted.isNotEmpty() && blocked.any { norm(it) == wanted }
  }

  /**
   * For a text shaped "Author: message": the author and the message. In a group WhatsApp used to put the author's
   * name there; null when the text is not shaped that way.
   */
  fun splitLegacyAuthor(text: String): Pair<String, String>? {
    val legacy = LEGACY_AUTHOR.matchEntire(text.trim()) ?: return null
    return legacy.groupValues[1].trim() to legacy.groupValues[2].trim()
  }

  /** The same name written two ways ("José Pérez" and "jose perez"): equal, or one contains the other. */
  fun sameName(a: String, b: String): Boolean {
    val x = norm(a)
    val y = norm(b)
    if (x.isEmpty() || y.isEmpty()) return false
    return x == y || x.contains(y) || y.contains(x)
  }
}
