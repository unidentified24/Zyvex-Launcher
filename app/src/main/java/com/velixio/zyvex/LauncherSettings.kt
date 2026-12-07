package com.velixio.zyvex

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.LinearLayout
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
private val accentNames = listOf("Citron", "Coral", "Glacier", "Lilac")
private val themeKeys = listOf("theme", "accent", "customAccent", "font", "iconPack", "radius", "opacity", "wallpaperVisible", "motion")

internal fun HomeActivity.showSettings(sectionName: String = "") {
    section = sectionName
    frame("settings")
    topbar(if (section.isEmpty()) "ZYVEX settings" else section)
    val body = scrollBody()
    fun item(title: String, description: String = "", action: () -> Unit) = body.addSetting(this, title, description, action)
    fun note(message: String) {
        body.addView(text(message, 14f, palette.soft).apply {
            setLineSpacing(dp(4).toFloat(), 1f)
            setPadding(dp(5), dp(10), dp(5), dp(16))
        })
    }
    fun toggle(title: String, key: String, default: Boolean = false) {
        val value = data.state.optBoolean(key, default)
        item(title, if (value) "On" else "Off") { data.change { put(key, !value) }; showSettings(sectionName) }
    }
    fun choice(title: String, key: String, choices: List<String>) {
        item(title, data.state.optString(key, choices.first())) {
            choose(title, choices) { data.change { put(key, choices[it]) }; showSettings(sectionName) }
        }
    }
    fun range(title: String, key: String, fallback: Int, values: IntRange) {
        val value = data.state.optInt(key, fallback)
        item(title, if (key == "rows" && value == 0) "Automatic" else value.toString()) {
            number(title, value, values) { data.change { put(key, it) }; showSettings(sectionName) }
        }
    }
    when (sectionName) {
        "" -> sections.forEach { (name, summary) -> item(name, summary) { showSettings(name) } }
        "Home Screen" -> {
            val default = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == packageName
            item("Default Home app", if (default) "ZYVEX is active" else "Choose ZYVEX in Android") { requestHome() }
            toggle("Dashboard clock", "dashboard", true)
            toggle("Persistent search", "homeSearch")
            range("Dock icon slots", "dockCount", 4, 0..7)
            range("Dock icon size", "dockIcon", 28, 18..42)
            toggle("Dock labels", "dockLabels")
            toggle("Dock background", "dockBackground", true)
            toggle("Search shortcut", "dockSearch", true)
            toggle("App drawer shortcut", "dockDrawer", true)
        }
        "App Drawer" -> {
            toggle("List view", "drawerList")
            range("Drawer columns", "drawerColumns", 4, 3..8)
            item("Manage drawer apps", "Press and hold an app to pin, hide, or mark as a favorite") { showDrawer() }
        }
        "Grid & Layout" -> {
            range("Default columns", "columns", 4, 3..8)
            range("Rows for app placement (0 for automatic)", "rows", 0, 0..12)
            range("Horizontal spacing", "horizontalSpace", 6, 0..16)
            range("Vertical spacing", "verticalSpace", 8, 0..20)
            range("App icon size", "icon", 37, 20..56)
            range("Label text size", "textSize", 10, 8..15)
            toggle("Show home labels", "labels", true)
            choice("Partial row alignment", "gridAlignment", listOf("Start", "Center", "End", "Distribute"))
            note("Page columns can override this default. Press and hold a home icon, select it, then press and drag to rearrange.")
        }
        "Lock Screen" -> {
            body.addView(WidgetViews.render(this, WidgetKind.CLOCK).apply(this, body), LinearLayout.LayoutParams(-1, dp(112)))
            val lock = data.state.optJSONObject("lockTheme") ?: JSONObject()
            fun setLock(key: String, value: Any) {
                data.change { put("lockTheme", JSONObject(lock.toString()).put(key, value)) }
                WidgetViews.worker.execute { WidgetKind.entries.forEach { WidgetViews.refresh(applicationContext, it) } }
                showSettings(sectionName)
            }
            item("Widget theme", lock.optString("theme", "Dark")) {
                val choices = listOf("Dark", "Light", "System")
                choose("Widget theme", choices) { setLock("theme", choices[it]) }
            }
            item("Widget accent", accentNames[lock.optInt("accent").coerceIn(0, accentNames.lastIndex)]) {
                choose("Widget accent", accentNames) { setLock("accent", it) }
            }
            item("Clock settings", "Time format and size") { configureWidget(WidgetKind.CLOCK) }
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
            item("Add home widget", "Choose an Android or ZYVEX widget") { widgets.showPicker() }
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
                    choose(name, actions + listOf("Open an app.", "Open a folder.")) { index ->
                        fun assign(target: String) { data.change { put(key, target) }; showSettings(sectionName) }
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
            choice("Theme", "theme", listOf("Dark", "Light", "System"))
            choice("Clock typography", "font", listOf("Light", "Condensed", "Mono"))
            item("Accent color", accentNames[data.state.optInt("accent").coerceIn(0, accentNames.lastIndex)]) {
                choose("Accent color", accentNames) {
                    data.change { put("accent", it); remove("customAccent") }
                    showSettings(sectionName)
                }
            }
            item("Custom accent", data.state.optString("customAccent").ifBlank { "Use selected accent" }) {
                input("Accent color (#RRGGBB)", data.state.optString("customAccent")) { color ->
                    if (color.isNotEmpty() && !color.matches(Regex("#[A-Fa-f0-9]{6}"))) "Enter #RRGGBB or leave blank"
                    else {
                        data.change { if (color.isEmpty()) remove("customAccent") else put("customAccent", color) }
                        showSettings(sectionName)
                        null
                    }
                }
            }
            item("Icon pack", icons.packs().firstOrNull { it.packageName == data.state.optString("iconPack") }?.title ?: "System icons") {
                val packs = icons.packs()
                choose("Icon pack", listOf("System icons") + packs.map { it.title }) { index ->
                    data.change { put("iconPack", packs.getOrNull(index - 1)?.packageName.orEmpty()) }
                    showSettings(sectionName)
                }
            }
            range("Corner radius", "radius", 22, 4..36)
            val presets = data.state.optJSONObject("presets") ?: JSONObject()
            item("Save theme preset") {
                input("Preset name", "") { name ->
                    if (name.isBlank()) "Enter a preset name" else {
                        val settings = JSONObject()
                        themeKeys.forEach { key -> if (data.state.has(key)) settings.put(key, data.state.get(key)) }
                        data.change { put("presets", JSONObject(presets.toString()).put(name.take(36), settings)) }
                        showSettings(sectionName)
                        null
                    }
                }
            }
            item("Load theme preset", "${presets.length()} saved") {
                val names = presets.keys().asSequence().sorted().toList()
                if (names.isEmpty()) toast("Save a preset first") else choose("Load theme preset", names) {
                    val values = presets.getJSONObject(names[it])
                    data.change { themeKeys.forEach { key -> if (values.has(key)) put(key, values.get(key)) else remove(key) } }
                    showSettings(sectionName)
                }
            }
        }
        "Wallpapers" -> {
            item("Set home wallpaper", "Choose a local image") { pickWallpaper(false) }
            item("Set lock wallpaper", "Choose a local image") { pickWallpaper(true) }
            toggle("Show wallpaper on ZYVEX Home", "wallpaperVisible")
            range("Tint opacity (%)", "opacity", 100, 45..100)
            item("Android wallpaper picker") { system(Intent.ACTION_SET_WALLPAPER) }
        }
        "Search" -> {
            item("Open local search") { showDrawer(true) }
            item("Search a local folder", fileSearch.description()) { fileSearch.choose() }
            item("Refresh file results", "Rescan your selected folder") { fileSearch.refresh() }
            item("Remove folder from search", "Clear the index and remove ZYVEX's access") {
                fileSearch.forget()
                showSettings(sectionName)
            }
            item("Browse local files", "Use Android's document picker") { browseFiles() }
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
            item("Automatic updates", if (automatic) "Daily checks and downloads on unmetered networks" else "Off") {
                prefs.edit().putBoolean("automatic", !automatic).apply()
                Updates.schedule(applicationContext)
                showSettings(sectionName)
            }
            item(if (Updates.hasCredential(this)) "Replace GitHub access token" else "Connect private GitHub repository",
                "Use a fine-grained token with read-only Contents access to Zyvex-Launcher") {
                updateCredentialDialog { showSettings(sectionName) }
            }
            if (Updates.hasCredential(this)) {
                item("Check now", "Check and download the latest signed release") {
                    prefs.edit().putString("status", "Checking GitHub for updates.").apply()
                    showSettings(sectionName)
                    Updates.check(applicationContext) {
                        runOnUiThread {
                            if (!isDestroyed && screen == "settings" && section == sectionName) showSettings(sectionName)
                        }
                    }
                }
                Updates.ready(this)?.let { apk -> item("Install downloaded update") { installApk(apk) } }
                item("Disconnect GitHub", "Remove the saved access token") {
                    Updates.clearCredential(applicationContext)
                    showSettings(sectionName)
                }
            }
            note("Updates never open a prompt while you use ZYVEX. Open these settings when you want to install a downloaded update.")
        }
        "About ZYVEX" -> note("ZYVEX ${packageManager.getPackageInfo(packageName, 0).versionName}\nAndroid ${Build.VERSION.RELEASE} � SDK ${Build.VERSION.SDK_INT}\n${Build.MANUFACTURER} ${Build.MODEL}\n${resources.displayMetrics.densityDpi} dpi")
    }
}

internal fun HomeActivity.configureWidget(kind: WidgetKind) {
    startActivity(Intent(this, WidgetConfiguration::class.java).putExtra("kind", kind.name))
}

private fun LinearLayout.addSetting(activity: HomeActivity, title: String, description: String, command: () -> Unit) {
    val p = activity.palette
    val row = activity.horizontal().apply {
        minimumHeight = activity.dp(60)
        setPadding(activity.dp(15), activity.dp(13), activity.dp(15), activity.dp(13))
        background = surface(p.panel, activity.dp(p.radius), p.border)
        isFocusable = true
        setOnClickListener { command() }
    }
    val content = activity.vertical()
    content.addView(activity.text(title, 15f))
    if (description.isNotBlank()) content.addView(activity.text(description, 12f, p.soft).apply { setPadding(0, activity.dp(6), 0, 0) })
    row.addView(content, LinearLayout.LayoutParams(0, -2, 1f))
    row.addView(activity.text(">", 20f, p.accent).apply { setPadding(activity.dp(10), 0, 0, 0) })
    addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = activity.dp(8) })
}
