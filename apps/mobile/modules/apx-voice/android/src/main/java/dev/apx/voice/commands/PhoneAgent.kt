package dev.apx.voice.commands

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.apx.voice.JecWake
import dev.apx.voice.VoiceBrain
import dev.apx.voice.VoiceModelStore
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Lo que el modo agente deja esperando un "sí" de Jose: tocar Enviar, Pagar, Comprar... cosas que no se deshacen. */
class PendingAction(context: Context) {
  data class Pending(val kind: String, val target: String, val x: Int, val y: Int, val note: String) {
    /** El comando que ejecuta el "sí": tocar ese texto, o tocar en esas coordenadas. */
    fun command(): PhoneCommand? = when (kind) {
      "tap" -> PhoneCommand.Tap(target)
      "xy" -> PhoneCommand.TapAt(x, y)
      else -> null
    }
  }

  private val prefs: SharedPreferences =
    context.applicationContext.getSharedPreferences("jec_agent_pending", Context.MODE_PRIVATE)

  fun get(): Pending? {
    if (!prefs.getBoolean("on", false)) return null
    val kind = prefs.getString("kind", "").orEmpty()
    if (kind.isEmpty()) return null
    return Pending(
      kind,
      prefs.getString("target", "").orEmpty(),
      prefs.getInt("x", 0),
      prefs.getInt("y", 0),
      prefs.getString("note", "").orEmpty(),
    )
  }

  fun set(p: Pending) {
    prefs.edit().putBoolean("on", true).putString("kind", p.kind).putString("target", p.target)
      .putInt("x", p.x).putInt("y", p.y).putString("note", p.note).apply()
  }

  fun clear() {
    prefs.edit().clear().apply()
  }
}

/** Las reglas del modo agente que se pueden probar sin teléfono: cuándo preguntar antes y cómo se dice que sí. */
object AgentPolicy {
  private val CONFIRM = setOf(
    "si", "sip", "sii", "dale", "confirmo", "confirmado", "confirmar", "hazlo", "manda", "mandalo", "envialo", "envia",
    "si confirmo", "si hazlo", "si dale", "claro", "de una", "ok", "okey", "okay", "correcto", "adelante",
    "si mandalo", "si envialo", "si manda", "dale manda", "dale envialo", "si senor", "hazlo ya", "dale confirmo",
  )
  private val CANCEL = setOf(
    "no", "no lo hagas", "mejor no", "cancela", "cancelar", "cancelalo", "dejalo", "no gracias", "para", "detente",
    "olvidalo", "no mandes", "no envies", "no lo mandes", "no lo envies", "no dale", "dejalo asi",
  )
  /** Botones que hacen algo que no se puede deshacer: el teléfono pregunta antes de tocarlos. */
  private val DANGER = listOf(
    "enviar", "send", "pagar", "pago", "comprar", "compra", "confirmar", "confirmar pago", "borrar", "eliminar", "delete",
    "publicar", "postear", "transferir", "donar", "suscribirme", "suscribir", "hacer pedido", "realizar pedido",
    "finalizar compra", "comprar ahora", "bloquear", "desinstalar", "llamar", "marcar", "pagar ahora",
  )

  fun isConfirm(text: String): Boolean = CommandRouter.clean(text) in CONFIRM

  fun isCancel(text: String): Boolean = CommandRouter.clean(text) in CANCEL

  /** ¿Ese botón no se puede deshacer? */
  fun isDangerous(target: String): Boolean {
    val t = JecWake.plain(target).trim()
    if (t.isEmpty()) return false
    return DANGER.any { t == it || t.contains(it) }
  }
}

/**
 * El modo agente: JecAgent cumple un encargo de varios pasos en el teléfono. En cada paso mira la pantalla (el texto de
 * accesibilidad y, con Gemini, una captura), decide UNA acción, la hace y vuelve a mirar. Nunca toca Enviar, Pagar,
 * Comprar ni Borrar: eso lo deja anotado y le pregunta a Jose ("¿Le doy?"); el "sí" lo ejecuta LocalVoice.
 */
object PhoneAgent {
  private const val TAG = PhoneActions.TAG
  private const val MAX_STEPS = 8
  private val brain = Executors.newSingleThreadExecutor { r -> Thread(r, "jec-agent").apply { isDaemon = true } }
  private val main = Handler(Looper.getMainLooper())

  private data class Act(val name: String, val target: String, val text: String, val app: String, val x: Int, val y: Int, val wait: Long)

  fun system(): String = """
    Eres JecAgent, la asistente de Jose en su teléfono Android. Cumples un encargo del teléfono paso a paso, con la accesibilidad: tocas por texto, escribes, abres apps, bajas, atrás e inicio. En cada paso recibes el objetivo, lo que ya hiciste, el texto visible en la pantalla y una captura (si hay).
    Contesta SIEMPRE con un solo objeto JSON, sin explicación ni texto afuera, con una de estas formas:
    {"accion":"abrir","app":"WhatsApp"} abre una app por su nombre.
    {"accion":"tocar","texto":"Enviar"} toca el botón o texto visible que diga eso; usa el texto EXACTO de la pantalla.
    {"accion":"tocar_xy","x":500,"y":800} toca en un punto de la captura, en escala de 0 a 1000 (0 es el borde izquierdo o de arriba).
    {"accion":"escribir","texto":"hola"} escribe en la casilla activa; si no hay casilla activa, primero toca la casilla.
    {"accion":"bajar"} o {"accion":"subir"} mueven la pantalla.
    {"accion":"atras"} o {"accion":"inicio"} el botón atrás o el inicio del teléfono.
    {"accion":"esperar"} espera a que cargue la pantalla.
    {"accion":"preguntar","texto":"..."} cuando te falta un dato que solo Jose sabe (un número, un nombre, cuál de dos opciones).
    {"accion":"listo","texto":"..."} cuando el objetivo está cumplido: di en una frase corta lo que hiciste.

    Reglas:
    - Una sola acción por paso. Usa los textos que aparecen en la pantalla; no inventes botones.
    - Si el paso dice "CAMPO DE TEXTO ENFOCADO: sí", el teclado ya está abierto: NO toques la casilla otra vez, tu siguiente acción es {"accion":"escribir","texto":"..."}.
    - Para enviar un mensaje: abre la conversación, toca la casilla, escribe el texto, y propón {"accion":"tocar","texto":"Enviar"}. El teléfono le pregunta a Jose antes de tocarlo.
    - Después de tocar algo, el siguiente paso es para ver si funcionó: si no apareció lo que esperabas, intenta otra forma.
    - El objetivo viene dictado por voz: puede traer errores de transcripción; entiende la intención.
  """.trimIndent()

  fun run(context: Context, objective: String, done: (PhoneActions.Outcome) -> Unit) {
    val app = context.applicationContext
    val store = VoiceModelStore(app)
    if (JecAccessService.instance == null) {
      done(PhoneActions.Outcome(false, "La accesibilidad de JecAgent está apagada. Anda a Ajustes, Accesibilidad y actívala."))
      return
    }
    if (!store.hasKey()) {
      done(PhoneActions.Outcome(false, "No tengo clave del modelo guardada."))
      return
    }
    brain.execute {
      val result = try {
        loop(app, store, objective)
      } catch (e: Exception) {
        Log.w(TAG, "agent: $e")
        PhoneActions.Outcome(false, "Se me cruzaron los cables en la tarea.")
      }
      main.post { done(result) }
    }
  }

  private fun loop(ctx: Context, store: VoiceModelStore, objective: String): PhoneActions.Outcome {
    val trace = StringBuilder()
    var lastSig = ""
    var lastScreen = ""
    var same = 0
    for (paso in 1..MAX_STEPS) {
      val svc = JecAccessService.instance ?: return PhoneActions.Outcome(false, "Se apagó la accesibilidad a mitad de la tarea.")
      val screen = onMain { svc.screenText(1200) }.ifBlank { "(sin texto visible)" }
      val pkg = JecAccessService.currentPackage ?: "?"
      // Si la pantalla quedó igual que antes de la acción anterior, decirlo: así cambia de táctica en vez de repetir.
      val focused = onMain { svc.editFocused() }
      val stuck = paso >= 2 && screen == lastScreen && !focused
      lastScreen = screen
      val shot = if (VoiceModelStore.eyes(ctx).hasKey()) ScreenVision.captureBase64(svc) else null
      val prompt = buildString {
        append("OBJETIVO: ").append(objective).append('\n')
        append("PASO ").append(paso).append(" de ").append(MAX_STEPS).append('\n')
        append("APP AL FRENTE: ").append(pkg).append('\n')
        append("CAMPO DE TEXTO ENFOCADO: ").append(if (focused) "sí (escribe directo)" else "no").append('\n')
        if (trace.isNotEmpty()) append("LO QUE YA HICE:\n").append(trace).append('\n')
        if (stuck) {
          append("OJO: después de tu última acción la pantalla NO cambió. No repitas lo mismo: ")
          append("toca otra cosa (el texto exacto de la fila), usa tocar_xy con un punto de la captura, baja la pantalla o di listo/preguntar.\n")
        }
        append("TEXTO EN LA PANTALLA: ").append(screen)
      }
      Log.i(TAG, "agent step $paso: $pkg · ${screen.take(70)}")
      val r = VoiceBrain.askRaw(store, system(), prompt, shot, 300)
      if (!r.ok) return PhoneActions.Outcome(false, "No pude pensar el paso: ${r.error}.")
      val act = parseAct(r.text) ?: return PhoneActions.Outcome(false, "No supe qué hacer en ese paso.")
      val sig = act.name + "|" + act.target + "|" + act.text + "|" + act.app + "|" + act.x + "," + act.y
      Log.i(TAG, "agent act $paso: ${act.name} '${act.target}' '${act.text.take(40)}' '${act.app}' (${act.x},${act.y}) stuck=$stuck same=${if (sig == lastSig) same + 1 else 0}")
      if (sig == lastSig) same++ else { same = 0; lastSig = sig }
      // Cuatro veces seguidas la misma acción (sin contar "esperar"): se corta y se le dice a Jose.
      if (same >= 3 && act.name != "esperar") {
        return PhoneActions.Outcome(false, "Me quedé trabado tocando lo mismo y la pantalla no cambia. ¿Me dices tú qué toco?")
      }
      when (act.name) {
        "listo" -> return PhoneActions.Outcome(true, act.text.ifBlank { "Listo." })
        "preguntar" -> return PhoneActions.Outcome(true, act.text.ifBlank { "Me falta un dato para seguir." })
        "abrir" -> {
          val target = CommandRouter.appNamed(act.app.ifBlank { act.text })
          if (target == null) {
            trace.append(paso).append(". abrir '").append(act.app).append("': no conozco esa app\n")
            continue
          }
          val out = PhoneActions(ctx).runNow(PhoneCommand.OpenApp(target))
          trace.append(paso).append(". abrir ").append(target.label).append(": ").append(if (out.ok) "ok" else "falló").append('\n')
          Thread.sleep(1400)
        }
        "tocar" -> {
          val t = act.target.ifBlank { act.text }.trim()
          if (t.isEmpty()) {
            trace.append(paso).append(". tocar sin texto: falló\n")
            continue
          }
          if (AgentPolicy.isDangerous(t)) {
            PendingAction(ctx).set(PendingAction.Pending("tap", t, 0, 0, objective))
            Log.i(TAG, "agent pending: tap $t")
            return PhoneActions.Outcome(true, "Ya está todo listo para tocar ${t}. ¿Le doy?")
          }
          val ok = onMain { svc.tap(t) }
          trace.append(paso).append(". tocar '").append(t).append("': ")
            .append(if (ok) "ok" else "no lo encontré en la pantalla").append('\n')
          Thread.sleep(900)
        }
        "tocar_xy" -> {
          val (w, h) = onMain { svc.screenSize() }
          val px = act.x.coerceIn(0, 1000) * w / 1000
          val py = act.y.coerceIn(0, 1000) * h / 1000
          val ok = onMain { svc.tapAt(px, py) }
          trace.append(paso).append(". tocar en (").append(px).append(',').append(py).append("): ")
            .append(if (ok) "ok" else "falló").append('\n')
          Thread.sleep(900)
        }
        "escribir" -> {
          val ok = onMain { svc.typeText(act.text) }
          trace.append(paso).append(". escribir '").append(act.text.take(40)).append("': ")
            .append(if (ok) "ok" else "no encontré dónde escribir").append('\n')
          Thread.sleep(700)
        }
        "bajar" -> {
          onMain { svc.scroll(true) }
          trace.append(paso).append(". bajar: ok\n")
          Thread.sleep(800)
        }
        "subir" -> {
          onMain { svc.scroll(false) }
          trace.append(paso).append(". subir: ok\n")
          Thread.sleep(800)
        }
        "atras" -> {
          onMain { svc.global(AccessibilityService.GLOBAL_ACTION_BACK) }
          trace.append(paso).append(". atrás: ok\n")
          Thread.sleep(800)
        }
        "inicio" -> {
          onMain { svc.global(AccessibilityService.GLOBAL_ACTION_HOME) }
          trace.append(paso).append(". inicio: ok\n")
          Thread.sleep(800)
        }
        "esperar" -> {
          Thread.sleep(act.wait.coerceIn(300, 2500))
          trace.append(paso).append(". esperar\n")
        }
        else -> trace.append(paso).append(". acción desconocida '").append(act.name).append("'\n")
      }
    }
    return PhoneActions.Outcome(false, "Lo intenté $MAX_STEPS pasos y no terminé la tarea. Reviso la pantalla y me dices si sigo.")
  }

  /** Lo que contestó el modelo (JSON, a veces dentro de cercas o con texto alrededor) como una acción. */
  private fun parseAct(raw: String): Act? {
    val a = raw.indexOf('{')
    val b = raw.lastIndexOf('}')
    if (a < 0 || b <= a) return null
    return try {
      val o = JSONObject(raw.substring(a, b + 1))
      val name = when (val n = o.optString("accion", o.optString("action", "")).trim().lowercase().replace(' ', '_')) {
        "tocar_texto", "tap_text", "click" -> "tocar"
        "tap" -> "tocar"
        "tap_xy", "tocar_xy", "tocar_en", "tocar_por_coordenadas" -> "tocar_xy"
        "open", "open_app", "abrir_app" -> "abrir"
        "type", "escribir_texto" -> "escribir"
        "scroll", "bajar_pantalla", "scroll_down", "scroll_abajo" -> "bajar"
        "scroll_up", "subir_pantalla", "scroll_arriba" -> "subir"
        "back" -> "atras"
        "home" -> "inicio"
        "wait" -> "esperar"
        "ask" -> "preguntar"
        "done", "fin", "terminado" -> "listo"
        else -> n
      }
      if (name.isEmpty()) return null
      Act(
        name = name,
        target = o.optString("texto", "").ifBlank { o.optString("target", "") }.ifBlank { o.optString("objetivo", "") },
        text = o.optString("texto", "").ifBlank { o.optString("text", "") },
        app = o.optString("app", "").ifBlank { o.optString("aplicacion", "") },
        x = o.optString("x", "500").toIntOrNull() ?: 500,
        y = o.optString("y", "500").toIntOrNull() ?: 500,
        wait = o.optString("ms", "800").toLongOrNull() ?: 800L,
      )
    } catch (e: Exception) {
      Log.w(TAG, "agent parse: $e")
      null
    }
  }

  /** Corre el bloque en el hilo principal y espera el resultado (accesibilidad se toca ahí, como pide Android). */
  private fun <T> onMain(block: () -> T): T {
    if (Looper.myLooper() == Looper.getMainLooper()) return block()
    val latch = CountDownLatch(1)
    var out: Any? = null
    main.post {
      out = block()
      latch.countDown()
    }
    latch.await(3, TimeUnit.SECONDS)
    @Suppress("UNCHECKED_CAST")
    return (out ?: block()) as T
  }
}
