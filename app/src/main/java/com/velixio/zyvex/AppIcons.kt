package com.velixio.zyvex

import android.content.Intent
import android.graphics.ImageDecoder
import android.graphics.drawable.Drawable
import android.net.Uri
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.UUID

internal const val ICON_DOCUMENT = 67
private val iconFileName = Regex("[a-f0-9-]{36}\\.png")
internal data class IconPack(val packageName: String, val title: String)

internal class AppIcons(private val activity: HomeActivity) {
    private var current = ""
    private var resources: android.content.res.Resources? = null
    private var mappings = emptyMap<String, String>()

    fun packs(): List<IconPack> {
        val actions = listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.anddoes.launcher.THEME")
        return actions.flatMap { action ->
            activity.packageManager.queryIntentActivities(Intent(action), 0).map {
                IconPack(it.activityInfo.packageName, it.loadLabel(activity.packageManager).toString())
            }
        }.distinctBy { it.packageName }.sortedBy { it.title.lowercase() }
    }

    private val cache = HashMap<String, Drawable.ConstantState>()

    private val system = java.util.concurrent.ConcurrentHashMap<String, Drawable.ConstantState>()

    fun clear() { cache.clear(); system.clear() }

    /** Loads a system icon ahead of time, off the main thread, so tiles draw instantly. */
    fun warm(app: Launchable) {
        if (system.containsKey(app.key)) return
        runCatching { app.icon().constantState?.let { system[app.key] = it } }
    }

    private fun systemIcon(app: Launchable): Drawable =
        system[app.key]?.newDrawable()?.mutate()
            ?: app.icon().also { drawable -> drawable.constantState?.let { system[app.key] = it } }

    fun drawable(app: Launchable): Drawable {
        val custom = activity.data.state.optJSONObject("customIcons")?.optString(app.key).orEmpty()
        val key = app.key + "|" + activity.data.state.optString("iconPack") + "|" + custom
        cache[key]?.let { return it.newDrawable().mutate() }
        val loaded = load(app)
        loaded.constantState?.let { cache[key] = it }
        return loaded
    }

    private fun load(app: Launchable): Drawable {
        val icon = activity.data.state.optJSONObject("customIcons")?.optString(app.key).orEmpty()
        if (icon.matches(iconFileName)) {
            val file = File(File(activity.filesDir, "icons"), icon)
            runCatching { Drawable.createFromPath(file.path) }.getOrNull()?.let { return it }
        }
        val pack = activity.data.state.optString("iconPack")
        if (pack != current) loadPack(pack)
        val key = app.component.flattenToString()
        val name = mappings[key] ?: mappings[app.component.flattenToShortString()]
        if (name != null) {
            val res = resources
            if (res != null) runCatching {
                val id = res.getIdentifier(name, "drawable", current)
                if (id == 0) null else res.getDrawable(id, null)
            }.getOrNull()?.let { return it }
        }
        return systemIcon(app)
    }

    private fun loadPack(pack: String) {
        current = pack
        resources = null
        mappings = emptyMap()
        if (pack.isEmpty()) return
        runCatching {
            val res = activity.packageManager.getResourcesForApplication(pack)
            resources = res
            val id = res.getIdentifier("appfilter", "xml", pack)
            mappings = if (id != 0) res.getXml(id).use { parse(it) }
            else res.assets.open("appfilter.xml").use { stream ->
                val parser = android.util.Xml.newPullParser()
                parser.setInput(stream, null)
                parse(parser)
            }
        }
    }

    private fun parse(parser: XmlPullParser) = buildMap {
        var type = parser.eventType
        while (type != XmlPullParser.END_DOCUMENT) {
            if (type == XmlPullParser.START_TAG && parser.name == "item") {
                val key = parser.getAttributeValue(null, "component")?.removePrefix("ComponentInfo{")?.removeSuffix("}")
                val name = parser.getAttributeValue(null, "drawable")
                if (!key.isNullOrBlank() && !name.isNullOrBlank()) put(key, name)
            }
            type = parser.next()
        }
    }
}

internal fun HomeActivity.pickIcon(key: String) {
    pendingIcon = key
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
    runCatching { startActivityForResult(intent, ICON_DOCUMENT) }.onFailure { toast("Image picker unavailable") }
}

internal fun HomeActivity.saveIcon(uri: Uri) {
    val key = pendingIcon ?: return
    pendingIcon = null
    val saved = runCatching {
        val source = ImageDecoder.createSource(contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val size = maxOf(info.size.width, info.size.height)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            if (size > 192) decoder.setTargetSize((info.size.width * 192L / size).toInt().coerceAtLeast(1),
                (info.size.height * 192L / size).toInt().coerceAtLeast(1))
        }
        val file = File(File(filesDir, "icons").apply { mkdirs() }, UUID.randomUUID().toString() + ".png")
        bitmap.useIcon { file.outputStream().use { output -> check(compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output)) } }
        file.name
    }.getOrNull()
    if (saved == null) { toast("Could not read the icon image"); return }
    data.change {
        val map = optJSONObject("customIcons") ?: JSONObject()
        put("customIcons", map.put(key, saved))
    }
    if (screen == "home") showHome() else if (screen == "drawer") showDrawer()
}

private inline fun android.graphics.Bitmap.useIcon(block: android.graphics.Bitmap.() -> Unit) {
    try { block() } finally { recycle() }
}
