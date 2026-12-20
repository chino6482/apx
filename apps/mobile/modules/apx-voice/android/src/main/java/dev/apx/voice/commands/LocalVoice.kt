package dev.apx.voice.commands

import android.content.Context
import android.util.Log
import dev.apx.voice.JecWake

/**
 * Phone commands as they are taken in a call (CallSession's LocalHook) and from the "Comandos del teléfono" try-out box.
 * The sentence comes transcribed by the core (the partial frames of the call); the router decides if it is a command.
 */
object LocalVoice {
  /** Whether the general switch is on. */
  fun enabled(context: Context): Boolean = CommandsStore(context).enabled

  /** Whether the sentences read as one of the phone's commands (cheap; no side effect). */
  fun matches(text: String): Boolean = CommandRouter.parse(text) != null

  /** A dictated command during a call. True when the phone takes it: the switch is on and the sentence is a command. */
  fun handle(context: Context, text: String): Boolean {
    if (!CommandsStore(context).enabled) return false
    val clean = text.trim()
    val command = CommandRouter.parse(clean) ?: return false
    Log.i(PhoneActions.TAG, "voice command: ${JecWake.plain(clean)} -> ${CommandRouter.describe(command)}")
    PhoneActions(context).run(command) { out ->
      Log.i(PhoneActions.TAG, "voice command result: ok=${out.ok} reply=${out.reply}")
      CommandsStore(context).remember(clean, out.ok, out.reply)
      CommandReplies.speak(context, out.reply)
      CommandReplies.notify(context, out.reply)
    }
    return true
  }

  /** The try-out box: runs the typed command for real and says what the phone did. Works even with the switch off. */
  fun test(context: Context, text: String, done: (Map<String, Any>) -> Unit) {
    val clean = text.trim()
    val command = CommandRouter.parse(clean)
    if (command == null) {
      done(mapOf("matched" to false, "ok" to false, "command" to "", "reply" to ""))
      return
    }
    Log.i(PhoneActions.TAG, "try-out: ${JecWake.plain(clean)} -> ${CommandRouter.describe(command)}")
    PhoneActions(context).run(command) { out ->
      Log.i(PhoneActions.TAG, "try-out result: ok=${out.ok} reply=${out.reply}")
      CommandsStore(context).remember(clean, out.ok, out.reply)
      done(mapOf("matched" to true, "ok" to out.ok, "command" to CommandRouter.describe(command), "reply" to out.reply))
    }
  }
}
