package dev.apx.voice.commands

import android.content.Context
import expo.modules.kotlin.Promise
import expo.modules.kotlin.exception.Exceptions
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

/**
 * The JS side of "Comandos del teléfono" (src/commands/native.ts): the general switch, the last command the phone
 * took, and the try-out box that runs a typed command for real and says what it did.
 */
class JecCommandsModule : Module() {
  private val context: Context
    get() = appContext.reactContext?.applicationContext ?: throw Exceptions.ReactContextLost()

  override fun definition() = ModuleDefinition {
    Name("JecCommands")

    AsyncFunction("getConfig") {
      CommandsStore(context).snapshot()
    }

    AsyncFunction("setConfig") { values: Map<String, Any?> ->
      val enabled = values["enabled"]
      if (enabled is Boolean) CommandsStore(context).enabled = enabled
    }

    AsyncFunction("test") { text: String, promise: Promise ->
      LocalVoice.test(context, text) { result -> promise.resolve(result) }
    }
  }
}
