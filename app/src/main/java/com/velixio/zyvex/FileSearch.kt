package com.velixio.zyvex

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

internal const val SEARCH_FOLDER_REQUEST = 69
internal data class LocalMatch(val title: String, val uri: Uri, val mimeType: String)

internal class FileSearch(private val activity: HomeActivity) {
    private val storage = activity.getSharedPreferences("file-search", android.content.Context.MODE_PRIVATE)
    private var index: List<LocalMatch> = decode(storage.getString("index", null))
    private var scanGeneration = 0
    private val scanWorker = Executors.newSingleThreadExecutor()
    private var listUri: Uri? = storage.getString("root", null)?.let(Uri::parse)

    fun description() = if (listUri == null) "Choose a folder to include in local results" else "${index.size} indexed files"

    fun choose() {
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        runCatching { activity.startActivityForResult(picker, SEARCH_FOLDER_REQUEST) }
            .onFailure { activity.toast("Android folder picker unavailable") }
    }

    fun select(uri: Uri, grantedFlags: Int) {
        if (grantedFlags and Intent.FLAG_GRANT_READ_URI_PERMISSION == 0) {
            activity.toast("The picker did not grant read access")
            return
        }
        val granted = runCatching { activity.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }.isSuccess
        if (!granted) { activity.toast("Android could not keep folder access"); return }
        if (listUri != uri) forget()
        listUri = uri
        storage.edit().putString("root", uri.toString()).apply()
        refresh()
    }

    fun forget() {
        scanGeneration++
        listUri?.let { uri -> runCatching { activity.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        listUri = null
        index = emptyList()
        storage.edit().remove("index").remove("root").apply()
    }

    fun refresh() {
        val root = listUri ?: return
        val generation = ++scanGeneration
        scanWorker.execute {
            val result = runCatching { scan(root) }.getOrNull()
            activity.runOnUiThread {
                if (activity.isDestroyed || generation != scanGeneration) return@runOnUiThread
                if (result == null) { activity.toast("Could not read the selected folder"); return@runOnUiThread }
                index = result
                val entries = JSONArray()
                result.forEach { entries.put(JSONObject().put("title", it.title).put("uri", it.uri.toString()).put("type", it.mimeType)) }
                storage.edit().putString("index", entries.toString()).apply()
                if (activity.screen == "settings" && activity.section == "Search") activity.showSettings("Search")
                activity.drawerRefresh?.invoke()
                activity.toast("Indexed ${result.size} files" + if (result.size >= 5000) " (limit reached)" else "")
            }
        }
    }

    fun matches(term: String) = if (term.length < 2) emptyList() else index.asSequence().filter {
        it.title.contains(term, ignoreCase = true)
    }.take(4).toList()

    fun open(match: LocalMatch) {
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(match.uri, match.mimeType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { activity.startActivity(intent) }.onFailure { activity.toast("This file could not be opened") }
    }

    private fun scan(tree: Uri): List<LocalMatch> {
        val queue = ArrayDeque<String>()
        val visited = HashSet<String>()
        queue.add(DocumentsContract.getTreeDocumentId(tree))
        val hits = mutableListOf<LocalMatch>()
        return scanTree(tree, queue, visited, hits)
    }

    private fun scanTree(tree: Uri, queue: ArrayDeque<String>, visited: HashSet<String>, hits: MutableList<LocalMatch>): List<LocalMatch> {
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
        while (queue.isNotEmpty() && visited.size < 500 && hits.size < 5000) {
            val folder = queue.removeFirst()
            if (!visited.add(folder)) continue
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folder)
            activity.contentResolver.query(children, columns, null, null, null)?.use { rows ->
                while (hits.size < 5000 && rows.moveToNext()) {
                    val id = rows.getString(0) ?: continue
                    val type = rows.getString(2) ?: "*/*"
                    if (type == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (queue.size < 500) queue.add(id)
                    } else hits.add(LocalMatch(rows.getString(1) ?: id,
                        DocumentsContract.buildDocumentUriUsingTree(tree, id), type))
                }
            }
        }
        return hits.sortedBy { it.title.lowercase() }
    }

    private fun decode(value: String?): List<LocalMatch> = runCatching {
        val entries = JSONArray(value ?: "[]")
        (0 until entries.length()).mapNotNull { number ->
            entries.optJSONObject(number)?.let { LocalMatch(it.getString("title"), Uri.parse(it.getString("uri")), it.getString("type")) }
        }
    }.getOrDefault(emptyList())
}
