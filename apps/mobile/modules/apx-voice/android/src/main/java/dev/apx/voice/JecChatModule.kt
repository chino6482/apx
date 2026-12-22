package dev.apx.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.apx.voice.commands.CommandRouter
import dev.apx.voice.commands.CommandsStore
import dev.apx.voice.commands.PhoneActions
import expo.modules.kotlin.Promise
import expo.modules.kotlin.exception.Exceptions
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * El chat de JecAgent dentro del teléfono (src/jecchat/native.ts): historial guardado en el equipo, el envío de un
 * mensaje (comando del teléfono, o el modelo del teléfono con la memoria del superagente, o algo para Pino), y el
 * estado de lo que hace falta para ser independiente: modelo de voz offline, memoria baja, cola para Pino.
 */
class JecChatModule : Module() {
  private val context: Context
    get() = appContext.reactContext?.applicationContext ?: throw Exceptions.ReactContextLost()

  private val main = Handler(Looper.getMainLooper())
  private val work = Executors.newSingleThreadExecutor { r -> Thread(r, "jec-chat").apply { isDaemon = true } }

  override fun definition() = ModuleDefinition {
    Name("JecChat")

    /** El chat guardado en el teléfono, como texto JSON: [{role: "user"|"jec", text, at}]. */
    Function("history") {
      val arr = JSONArray()
      for (m in LocalChatStore.all(context)) {
        arr.put(JSONObject().put("role", m.role).put("text", m.text).put("at", m.at))
      }
      arr.toString()
    }

    Function("clear") {
      LocalChatStore.clear(context)
      true
    }

    /** Un mensaje escrito en el chat. Resuelve {kind, reply, said?}: kind = command | answer | pino | memory | error. */
    AsyncFunction("send") { text: String, promise: Promise ->
      val clean = text.trim()
      if (clean.isEmpty()) {
        promise.resolve(mapOf("kind" to "error", "reply" to ""))
        return@AsyncFunction
      }
      val history = LocalChatStore.forModel(context)
      LocalChatStore.add(context, "user", clean)
      // 1. Un comando del teléfono (con el interruptor de Comandos encendido) lo hace el teléfono mismo.
      val command = CommandRouter.parse(clean)
      if (command != null && CommandsStore(context).enabled) {
        Log.i(PhoneActions.TAG, "chat command: ${JecWake.plain(clean)} -> ${CommandRouter.describe(command)}")
        PhoneActions(context).run(command) { out ->
          LocalChatStore.add(context, "jec", out.reply)
          CommandsStore(context).remember(clean, out.ok, out.reply)
          promise.resolve(mapOf("kind" to "command", "reply" to out.reply))
        }
        return@AsyncFunction
      }
      // 2. Lo demás: el modelo guardado en la app, con la memoria del superagente y las últimas vueltas.
      val store = VoiceModelStore(context)
      if (!store.hasKey()) {
        val line = "No tengo clave del modelo guardada. Ponla en Más › Respuestas JEC."
        LocalChatStore.add(context, "jec", line)
        promise.resolve(mapOf("kind" to "error", "reply" to line))
        return@AsyncFunction
      }
      val memory = MemorySync.digest(context)
      work.execute {
        val reply = VoiceBrain.ask(store, clean, history, memory)
        val out = JecLocal.deliver(context, reply)
        val line = out["reply"] as? String ?: ""
        LocalChatStore.add(context, "jec", line)
        main.post { promise.resolve(out) }
      }
    }

    /** Cómo está lo independiente: modelo offline, clave, memoria y cola. */
    Function("status") {
      val paired = JecLocal.coreOf(context) != null
      // La voz que habla (Piper offline) se va cargando apenas se abre esta pantalla.
      OfflineVoice.ensure(context)
      mapOf(
        "model" to LocalStt.ready(),
        "modelLoading" to LocalStt.loading,
        "modelFailed" to LocalStt.failed,
        "voice" to OfflineVoice.ready(),
        "voiceLoading" to OfflineVoice.loading,
        "voiceFailed" to OfflineVoice.failed,
        "hasKey" to VoiceModelStore(context).hasKey(),
        "paired" to paired,
        "memoryCount" to MemorySync.count(context),
        "memoryAt" to MemorySync.at(context),
        "outbox" to Outbox.count(context),
        "wake" to Settings(context).wake,
      )
    }

    /** Baja la memoria del superagente ahora (si la PC está). Resuelve {ok, count}. */
    AsyncFunction("syncMemory") { promise: Promise ->
      work.execute {
        val count = MemorySync.refresh(context)
        main.post { promise.resolve(mapOf("ok" to (count > 0), "count" to count)) }
      }
    }

    /** Entrega la cola a Pino ahora (si la PC está). Resuelve {sent, left}. */
    AsyncFunction("flushOutbox") { promise: Promise ->
      work.execute {
        val core = JecLocal.coreOf(context)
        val sent = if (core != null) runCatching { Outbox.flush(context, core) }.getOrDefault(0) else 0
        val left = Outbox.count(context)
        main.post { promise.resolve(mapOf("sent" to sent, "left" to left)) }
      }
    }
  }
}
