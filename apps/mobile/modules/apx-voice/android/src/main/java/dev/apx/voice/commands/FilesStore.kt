package dev.apx.voice.commands

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import dev.apx.voice.JecWake

/**
 * The folder the owner chose once with the system picker (SAF): read and create text files inside it without asking
 * for the "all files" permission. The grant stays across reboots.
 */
class FilesStore(context: Context) {
  private val app = context.applicationContext
  private val prefs = app.getSharedPreferences("jec.files", Context.MODE_PRIVATE)

  var tree: Uri?
    get() = prefs.getString("tree", null)?.let { Uri.parse(it) }
    set(v) = prefs.edit().putString("tree", v?.toString()).apply()

  /** The folder's shown name ("Documentos", "JecAgent"…), empty when none was chosen. */
  val folderName: String
    get() {
      val t = tree ?: return ""
      val seg = t.lastPathSegment ?: return ""
      val decoded = Uri.decode(seg)
      return decoded.substringAfter(":").substringAfterLast("/").ifBlank { decoded }
    }

  data class Doc(val id: String, val name: String, val mime: String)

  fun docs(): List<Doc> {
    val t = tree ?: return emptyList()
    val out = ArrayList<Doc>()
    try {
      val parent = DocumentsContract.getTreeDocumentId(t)
      val children = DocumentsContract.buildChildDocumentsUriUsingTree(t, parent)
      val cols = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
      )
      app.contentResolver.query(children, cols, null, null, null)?.use { c ->
        while (c.moveToNext()) {
          val id = c.getString(0) ?: continue
          val name = c.getString(1) ?: continue
          val mime = c.getString(2) ?: ""
          if (mime != DocumentsContract.Document.MIME_TYPE_DIR) out.add(Doc(id, name, mime))
        }
      }
    } catch (e: Exception) {
      Log.w(PhoneActions.TAG, "files list: $e")
    }
    return out.sortedBy { it.name.lowercase() }
  }

  fun names(): List<String> = docs().map { it.name }

  private fun find(name: String): Doc? {
    val q = JecWake.plain(name)
    if (q.isEmpty()) return null
    val all = docs()
    return all.firstOrNull { JecWake.plain(it.name) == q }
      ?: all.firstOrNull { JecWake.plain(it.name).removeSuffix(" txt").removeSuffix(" md") == q }
      ?: all.firstOrNull { JecWake.plain(it.name).contains(q) }
  }

  /** The text of a file (up to [max] characters), or null when it is not there. */
  fun read(name: String, max: Int = 6000): String? {
    val t = tree ?: return null
    val doc = find(name) ?: return null
    return try {
      val uri = DocumentsContract.buildDocumentUriUsingTree(t, doc.id)
      app.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8).take(max) }
    } catch (e: Exception) {
      Log.w(PhoneActions.TAG, "file read: $e")
      null
    }
  }

  /** Creates the file (or overwrites it when there is one with that name) and returns the name it got. */
  fun save(name: String, text: String): String? {
    val t = tree ?: return null
    val clean = name.trim().ifEmpty { "nota" }
    val fileName = if (clean.endsWith(".txt") || clean.endsWith(".md")) clean else "$clean.txt"
    return try {
      val existing = docs().firstOrNull { JecWake.plain(it.name) == JecWake.plain(fileName) }
      val uri = if (existing != null) {
        DocumentsContract.buildDocumentUriUsingTree(t, existing.id)
      } else {
        val parent = DocumentsContract.buildDocumentUriUsingTree(t, DocumentsContract.getTreeDocumentId(t))
        DocumentsContract.createDocument(app.contentResolver, parent, "text/plain", fileName) ?: return null
      }
      app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } ?: return null
      existing?.name ?: fileName
    } catch (e: Exception) {
      Log.w(PhoneActions.TAG, "file save: $e")
      null
    }
  }
}
