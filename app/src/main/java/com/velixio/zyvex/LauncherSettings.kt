package com.velixio.zyvex

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import org.json.JSONObject

private val sections = linkedMapOf(
    "Home Screen" to "Default launcher, home cards, and dock",
    "App Drawer" to "Grid, list, favorites, and hidden apps",
    "Lock Screen" to "Widget appearance and Samsung LockStar",
    "Widgets" to "Clock, battery, weather, calendar, and more",
    "Grid & Layout" to "Columns, rows, labels, icons, and spacing",
    "Gestures" to "Assign actions to touches and swipes",
    "Themes & Appearance" to "Colors, typography, icons, and presets",
    "Wallpapers" to "Local images for home or lock screen",
    "Search" to "Local apps, device settings, and contacts",
    "App Manager" to "Installed apps and local APK files",
    "Privacy" to "Contacts, calendar, media, and weather access",
    "Performance" to "Motion and display details",
    "Backup & Restore" to "Export or import launcher settings",
    "Updates" to "Quiet update checks and installation",
    "About ZYVEX" to "Version and device information"
)

private val groups = linkedMapOf(
    "Personalize" to listOf("Themes & Appearance", "Home Screen", "App Drawer", "Grid & Layout", "Wallpapers"),
    "Features" to listOf("Widgets", "Gestures", "Search", "Lock Screen"),
    "Device and data" to listOf("App Manager", "Privacy", "Backup & Restore", "Updates", "Performance", "About ZYVEX")
)

private val themeKeys = listOf("theme", "accent", "customAccent", "font", "iconPack", "radius", "opacity", "wallpaperVisible", "motion")

private interface SettingsUi {
    fun header(title: String)
    fun item(title: String, description: String = "", action: () -> Unit)
    fun toggle(title: String, value: Boolean, description: String = "", set: (Boolean) -> Unit)
    fun note(message: String)
    fun custom(build: (LinearLayout) -> Unit)
}

private class Entry(val section: String, val title: String, val description: String, val action: () -> Unit)

/** Used by settings search: records every setting without drawing anything. */
private class Collector(private val section: String, private val out: MutableList<Entry>) : SettingsUi {
    override fun header(title: String) {}
    override fun item(title: String, description: String, action: () -> Unit) { out.add(Entry(section, title, description, action)) }
    override fun toggle(title: String, value: Boolean, description: String, set: (Boolean) -> Unit) {
        out.add(Entry(section, title, description.ifBlank { if (value) "On" else "Off" }) { set(!value) })
    }
    override fun note(message: String) {}
    override fun custom(build: (LinearLayout) -> Unit) {}
}

private class ViewUi(private val activity: HomeActivity, private val body: LinearLayout, private val tint: Int) : SettingsUi {
    private fun row(title: String, description: String, trailing: View?, click: () -> Unit) {
        val p = activity.palette
        val row = activity.horizontal().apply {
            minimumHeight = activity.dp(60)
            setPadding(activity.dp(16), activity.dp(12), activity.dp(14), activity.dp(12))
            background = surface(p.panel, activity.dp(p.radius), p.border)
            isFocusable = true
            setOnClickListener { click() }
            pressFeedback()
        }
        val content = activity.vertical()
        content.addView(activity.text(title, 15f))
        if (description.isNotBlank()) content.addView(activity.text(description, 12f, p.soft).apply {
            setPadding(0, activity.dp(5), 0, 0)
        })
        row.addView(content, LinearLayout.LayoutParams(0, -2, 1f))
        trailing?.let { row.addView(it, LinearLayout.LayoutParams(-2, -2).apply { marginStart = activity.dp(10) }) }
        body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = activity.dp(8) })
    }

    override fun header(title: String) {
        body.addView(activity.text(title.uppercase(), 11f, tint, true).apply {
            letterSpacing = .12f
            setPadding(activity.dp(4), activity.dp(14), 0, activity.dp(8))
        })
    }

    override fun item(title: String, description: String, action: () -> Unit) =
        row(title, description, activity.text("›", 20f, tint), action)

    override fun toggle(title: String, value: Boolean, description: String, set: (Boolean) -> Unit) {
        val p = activity.palette
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        val switch = Switch(activity).apply {
            isChecked = value
            isClickable = false
            isFocusable = false
            trackTintList = ColorStateList(states, intArrayOf(tint, p.border))
            thumbTintList = ColorStateList(states, intArrayOf(p.ink, p.soft))
        }
        row(title, description, switch) { set(!value) }
    }

    override fun note(message: String) {
        body.addView(activity.text(message, 14f, activity.palette.soft).apply {
            setLineSpacing(activity.dp(4).toFloat(), 1f)
            setPadding(activity.dp(5), activity.dp(10), activity.dp(5), activity.dp(16))
        })
    }

    override fun custom(build: (LinearLayout) -> Unit) = build(body)
}

private fun fade(color: Int, alpha: Int) = (color and 0x00ffffff) or (alpha shl 24)

private fun HomeActivity.isLight() = Color.luminance(palette.bg) > .5f

private fun HomeActivity.tintFor(name: String): Int {
    val colors = rainbow(isLight())
    return colors[sections.keys.indexOf(name).coerceAtLeast(0) % colors.size]
}

private fun HomeActivity.currentAccent() =
    if (data.state.has("accent")) data.state.optInt("accent").coerceIn(0, accentNames.lastIndex) else AURORA

internal fun HomeActivity.showSettings(sectionName: String = "") {
    section = sectionName
    frame("settings")
    topbar(if (section.isEmpty()) "ZYVEX settings" else section)
    val body = scrollBody()
    if (sectionName.isEmpty()) settingsHome(body) else buildSection(sectionName, ViewUi(this, body, tintFor(sectionName)))
}

private fun HomeActivity.collectEntries(): List<Entry> {
    val out = mutableListOf<Entry>()
    sections.keys.forEach { name ->
        try { buildSection(name, Collector(name, out)) } catch (_: Exception) {}
    }
    return out
}

private fun HomeActivity.settingsHome(body: LinearLayout) {
    val search = EditText(this).apply {
        textSize = 16f
        setTextColor(palette.ink)
        setHintTextColor(palette.soft)
        hint = "Search settings"
        setSingleLine()
        setPadding(dp(16), 0, dp(16), 0)
        background = surface(palette.panel, dp(palette.radius), palette.border)
    }
    body.addView(search, LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(12) })
    val results = vertical()
    val browse = vertical()
    body.addView(results)
    body.addView(browse)

    browse.addView(appearanceCard(), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
    groups.forEach { (title, names) ->
        browse.addView(text(title.uppercase(), 11f, palette.soft, true).apply {
            letterSpacing = .12f
            setPadding(dp(4), dp(14), 0, dp(8))
        })
        names.forEach { name ->
            browse.addView(sectionRow(name), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
    }

    val entries by lazy { collectEntries() }
    fun render(query: String) {
        results.removeAllViews()
        val q = query.trim()
        browse.visibility = if (q.isEmpty()) View.VISIBLE else View.GONE
        if (q.isEmpty()) return
        val hits = entries.filter {
            it.title.contains(q, true) || it.description.contains(q, true) || it.section.contains(q, true)
        }.take(30)
        if (hits.isEmpty()) results.addView(text("No settings match \"$q\"", 14f, palette.soft).apply {
            setPadding(dp(5), dp(10), dp(5), dp(16))
        })
        hits.forEach { results.addView(resultRow(it), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }) }
    }
    search.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { render(s.toString()) }
        override fun afterTextChanged(s: Editable?) {}
    })
}

private fun HomeActivity.appearanceCard(): View {
    val card = vertical().apply {
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = surface(palette.panel, dp(palette.radius), palette.border)
    }
    val custom = data.state.optString("customAccent")
    val current = currentAccent()
    card.addView(text("Accent colour", 13f, palette.soft))
    card.addView(text(if (custom.isNotBlank()) "Custom $custom" else accentNames[current], 15f, palette.accent).apply {
        setPadding(0, dp(3), 0, dp(8))
    })
    card.addView(swatchRow(if (custom.isNotBlank()) -1 else current) { index ->
        data.change { put("accent", index); remove("customAccent") }
        showSettings()
    })
    val active = data.state.optString("theme").ifEmpty { "Dark" }
    val chips = horizontal().apply { setPadding(0, dp(12), 0, 0) }
    listOf("Dark", "Light", "System").forEachIndexed { index, name ->
        chips.addView(action(name, compact = true, filled = name == active) {
            data.change { put("theme", name) }
            showSettings()
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (index > 0) marginStart = dp(6) })
    }
    card.addView(chips)
    return card
}

private fun HomeActivity.swatchRow(selected: Int, pick: (Int) -> Unit): View {
    val row = horizontal()
    val light = isLight()
    val accentSet = Palette.accents(light)
    val extras = Palette.auroraExtras(light)
    for (index in 0..AURORA) {
        val dot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (index == AURORA) {
                    orientation = GradientDrawable.Orientation.TL_BR
                    setColors(intArrayOf(accentSet[index], extras[0], extras[1]))
                } else setColor(accentSet[index])
                if (index == selected) setStroke(dp(3), palette.ink) else setStroke(dp(1), palette.border)
            }
        }
        val cell = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            contentDescription = accentNames[index]
            isFocusable = true
            setOnClickListener { pick(index) }
            pressFeedback()
            addView(dot, LinearLayout.LayoutParams(dp(28), dp(28)))
        }
        row.addView(cell, LinearLayout.LayoutParams(0, dp(44), 1f))
    }
    return row
}

private fun HomeActivity.sectionRow(name: String): View {
    val tint = tintFor(name)
    val row = horizontal().apply {
        minimumHeight = dp(64)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = surface(palette.panel, dp(palette.radius), palette.border)
        isFocusable = true
        setOnClickListener { showSettings(name) }
        pressFeedback()
    }
    row.addView(text(name.first().toString(), 16f, tint).apply {
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        background = surface(fade(tint, 0x2e), dp(12))
    }, LinearLayout.LayoutParams(dp(40), dp(40)))
    val content = vertical().apply { setPadding(dp(14), 0, dp(8), 0) }
    content.addView(text(name, 15f))
    content.addView(text(sections[name].orEmpty(), 12f, palette.soft).apply { setPadding(0, dp(4), 0, 0) })
    row.addView(content, LinearLayout.LayoutParams(0, -2, 1f))
    row.addView(text("›", 20f, tint))
    return row
}

private fun HomeActivity.resultRow(hit: Entry): View {
    val tint = tintFor(hit.section)
    val row = vertical().apply {
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = surface(palette.panel, dp(palette.radius), palette.border)
        isFocusable = true
        setOnClickListener { hit.action() }
        pressFeedback()
    }
    row.addView(text(hit.title, 15f))
    row.addView(text(listOf(hit.section, hit.description).filter { it.isNotBlank() }.joinToString("  ·  "), 12f, tint)
        .apply { setPadding(0, dp(4), 0, 0) })
    return row
}

private fun HomeActivity.buildSection(sectionName: String, ui: SettingsUi) {
    val redraw = { showSettings(sectionName) }
    fun item(title: String, description: String = "", action: () -> Unit) = ui.item(title, description, action)
    fun note(message: String) = ui.note(message)
    fun toggle(title: String, key: String, default: Boolean = false) =
        ui.toggle(title, data.state.optBoolean(key, default)) { value -> data.change { put(key, value) }; redraw() }
    fun choice(title: String, key: String, choices: List<String>) {
        item(title, data.state.optString(key, choices.first())) {
            choose(title, choices) { data.change { put(key, choices[it]) }; redraw() }
        }
    }
    fun range(title: String, key: String, fallback: Int, values: IntRange) {
        val value = data.state.optInt(key, fallback)
        item(title, if (key == "rows" && value == 0) "Automatic" else value.toString()) {
            number(title, value, values) { data.change { put(key, it) }; redraw() }
        }
    }
    when (sectionName) {
        "Home Screen" -> {
            val default = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == packageName
            ui.header("Launcher")
            item("Default Home app", if (default) "ZYVEX is active" else "Choose ZYVEX in Android") { requestHome() }
            ui.header("Home cards")
            toggle("Dashboard clock", "dashboard", true)
            toggle("Persistent search", "homeSearch", true)
            ui.header("Dock")
            range("Dock icon slots", "dockCount", 4, 0..7)
            range("Dock icon size", "dockIcon", 28, 18..42)
            toggle("Dock labels", "dockLabels")
            toggle("Dock background", "dockBackground", true)
            toggle("Search shortcut", "dockSearch", false)
            toggle("App drawer shortcut", "dockDrawer", true)
        }
        "App Drawer" -> {
            ui.header("Layout")
            toggle("List view", "drawerList")
            range("Drawer columns", "drawerColumns", 4, 3..8)
            ui.header("Apps")
            item("Manage drawer apps", "Press and hold an app to pin, hide, or mark as a favorite") { showDrawer() }
        }
        "Grid & Layout" -> {
            ui.header("Grid")
            range("Default columns", "columns", 4, 3..8)
            range("Rows for app placement (0 for automatic)", "rows", 0, 0..12)
            range("Horizontal spacing", "horizontalSpace", 6, 0..16)
            range("Vertical spacing", "verticalSpace", 8, 0..20)
            choice("Partial row alignment", "gridAlignment", listOf("Start", "Center", "End", "Distribute"))
            ui.header("Icons and labels")
            range("App icon size", "icon", 37, 20..56)
            range("Label text size", "textSize", 10, 8..15)
            toggle("Show home labels", "labels", true)
            note("Page columns can override this default. Press and hold a home icon, select it, then press and drag to rearrange.")
        }
        "Lock Screen" -> {
            ui.custom { box ->
                box.addView(WidgetViews.render(this, WidgetKind.CLOCK).apply(this, box), LinearLayout.LayoutParams(-1, dp(112)))
            }
            val lock = data.state.optJSONObject("lockTheme") ?: JSONObject()
            fun setLock(key: String, value: Any) {
                data.change { put("lockTheme", JSONObject(lock.toString()).put(key, value)) }
                WidgetViews.worker.execute { WidgetKind.entries.forEach { WidgetViews.refresh(applicationContext, it) } }
                redraw()
            }
            ui.header("Widget look")
            item("Widget theme", lock.optString("theme", "Dark")) {
                val choices = listOf("Dark", "Light", "System")
                choose("Widget theme", choices) { setLock("theme", choices[it]) }
            }
            item("Widget accent", accentNames[lock.optInt("accent").coerceIn(0, accentNames.lastIndex)]) {
                choose("Widget accent", accentNames) { setLock("accent", it) }
            }
            item("Clock settings", "Time format and size") { configureWidget(WidgetKind.CLOCK) }
            ui.header("Lock screen")
            item("Lock-screen wallpaper", "Select a local image") { pickWallpaper(true) }
            item("Samsung LockStar", "Open LockStar or its Galaxy Store listing") {
                val pkg = "com.samsung.systemui.lockstar"
                val link = Intent(Intent.ACTION_VIEW, Uri.parse("https://galaxystore.samsung.com/detail/$pkg"))
                runCatching { startActivity(packageManager.getLaunchIntentForPackage(pkg) ?: link) }
                    .onFailure { toast("LockStar could not be opened") }
            }
            note("In Good Lock, open LockStar and edit the lock screen. Open its app widget picker and select a ZYVEX widget if listed. Check Always On Display separately. The same widgets are available on Home.")
        }
        "Widgets" -> {
            ui.header("Home widgets")
            item("Add home widget", "Choose an Android or ZYVEX widget") { widgets.showPicker() }
            ui.header("ZYVEX widgets")
            WidgetKind.entries.forEach { kind -> item("ZYVEX ${kind.label}", "Configure widget defaults") { configureWidget(kind) } }
        }
        "Gestures" -> {
            val defaults = linkedMapOf("Swipe up" to "App drawer", "Swipe down" to "None", "Double tap" to "None",
                "Long press" to "Edit layout", "Pinch" to "Edit layout", "Two-finger tap" to "None")
            val actions = listOf("None", "App drawer", "Search", "Settings", "Android settings", "Edit layout", "Next page", "Previous page")
            defaults.forEach { (name, default) ->
                val key = "gesture:$name"
                val command = data.state.optString(key, default)
                item(name, app(command.removePrefix("app:"))?.title ?: folder(command)?.optString("name") ?: command) {
                    choose(name, actions + listOf("Open an app…", "Open a folder…")) { index ->
                        fun assign(target: String) { data.change { put(key, target) }; redraw() }
                        when (index) {
                            actions.size -> choose("Open an app", apps.map { it.title }) { assign("app:" + apps[it].key) }
                            actions.size + 1 -> {
                                val folders = data.state.optJSONObject("folders")?.keys()?.asSequence()?.toList().orEmpty()
                                if (folders.isEmpty()) toast("Create a folder on Home first")
                                else choose("Open a folder", folders.map { folder(it)?.optString("name").orEmpty() }) { assign(folders[it]) }
                            }
                            else -> assign(actions[index])
                        }
                    }
                }
            }
            note("Swipe left or right to navigate home pages.")
        }
        "Themes & Appearance" -> {
            val custom = data.state.optString("customAccent")
            ui.header("Colors")
            ui.custom { box ->
                box.addView(swatchRow(if (custom.isNotBlank()) -1 else currentAccent()) { index ->
                    data.change { put("accent", index); remove("customAccent") }
                    redraw()
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            }
            choice("Theme", "theme", listOf("Dark", "Light", "System"))
            item("Accent color", if (custom.isNotBlank()) "Custom" else accentNames[currentAccent()]) {
                choose("Accent color", accentNames) {
                    data.change { put("accent", it); remove("customAccent") }
                    redraw()
                }
            }
            item("Custom accent", custom.ifBlank { "Use selected accent" }) {
                input("Accent color (#RRGGBB)", data.state.optString("customAccent")) { color ->
                    if (color.isNotEmpty() && !color.matches(Regex("#[A-Fa-f0-9]{6}"))) "Enter #RRGGBB or leave blank"
                    else {
                        data.change { if (color.isEmpty()) remove("customAccent") else put("customAccent", color) }
                        redraw()
                        null
                    }
                }
            }
            ui.header("Style")
            choice("Clock typography", "font", listOf("Light", "Condensed", "Mono"))
            item("Icon pack", icons.packs().firstOrNull { it.packageName == data.state.optString("iconPack") }?.title ?: "System icons") {
                val packs = icons.packs()
                choose("Icon pack", listOf("System icons") + packs.map { it.title }) { index ->
                    data.change { put("iconPack", packs.getOrNull(index - 1)?.packageName.orEmpty()) }
                    redraw()
                }
            }
            range("Corner radius", "radius", 22, 4..36)
            ui.header("Presets")
            val presets = data.state.optJSONObject("presets") ?: JSONObject()
            item("Save theme preset", "Keep the current colors and style") {
                input("Preset name", "") { name ->
                    if (name.isBlank()) "Enter a preset name" else {
                        val settings = JSONObject()
                        themeKeys.forEach { key -> if (data.state.has(key)) settings.put(key, data.state.get(key)) }
                        data.change { put("presets", JSONObject(presets.toString()).put(name.take(36), settings)) }
                        redraw()
                        null
                    }
                }
            }
            item("Load theme preset", "${presets.length()} saved") {
                val names = presets.keys().asSequence().sorted().toList()
                if (names.isEmpty()) toast("Save a preset first") else choose("Load theme preset", names) {
                    val values = presets.getJSONObject(names[it])
                    data.change { themeKeys.forEach { key -> if (values.has(key)) put(key, values.get(key)) else remove(key) } }
                    redraw()
                }
            }
        }
        "Wallpapers" -> {
            ui.header("Pictures")
            item("Set home wallpaper", "Choose a local image") { pickWallpaper(false) }
            item("Set lock wallpaper", "Choose a local image") { pickWallpaper(true) }
            item("Android wallpaper picker") { system(Intent.ACTION_SET_WALLPAPER) }
            ui.header("On ZYVEX Home")
            toggle("Show wallpaper on ZYVEX Home", "wallpaperVisible")
            range("Tint opacity (%)", "opacity", 100, 45..100)
        }
        "Search" -> {
            ui.header("Search")
            item("Open local search") { showDrawer(true) }
            ui.header("Files")
            item("Search a local folder", fileSearch.description()) { fileSearch.choose() }
            item("Refresh file results", "Rescan your selected folder") { fileSearch.refresh() }
            item("Remove folder from search", "Clear the index and remove ZYVEX's access") {
                fileSearch.forget()
                redraw()
            }
            item("Browse local files", "Use Android's document picker") { browseFiles() }
            ui.header("Contacts")
            item("Enable contacts search", "Names appear in local search when allowed") { requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 12) }
        }
        "App Manager" -> {
            item("Inspect and install an APK", "View a local APK's package and version") { pickApk() }
            item("Installed launchable apps", "${apps.size} available") {
                choose("Android app info", apps.map { it.title }) { details(apps[it]) }
            }
        }
        "Privacy" -> {
            note("Launcher settings stay on this device. An optional weather widget sends the coordinates you enter to Open-Meteo. Calendar and contacts are read locally with Android permission.")
            ui.header("Access")
            item("Calendar access", if (checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) "Allowed" else "Tap to allow") {
                requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), 11)
            }
            item("Contacts access", if (checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) "Allowed" else "Tap to allow") {
                requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 12)
            }
            item("ZYVEX app permissions") { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
            item("Music widget access", "Android notification access supplies media titles") { system(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
        }
        "Performance" -> {
            toggle("Screen transition animations", "motion", true)
            @Suppress("DEPRECATION")
            val rate = windowManager.defaultDisplay.refreshRate
            note("Display refresh rate: ${rate.toInt()} Hz. Launcher startup and app search work offline.")
        }
        "Backup & Restore" -> {
            item("Export settings and layouts", "Save a local JSON file") { pickBackup(true) }
            item("Restore settings and layouts", "Open a ZYVEX JSON backup") { pickBackup(false) }
            note("Backups include layouts, theme presets, gestures, and ZYVEX widget defaults. On a new device, add Android widget instances again.")
        }
        "Updates" -> {
            val prefs = Updates.preferences(this)
            val automatic = prefs.getBoolean("automatic", true)
            note(Updates.status(this))
            ui.toggle("Automatic updates", automatic, "Daily checks and downloads on unmetered networks") {
                prefs.edit().putBoolean("automatic", !automatic).apply()
                Updates.schedule(applicationContext)
                redraw()
            }
            item(if (Updates.hasCredential(this)) "Replace GitHub access token" else "Connect private GitHub repository",
                "Use a fine-grained token with read-only Contents access to Zyvex-Launcher") {
                updateCredentialDialog { redraw() }
            }
            if (Updates.hasCredential(this)) {
                item("Check now", "Check and download the latest signed release") {
                    prefs.edit().putString("status", "Checking GitHub for updates.").apply()
                    redraw()
                    Updates.check(applicationContext) {
                        runOnUiThread {
                            if (!isDestroyed && screen == "settings" && section == sectionName) showSettings(sectionName)
                        }
                    }
                }
                Updates.ready(this)?.let { apk -> item("Install downloaded update") { installApk(apk) } }
                item("Disconnect GitHub", "Remove the saved access token") {
                    Updates.clearCredential(applicationContext)
                    redraw()
                }
            }
            note("Updates never open a prompt while you use ZYVEX. Open these settings when you want to install a downloaded update.")
        }
        "About ZYVEX" -> note("ZYVEX ${packageManager.getPackageInfo(packageName, 0).versionName}\nAndroid ${Build.VERSION.RELEASE} · SDK ${Build.VERSION.SDK_INT}\n${Build.MANUFACTURER} ${Build.MODEL}\n${resources.displayMetrics.densityDpi} dpi")
    }
}

internal fun HomeActivity.configureWidget(kind: WidgetKind) {
    startActivity(Intent(this, WidgetConfiguration::class.java).putExtra("kind", kind.name))
}
