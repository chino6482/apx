package dev.apx.voice.commands

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.view.Display
import android.view.WindowManager
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.Executors
import dev.apx.voice.JecWake

/**
 * The accessibility service: lets JecAgent read what is on screen, tap what the owner names, type and scroll.
 * It only acts when a command asks for it — nothing is touched on its own — and it does not log the screen.
 * Enabled by hand in Ajustes › Accesibilidad › JecAgent.
 */
class JecAccessService : AccessibilityService() {

  override fun onServiceConnected() {
    super.onServiceConnected()
    instance = this
    Log.i(TAG, "accessibility connected")
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
      currentPackage = event.packageName?.toString() ?: currentPackage
    }
  }

  override fun onInterrupt() {}

  override fun onDestroy() {
    if (instance === this) instance = null
    Log.i(TAG, "accessibility gone")
    super.onDestroy()
  }

  // ---------------------------------------------------------------- leer la pantalla

  private fun collect(node: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
    if (node == null || depth > 40 || out.size >= 120) return
    if (node.isVisibleToUser) {
      val label = node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() && it.length <= 120 }
        ?: node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() && it.length <= 120 }
      if (label != null && out.lastOrNull() != label && !out.contains(label)) out.add(label)
    }
    for (i in 0 until node.childCount) {
      collect(node.getChild(i), out, depth + 1)
    }
  }

  private fun allNodes(): List<AccessibilityNodeInfo> {
    val root = rootInActiveWindow ?: return emptyList()
    val out = ArrayList<AccessibilityNodeInfo>()
    collectNodes(root, out, 0)
    return out
  }

  private fun collectNodes(node: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>, depth: Int) {
    if (node == null || depth > 40 || out.size >= 400) return
    out.add(node)
    for (i in 0 until node.childCount) collectNodes(node.getChild(i), out, depth + 1)
  }

  /** ¿Hay una casilla de texto enfocada (el teclado abierto, listo para escribir)? */
  fun editFocused(): Boolean = allNodes().any { n ->
    n.isFocused && (n.isEditable || n.className?.toString()?.contains("EditText") == true)
  }

  /** What is on screen now, as readable text: labels, buttons, descriptions. */
  fun screenText(max: Int = 1500): String {
    val root = rootInActiveWindow ?: return ""
    val out = ArrayList<String>()
    collect(root, out, 0)
    val text = out.joinToString(" · ")
    return if (text.length > max) text.substring(0, max) + "…" else text
  }

  // ---------------------------------------------------------------- leer y responder en el chat abierto

  /**
   * Lo que se lee en la conversación abierta (WhatsApp, WhatsApp Business, Telegram), sin la barra ni los botones.
   * Null cuando la pantalla no es un chat. Solo mira: no toca nada.
   */
  fun chatText(): String? {
    val root = rootInActiveWindow ?: return null
    val pk = root.packageName?.toString().orEmpty()
    if (pk !in CHAT_PACKAGES) return null
    val out = ArrayList<String>()
    val time = Regex("^\\d{1,2}:\\d{2}(\\s?(a\\.?\\s?m\\.?|p\\.?\\s?m\\.?))?$")
    for (n in allNodes()) {
      if (!n.isVisibleToUser || n.packageName?.toString() != pk) continue
      val t = n.text?.toString()?.trim().orEmpty()
      if (t.isEmpty() || t.length > 300) continue
      if (n.isEditable || n.className?.toString()?.contains("EditText") == true) continue // la caja de escribir
      if (t.lowercase() in CHAT_CHROME) continue
      if (time.matches(t)) continue
      if (out.lastOrNull() == t) continue
      out.add(t)
    }
    return out.takeLast(12).joinToString(" · ")
  }

  /**
   * "Responde que mañana te pago": escribe el texto en la caja del chat abierto y, cuando aparece, toca Enviar.
   * Llama a done(typed, sent) en el hilo principal.
   */
  fun replyInChat(text: String, done: (Boolean, Boolean) -> Unit) {
    val typed = typeText(text)
    if (!typed) {
      done(false, false)
      return
    }
    Handler(Looper.getMainLooper()).postDelayed({
      val sent = tap("enviar") || tap("send")
      done(true, sent)
    }, 700)
  }

  // ---------------------------------------------------------------- tocar, escribir, desplazar

  private fun label(node: AccessibilityNodeInfo): String =
    JecWake.plain((node.text?.toString() ?: "") + " " + (node.contentDescription?.toString() ?: ""))

  /** ¿A este nodo o a un padre suyo se le puede hacer clic? (para preferir lo que de verdad se toca) */
  private fun tappable(node: AccessibilityNodeInfo, hops: Int = 4): Boolean {
    var n: AccessibilityNodeInfo? = node
    var i = 0
    while (n != null && i <= hops) {
      if (n.isClickable) return true
      n = n.parent
      i++
    }
    return false
  }

  fun find(query: String): AccessibilityNodeInfo? {
    val q = JecWake.plain(query)
    if (q.isEmpty()) return null
    // Un campo de texto con lo mismo escrito (buscador, caja de mensaje) no le gana a un chat o botón que se llame
    // igual; pero si lo que se pide tocar ES el campo (su texto de ayuda "Mensaje"), entonces sí se toca el campo.
    val visible = allNodes().filter { it.isVisibleToUser }
    val nodes = visible.filter { !it.isEditable }
    // 1. texto exacto que de verdad responde a un toque (un chat "Mama", un botón "Enviar")
    val exact = nodes.filter { label(it) == q }
    exact.firstOrNull { tappable(it) }?.let { return it }
    exact.firstOrNull()?.let { return it }
    // 2. el campo de texto pedido por su nombre
    visible.firstOrNull { it.isEditable && label(it) == q }?.let { return it }
    // 3. lo que contiene el texto, prefiriendo lo que recibe un toque
    val contains = nodes.filter { label(it).contains(q) }
    contains.firstOrNull { tappable(it) }?.let { return it }
    visible.firstOrNull { it.isEditable && label(it).contains(q) }?.let { return it }
    contains.firstOrNull()?.let { return it }
    // 4. por la primera palabra, si es larga
    val first = q.split(" ").firstOrNull().orEmpty()
    if (first.length < 4) return null
    val loose = nodes.filter { label(it).contains(first) }
    return loose.firstOrNull { tappable(it) } ?: loose.firstOrNull()
  }

  /** … */
  fun tap(query: String): Boolean {
    val node = find(query) ?: return false
    // WhatsApp (y otras) marcan su campo de texto como no editable: ACTION_CLICK no lo enfoca. Un toque de verdad sí.
    if (node.className?.toString()?.contains("EditText") == true) {
      val r0 = Rect()
      node.getBoundsInScreen(r0)
      if (r0.width() > 0 && r0.height() > 0) {
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val p0 = Path()
        p0.moveTo(r0.exactCenterX(), r0.exactCenterY())
        if (gesture(p0, 60L)) return true
      }
    }
    var target: AccessibilityNodeInfo? = node
    var hops = 0
    while (target != null && !target.isClickable && hops < 5) {
      target = target.parent
      hops++
    }
    if (target != null && target.isClickable) {
      val ok = target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
      if (ok) return true
    }
    val rect = Rect()
    node.getBoundsInScreen(rect)
    if (rect.width() <= 0 || rect.height() <= 0) return false
    val path = Path()
    path.moveTo(rect.exactCenterX(), rect.exactCenterY())
    return gesture(path, 60L)
  }

  fun typeText(text: String): Boolean {
    val nodes = allNodes().filter { it.isVisibleToUser }
    val edit = nodes.firstOrNull { it.isEditable }
      ?: nodes.firstOrNull { it.className?.toString()?.contains("EditText") == true }
      ?: return false
    edit.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
    val args = Bundle()
    args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
    return edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
  }

  /**
   * "busca a mamá": en la app de chat abierta abre el buscador (la lupa), escribe el nombre y toca el resultado
   * para entrar a la conversación. Si la app quedó con el buscador abierto de antes, escribe ahí mismo; si quedó
   * dentro de un chat, vuelve atrás y busca. Llama done(true) si el toque al resultado salió. Hilo principal.
   */
  fun findChat(who: String, done: (Boolean) -> Unit) {
    val main = Handler(Looper.getMainLooper())
    val pk = rootInActiveWindow?.packageName?.toString().orEmpty()
    if (pk !in CHAT_PACKAGES) {
      done(false)
      return
    }
    if (searchField() != null) {
      Log.i(TAG, "findChat: el buscador ya estaba abierto para «$who»")
      typeAndPick(who, main, done)
      return
    }
    val opened = tap("buscar") || tap("search")
    Log.i(TAG, "findChat: buscador=$opened para «$who»")
    if (opened) {
      main.postDelayed({ typeAndPick(who, main, done) }, 900)
      return
    }
    // Está dentro de una conversación (o en otra pestaña): atrás y se intenta la lupa otra vez.
    global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
    main.postDelayed({
      val again = tap("buscar") || tap("search")
      Log.i(TAG, "findChat: atrás y buscador=$again")
      if (again) main.postDelayed({ typeAndPick(who, main, done) }, 900) else done(false)
    }, 900)
  }

  /** El campo del buscador de la app de chat, si está abierto (no es la caja de escribir un mensaje). */
  private fun searchField(): AccessibilityNodeInfo? {
    val nodes = allNodes().filter { it.isVisibleToUser }
    return nodes.firstOrNull {
      (it.isEditable || it.className?.toString().orEmpty().contains("EditText")) &&
        !label(it).contains("mensaje") && !label(it).contains("escribe")
    }
  }

  private fun typeAndPick(who: String, main: Handler, done: (Boolean) -> Unit) {
    val typed = typeText(who)
    Log.i(TAG, "findChat: escrito=$typed")
    // Los resultados de la búsqueda tardan un momento en pintarse: se mira varias veces antes de rendirse.
    pollChatResult(who, 8, main, done)
  }


  private fun pollChatResult(who: String, tries: Int, main: Handler, done: (Boolean) -> Unit) {
    main.postDelayed({
      val hit = chatResult(who)
      if (hit == null) {
        if (tries > 0) {
          pollChatResult(who, tries - 1, main, done)
          return@postDelayed
        }
        Log.i(TAG, "findChat: resultado=false")
        done(false)
        return@postDelayed
      }
      Log.i(TAG, "findChat: resultado=true ${hit.text ?: hit.contentDescription}")
      var target: AccessibilityNodeInfo? = hit
      var hops = 0
      while (target != null && !target.isClickable && hops < 5) {
        target = target.parent
        hops++
      }
      var clicked = target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
      if (!clicked) {
        val r = Rect()
        hit.getBoundsInScreen(r)
        if (r.width() > 0 && r.height() > 0) {
          val pa = Path()
          pa.moveTo(r.exactCenterX(), r.exactCenterY())
          clicked = gesture(pa, 60L)
        }
      }
      Log.i(TAG, "findChat: toque=$clicked")
      done(clicked)
    }, 700)
  }


  /** La fila del resultado con ese nombre: el texto del contacto, nunca el campo de búsqueda. */
  private fun chatResult(who: String): AccessibilityNodeInfo? {
    val q = JecWake.plain(who)
    if (q.isEmpty()) return null
    val rows = allNodes().filter {
      it.isVisibleToUser && !it.isEditable && !it.className?.toString().orEmpty().contains("EditText")
    }
    rows.firstOrNull { label(it) == q && tappable(it) }?.let { return it }
    rows.firstOrNull { label(it) == q }?.let { return it }
    return rows.firstOrNull { label(it).startsWith(q) && tappable(it) }
  }

  fun scroll(down: Boolean): Boolean {
    val scrollable = allNodes().firstOrNull { it.isScrollable && it.isVisibleToUser }
    if (scrollable != null) {
      val ok = scrollable.performAction(
        if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,
      )
      if (ok) return true
    }
    val dm = resources.displayMetrics
    val x = dm.widthPixels / 2f
    val top = dm.heightPixels * 0.3f
    val bottom = dm.heightPixels * 0.72f
    val path = Path()
    if (down) {
      path.moveTo(x, bottom)
      path.lineTo(x, top)
    } else {
      path.moveTo(x, top)
      path.lineTo(x, bottom)
    }
    return gesture(path, 300L)
  }

  fun global(action: Int): Boolean = performGlobalAction(action)

  private fun gesture(path: Path, ms: Long): Boolean {
    if (Build.VERSION.SDK_INT < 24) return false
    return try {
      val stroke = GestureDescription.StrokeDescription(path, 0L, ms)
      val g = GestureDescription.Builder().addStroke(stroke).build()
      dispatchGesture(g, null, null)
    } catch (e: Exception) {
      Log.w(TAG, "gesture: $e")
      false
    }
  }

  // ---------------------------------------------------------------- captura de pantalla y toque por coordenadas

  /**
   * Una captura de la pantalla tal como se ve, ya reducida a JPEG. Android 11 o más. Llama a done una vez, en un
   * hilo propio del servicio; null si no se pudo.
   */
  @Suppress("NewApi")
  fun screenshot(done: (ByteArray?) -> Unit) {
    if (Build.VERSION.SDK_INT < 30) {
      done(null)
      return
    }
    try {
      takeScreenshot(
        Display.DEFAULT_DISPLAY,
        Executors.newSingleThreadExecutor(),
        object : TakeScreenshotCallback {
          override fun onSuccess(result: ScreenshotResult) {
            var bytes: ByteArray? = null
            try {
              val hb = result.hardwareBuffer
              val full = Bitmap.wrapHardwareBuffer(hb, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
              hb.close()
              if (full != null) {
                bytes = ScreenVision.toJpeg(full)
                full.recycle()
              }
            } catch (e: Exception) {
              Log.w(TAG, "shot: $e")
            }
            done(bytes)
          }

          override fun onFailure(errorCode: Int) {
            Log.w(TAG, "screenshot failed: $errorCode")
            done(null)
          }
        },
      )
    } catch (e: Exception) {
      Log.w(TAG, "screenshot: $e")
      done(null)
    }
  }

  /** El tamaño real de la pantalla en píxeles (para las coordenadas del modo agente). */
  fun screenSize(): Pair<Int, Int> {
    return try {
      if (Build.VERSION.SDK_INT >= 30) {
        val b = getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
        b.width() to b.height()
      } else {
        resources.displayMetrics.widthPixels to resources.displayMetrics.heightPixels
      }
    } catch (e: Exception) {
      resources.displayMetrics.widthPixels to resources.displayMetrics.heightPixels
    }
  }

  /** Toca en un punto de la pantalla, en píxeles. */
  fun tapAt(x: Int, y: Int): Boolean {
    val (w, h) = screenSize()
    if (x < 0 || y < 0 || x >= w || y >= h) return false
    val path = Path()
    path.moveTo(x.toFloat(), y.toFloat())
    return gesture(path, 60L)
  }

  companion object {
    private const val TAG = "jec-commands"

    /** Las apps de chat donde "lee el whatsapp" y "responde que…" funcionan. */
    val CHAT_PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger")

    /** Textos que son la barra o los botones de la app de chat, no mensajes. */
    private val CHAT_CHROME = setOf(
      "chats", "llamadas", "novedades", "comunidades", "tu", "escribe un mensaje", "mensaje", "adjuntar",
      "emoji", "camara", "buscar", "mas opciones", "volver", "hoy", "ayer", "en linea", "escribiendo",
    )

    @Volatile
    var instance: JecAccessService? = null

    @Volatile
    var currentPackage: String? = null

    /** Whether the owner turned the service on in the phone's settings. */
    fun enabledInSettings(context: Context): Boolean {
      return try {
        val on = Settings.Secure.getInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
        if (!on) return false
        val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val cls = JecAccessService::class.java.name
        list.split(':').any { it.contains(cls) }
      } catch (e: Exception) {
        false
      }
    }

    fun componentName(context: Context): ComponentName = ComponentName(context, JecAccessService::class.java)
  }
}
