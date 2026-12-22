package dev.apx.voice.commands

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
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

  fun find(query: String): AccessibilityNodeInfo? {
    val q = JecWake.plain(query)
    if (q.isEmpty()) return null
    val nodes = allNodes().filter { it.isVisibleToUser }
    val exact = nodes.firstOrNull { label(it) == q }
    if (exact != null) return exact
    val contains = nodes.firstOrNull { label(it).contains(q) }
    if (contains != null) return contains
    val first = q.split(" ").firstOrNull().orEmpty()
    return if (first.length >= 4) nodes.firstOrNull { label(it).contains(first) } else null
  }

  fun tap(query: String): Boolean {
    val node = find(query) ?: return false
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
