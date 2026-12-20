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
 * "Che" or the agent's name. The phrases saved on the core stay ["Jec", "Jack", "JecAgent", "Oye Jack", "Hola Jack",
 * "Ok Jack"] (src/wakeWords.ts JEC_WAKE_WORDS) so the computer listens for the same name. The owner says it "Jack"
 * (his voice note, 20/12/2026), so both spellings wake it.
 */
object JecWake {
  /** The name as a sound: lower case, no accents, no spaces. */
  const val NAME = "jecagent"

  /** The short name the owner uses: just "Jec" (the owner asked for it, 20/12/2026). */
  const val SHORT = "jec"

  /** The phrases the core holds by default; the first one is the short name alone (the phone matches it). */
  val PHRASES = listOf("Jec", "Jack", "JecAgent", "Oye Jack", "Hola Jack", "Ok Jack")

  /**
   * How whisper writes the short name ("Jec", "Yec", "Jek", ...). It is one syllable, so nothing near counts: a word
   * one keystroke away ("que", "fe", "je") is not the name and must not wake the phone.
   */
  private val SHORT_OK = setOf("jec", "yec", "jek", "yek", "jeck", "yeck", "jex", "yex", "jack", "yack", "jak", "yac", "yak", "jac", "jaq", "jaque", "jacke", "yaque")

  /**
   * How whisper (base model, clips of a second) writes the short name when the owner says it: with so little audio it
   * has no context and the word comes out as a look-alike ("Ok, Dick.", "Ok, dié.", "¡Gie!", "¡DEC!"). These are the
   * sound() forms the phone's log showed on 20/12/2026. Only what whisper wrote, so "que", "fe" or "jefe" never wake.
   */
  private val SLIPS = setOf("dick", "dic", "dik", "dyck", "dek", "dec", "dye", "gi", "di", "yi")

  /** Slips that count only after a call word ("Ok, yeah!"): alone they are too common ("yeah"). */
  private val SLIPS_CALL = setOf("yea", "ye")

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

  /** Whether a word is the short name as it sounds ("Jec", "Yec", "Jek") or a slip whisper makes of it. */
  private fun short(word: String, afterCall: Boolean = false): Boolean {
    val s = sound(word)
    return s in SHORT_OK || s in SLIPS || (afterCall && s in SLIPS_CALL)
  }

  /** The clip names someone else ("Che Pino", "Ok Pino", "Hey Pino"): it must not wake JecAgent. */
  fun denied(text: String): Boolean = plain(text).split(" ").any { it.isNotEmpty() && it in OTHER }

  /** The phrase heard ("Jec", "JecAgent", "oye jec", "hola yec agent"), or null when it is not its name. */
  fun matches(text: String): String? {
    val words = plain(text).split(" ").filter { it.isNotEmpty() }
    if (words.isEmpty() || words.size > 8) return null
    // The short name alone, said first: "Jec", "Yec", "Jec, prende la linterna".
    if (short(words[0])) return "Jec"
    // Whisper writing the letters apart: "J. E. C." comes out as three words.
    if (words.size >= 3 && words[0] == "j" && words[1] == "e" && words[2] == "c") return "Jec"
    // The long name alone, said first: "JecAgent", "JecAgent, prende la linterna", "YecAgent".
    if (near(sound(words[0]))) return "JecAgent"
    // The name split in two, alone: "jec agent".
    if (words.size >= 2 && near(sound(words[0] + words[1]))) return "JecAgent"
    // A call word and the name, short or long: "oye jec", "hola jec", "ok jecagent", "hola jec agent".
    for (i in 0 until min(2, words.size)) {
      val w = words[i]
      val call = CALLS.firstOrNull { it == w } ?: CALLS.firstOrNull { it.length >= 2 && sound(it) == sound(w) } ?: continue
      if (i + 1 >= words.size) continue
      if (short(words[i + 1], true)) return "$call Jec"
      for (join in 1..2) {
        if (i + join >= words.size) break
        val heard = sound(words.subList(i + 1, i + 1 + join).joinToString(""))
        if (near(heard)) return "$call JecAgent"
      }
    }
    // Said fast, the call word and the name come out as one word: "oyejec", "okjec", "oyejecagent".
    for (i in 0 until min(2, words.size)) {
      val glued = sound(words[i])
      for (c in CALLS) {
        val call = sound(c)
        if (call.length < 2 || !glued.startsWith(call)) continue
        val rest = glued.substring(call.length)
        if (short(rest, true)) return "$c Jec"
        if (near(rest)) return "$c JecAgent"
      }
    }
    return null
  }
}
