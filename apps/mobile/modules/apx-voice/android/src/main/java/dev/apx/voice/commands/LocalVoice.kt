package dev.apx.voice.commands

import android.content.Context
import android.util.Log
import dev.apx.voice.JecWake

/**
 * Phone commands as they are taken in a call (CallSession's LocalHook) and from the "Comandos del teléfono" try-out box.
 * The sentence comes transcribed by the core (the partial frames of the call); the router decides if it is a command.
 */
object LocalVoice {
  /** Mientras el modo agente o la visión piensan: la llamada espera a que contesten antes de volver a escuchar. */
  @Volatile
  var busy: Boolean = false
    private set

  /** Whether the general switch is on. */
  fun enabled(context: Context): Boolean = CommandsStore(context).enabled

  /** Whether the sentences read as one of the phone's commands (cheap; no side effect). */
  fun matches(text: String): Boolean = CommandRouter.parse(text) != null

  /** A dictated command during a call. True when the phone takes it: the switch is on and the sentence is a command. */
  fun handle(context: Context, text: String): Boolean {
    if (!CommandsStore(context).enabled) return false
    val clean = text.trim()
    // 0. ¿Quedó algo esperando un "sí"? ("Ya está todo listo para tocar Enviar. ¿Le doy?")
    val pending = PendingAction(context).get()
    if (pending != null) {
      if (AgentPolicy.isConfirm(clean)) {
        Log.i(PhoneActions.TAG, "voice confirm: ${pending.kind} ${pending.target}")
        val cmd = pending.command()
        PendingAction(context).clear()
        if (cmd == null) {
          val reply = "No tengo claro qué confirmar."
          CommandReplies.speak(context, reply)
          CommandReplies.notify(context, reply)
          return true
        }
        runAndSay(context, clean, cmd)
        return true
      }
      if (AgentPolicy.isCancel(clean)) {
        PendingAction(context).clear()
        val reply = "Listo, lo dejo así."
        Log.i(PhoneActions.TAG, "voice cancel pending")
        CommandsStore(context).remember(clean, true, reply)
        CommandReplies.speak(context, reply)
        CommandReplies.notify(context, reply)
        return true
      }
      // Sigue con otra cosa: lo que estaba esperando se descarta.
      PendingAction(context).clear()
    }
    val parsed = CommandRouter.parse(clean) ?: return false
    val command = inOpenChat(clean, parsed)
    Log.i(PhoneActions.TAG, "voice command: ${JecWake.plain(clean)} -> ${CommandRouter.describe(command)}")
    runAndSay(context, clean, command)
    return true
  }

  /**
   * "busca a mamá" con WhatsApp (o Business, o Telegram) abierto en la pantalla busca dentro de la app y abre la
   * conversación, no en el marcador: es lo que Jose espera cuando ya está en el chat. "llama a mamá" y "el número de
   * mamá" siguen yendo al marcador.
   */
  private fun inOpenChat(clean: String, c: PhoneCommand): PhoneCommand {
    val d = c as? PhoneCommand.Dial ?: return c
    if (d.number != null) return c
    val pk = JecAccessService.currentPackage ?: return c
    if (pk !in JecAccessService.CHAT_PACKAGES) return c
    val first = JecWake.plain(clean).split(" ").firstOrNull()
    if (first !in setOf("busca", "buscame", "buscar", "buscalo", "buscala", "encuentra", "encuentrame")) return c
    return PhoneCommand.SearchChat(d.who, null)
  }

  private fun runAndSay(context: Context, clean: String, command: PhoneCommand) {
    val slow = command is PhoneCommand.AgentTask || command is PhoneCommand.Vision || command is PhoneCommand.SearchChat
    if (slow) busy = true
    PhoneActions(context).run(command) { out ->
      if (slow) busy = false
      Log.i(PhoneActions.TAG, "voice command result: ok=${out.ok} reply=${out.reply}")
      CommandsStore(context).remember(clean, out.ok, out.reply)
      CommandReplies.speak(context, out.reply)
      CommandReplies.notify(context, out.reply)
    }
  }

  /** The try-out box: runs the typed command for real and says what the phone did. Works even with the switch off. */
  fun test(context: Context, text: String, done: (Map<String, Any>) -> Unit) {
    val clean = text.trim()
    // Lo mismo que en la llamada: si había algo esperando un "sí", el "sí" lo hace y el "no" lo deja.
    val pending = PendingAction(context).get()
    if (pending != null) {
      if (AgentPolicy.isConfirm(clean)) {
        val cmd = pending.command()
        PendingAction(context).clear()
        if (cmd != null) {
          runTest(context, clean, cmd, done)
          return
        }
      } else if (AgentPolicy.isCancel(clean)) {
        PendingAction(context).clear()
        done(mapOf("matched" to true, "ok" to true, "command" to "Cancelar lo pendiente", "reply" to "Listo, lo dejo así."))
        return
      } else {
        PendingAction(context).clear()
      }
    }
    val command = CommandRouter.parse(clean)
    if (command == null) {
      done(mapOf("matched" to false, "ok" to false, "command" to "", "reply" to ""))
      return
    }
    runTest(context, clean, command, done)
  }

  private fun runTest(context: Context, clean: String, command: PhoneCommand, done: (Map<String, Any>) -> Unit) {
    Log.i(PhoneActions.TAG, "try-out: ${JecWake.plain(clean)} -> ${CommandRouter.describe(command)}")
    PhoneActions(context).run(command) { out ->
      Log.i(PhoneActions.TAG, "try-out result: ok=${out.ok} reply=${out.reply}")
      CommandsStore(context).remember(clean, out.ok, out.reply)
      done(mapOf("matched" to true, "ok" to out.ok, "command" to CommandRouter.describe(command), "reply" to out.reply))
    }
  }
}
