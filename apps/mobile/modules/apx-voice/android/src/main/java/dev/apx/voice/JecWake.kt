package dev.apx.voice

import java.text.Normalizer
import kotlin.math.max
import kotlin.math.min

/**
 * JecAgent's wake word as this phone hears it: the app's own name. Never "Che" and never the super-agent's name.
 *
 * The core matches the wake words saved on it (voice.set) with its generic rule: a call word and the name. That rule
 * needs a call word before the name, so "JecAgent" said alone would not wake it, and its call words still include
 * "Che". The phone checks the transcript the core sends back (voice.wake returns the words it heard) with this rule:
 * the name alone or after "Oye / Hola / Ok", one whisper slip of a letter allowed ("YecAgent"), and nothing with
 * "Che" or the agent's name. The phrases saved on the core stay ["JecAgent", "Oye JecAgent", "Hola JecAgent",
 * "Ok JecAgent"] (src/wakeWords.ts JEC_WAKE_WORDS) so the computer listens for the same name.
 */
object JecWake {
  /** The name as a sound: lower case, no accents, no spaces. */
  const val NAME = "jecagent"

  /** The phrases the core holds by default; the first one is the name alone (the phone matches it). */
  val PHRASES = listOf("JecAgent", "Oye JecAgent", "Hola JecAgent", "Ok JecAgent")

  /** What whisper writes before the name. "Che" is left out on purpose. */
  private val CALLS = setOf("ok", "oka", "okey", "okay", "okei", "oc", "o", "oye", "hola", "hi", "ey", "ei", "eh")

  /** Words that make a clip NOT its name even when the core said it was (defaults made from another name). */
  private val OTHER = setOf("che", "pino", "pinos", "pino's", "apx", "roby", "robbie")

  /** Lower case, no accents or punctuation (the same as plain() in apps/core/src/engine/wake.ts). */
  fun plain(s: String): String {
    val nfd = Normalizer.normalize(s, Normalizer.Form.NFD)
    return nfd.replace(Regex("[\\p{InCombiningDiacriticalMarks}]+"), "")
      .lowercase()
      .replace(Regex("[^a-z0-9]+"), " ")
      .trim()
  }

  /** How a name sounds, roughly: "yec agent" and "jecagent" are one name to the ear (sound() in wake.ts). */
  fun sound(word: String): String {
    var w = Regex("ie$|y$|ee$|ey$").replace(word.lowercase(), "i")
    w = Regex("(.)\\1+").replace(w, "$1")
    return w.replace("h", "").replace("v", "b").replace("z", "s")
  }

  /** Levenshtein distance: letters changed, added or dropped. */
  fun distance(a: String, b: String): Int {
    if (a == b) return 0
    var prev = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
      val cur = IntArray(b.length + 1)
      cur[0] = i
      for (j in 1..b.length) {
        cur[j] = min(min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + if (a[i - 1] != b[j - 1]) 1 else 0)
      }
      prev = cur
    }
    return prev[b.length]
  }

  private fun near(heard: String): Boolean = distance(heard, NAME) <= max(1, NAME.length / 5)

  /** The clip names someone else ("Che Pino", "Ok Pino", "Hey Pino"): it must not wake JecAgent. */
  fun denied(text: String): Boolean = plain(text).split(" ").any { it.isNotEmpty() && it in OTHER }

  /** The phrase heard ("JecAgent", "oye jecagent", "hola yec agent"), or null when it is not its name. */
  fun matches(text: String): String? {
    val words = plain(text).split(" ").filter { it.isNotEmpty() }
    if (words.isEmpty() || words.size > 8) return null
    // The name alone, said first: "JecAgent", "JecAgent, prende la linterna", "YecAgent".
    if (near(sound(words[0]))) return "JecAgent"
    // The name split in two, alone: "jec agent".
    if (words.size >= 2 && near(sound(words[0] + words[1]))) return "JecAgent"
    // A call word and the name: "oye jecagent", "hola jec agent", "ok yecagent".
    for (i in 0 until min(2, words.size)) {
      val w = words[i]
      val call = CALLS.firstOrNull { it == w } ?: CALLS.firstOrNull { it.length >= 2 && sound(it) == sound(w) } ?: continue
      for (join in 1..2) {
        if (i + join >= words.size) break
        val heard = sound(words.subList(i + 1, i + 1 + join).joinToString(""))
        if (near(heard)) return "$call JecAgent"
      }
    }
    // Said fast, the call word and the name come out as one word: "oyejecagent", "okjecagent".
    for (i in 0 until min(2, words.size)) {
      val glued = sound(words[i])
      for (c in CALLS) {
        val call = sound(c)
        if (call.length < 2 || !glued.startsWith(call)) continue
        if (near(glued.substring(call.length))) return "$c JecAgent"
      }
    }
    return null
  }
}
