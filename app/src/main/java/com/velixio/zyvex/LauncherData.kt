package com.velixio.zyvex

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.UserHandle
import android.os.UserManager
import org.json.JSONArray
import org.json.JSONObject
import java.text.Collator

internal fun JSONArray.strings() = (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }
internal fun JSONObject.strings(key: String) = optJSONArray(key)?.strings().orEmpty()

/** A readable name for an app that is not in the current list (for example while it updates). */
internal fun fallbackTitle(key: String): String =
    key.substringAfter(':').substringBefore('/').substringAfterLast('.')
        .replaceFirstChar { it.uppercase() }.ifBlank { "App" }

internal class LauncherData(context: Context) {
    private val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    var state = runCatching { JSONObject(prefs.getString("state", "{}")!!) }.getOrDefault(JSONObject())
        private set
    private val undo = ArrayDeque<String>()
    private val redo = ArrayDeque<String>()

    fun change(record: Boolean = true, update: JSONObject.() -> Unit) {
        if (record) {
            undo.addLast(state.toString())
            if (undo.size > 24) undo.removeFirst()
            redo.clear()
        }
        state.update()
        persist()
    }

    fun step(forward: Boolean): Boolean {
        val source = if (forward) redo else undo
        val target = if (forward) undo else redo
        val next = source.removeLastOrNull() ?: return false
        val widgets = state.optJSONArray("widgets") ?: JSONArray()
        target.addLast(state.toString())
        state = JSONObject(next).put("widgets", widgets)
        persist()
        return true
    }

    fun restore(json: JSONObject) {
        require(json.optInt("version") == 1)
        val next = json.getJSONObject("launcher")
        next.put("widgets", state.optJSONArray("widgets") ?: JSONArray())
        change { keys().asSequence().toList().forEach { remove(it) }; next.keys().forEach { put(it, next.get(it)) } }
    }

    fun page(id: Int): List<String> = state.optJSONArray("pages")?.optJSONArray(id)?.strings().orEmpty()
    fun pageCount() = (state.optJSONArray("pages")?.length() ?: 1).coerceIn(1, 32)

    fun setPage(index: Int, entries: List<String>) = change {
        val pages = optJSONArray("pages") ?: JSONArray()
        pages.put(index, JSONArray(entries))
        put("pages", pages)
    }

    fun columns(page: Int) = state.optJSONObject("columnsByPage")?.optInt(page.toString(), 0)?.takeIf { it in 3..8 }
        ?: state.optInt("columns", 4).coerceIn(3, 8)

    fun setColumns(page: Int, columns: Int) = change {
        val overrides = optJSONObject("columnsByPage") ?: JSONObject()
        overrides.put(page.toString(), columns)
        put("columnsByPage", overrides)
    }

    fun forBackup() = JSONObject(state.toString()).apply { remove("widgets") }
    private fun persist() { prefs.edit().putString("state", state.toString()).apply() }
}

internal data class Launchable(
    val key: String,
    val title: String,
    val component: ComponentName,
    val user: UserHandle,
    val category: String,
    val installed: Long,
    val icon: () -> Drawable
)

internal class AppCatalog(private val context: Context) {
    val launcher = context.getSystemService(LauncherApps::class.java)
    private val users = context.getSystemService(UserManager::class.java)

    fun load(): List<Launchable> {
        val collator = Collator.getInstance()
        return launcher.profiles.flatMap { profile ->
            val serial = users.getSerialNumberForUser(profile)
            runCatching { launcher.getActivityList(null, profile) }.getOrDefault(emptyList()).map { info ->
                val app = info.applicationInfo
                val installed = runCatching { info.firstInstallTime }.getOrDefault(0L)
                val category = android.content.pm.ApplicationInfo.getCategoryTitle(context, app.category)?.toString() ?: "Other"
                Launchable("${serial}:${info.componentName.flattenToString()}", info.label.toString(),
                    info.componentName, profile, category, installed) { info.getBadgedIcon(0) }
            }
        }.filter { it.component.packageName != context.packageName }
            .sortedWith { a, b -> collator.compare(a.title, b.title) }
    }

    fun open(app: Launchable) = launcher.startMainActivity(app.component, app.user, null, null)
    fun details(app: Launchable) = launcher.startAppDetailsActivity(app.component, app.user, null, null)

    fun shortcuts(app: Launchable): List<android.content.pm.ShortcutInfo> {
        if (!launcher.hasShortcutHostPermission()) return emptyList()
        val request = LauncherApps.ShortcutQuery()
            .setPackage(app.component.packageName)
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)
        return runCatching { launcher.getShortcuts(request, app.user).orEmpty().filter { it.isEnabled }.take(8) }
            .getOrDefault(emptyList())
    }

    fun openShortcut(app: Launchable, shortcut: android.content.pm.ShortcutInfo) =
        launcher.startShortcut(app.component.packageName, shortcut.id, null, null, app.user)

    fun defaultApps(apps: List<Launchable>): List<String> {
        val preferred = listOf("phone", "messages", "camera", "gallery", "chrome", "settings", "calendar", "clock")
        val selected = preferred.mapNotNull { name -> apps.firstOrNull { it.title.equals(name, ignoreCase = true) } }
        return (selected + apps).distinctBy { it.key }.take(8).map { it.key }
    }
}
