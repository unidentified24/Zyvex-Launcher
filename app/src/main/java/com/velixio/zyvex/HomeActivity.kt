package com.velixio.zyvex

import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import kotlin.math.abs

class HomeActivity : Activity() {
    internal lateinit var data: LauncherData
    internal lateinit var catalog: AppCatalog
    internal lateinit var icons: AppIcons
    internal lateinit var fileSearch: FileSearch
    internal var pendingInstall: String? = null
    internal var pendingIcon: String? = null
    internal var drawerRefresh: (() -> Unit)? = null
    internal lateinit var widgets: NativeWidgetHost
    internal lateinit var palette: Palette
    internal lateinit var root: LinearLayout
    internal var apps = emptyList<Launchable>()
    internal var page = 0
    internal var screen = "home"
    internal var section = ""
    internal val selected = linkedSetOf<String>()
    internal var drawerFilter = "All"
    internal var drawerQuery = ""
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = Runnable {
        loadApps()
        if (screen == "home") showHome()
        if (screen == "drawer") drawerRefresh?.invoke()
    }
    private var registered = false
    private val updates = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) = refreshApps()
        override fun onPackageAdded(packageName: String, user: UserHandle) = refreshApps()
        override fun onPackageChanged(packageName: String, user: UserHandle) = refreshApps()
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = refreshApps()
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = refreshApps()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        data = LauncherData(this)
        catalog = AppCatalog(this)
        icons = AppIcons(this)
        fileSearch = FileSearch(this)
        pendingInstall = savedInstanceState?.getString("pendingInstall")
        pendingIcon = savedInstanceState?.getString("icon")
        widgets = NativeWidgetHost(this, savedInstanceState)
        page = savedInstanceState?.getInt("page") ?: data.state.optInt("activePage", 0)
        loadApps()
        Updates.schedule(applicationContext)
        showHome()
        route(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!route(intent)) showHome()
    }

    private fun route(intent: Intent): Boolean = when (intent.action) {
        "com.velixio.zyvex.WIDGETS" -> { showSettings("Widgets"); true }
        "com.velixio.zyvex.SHORTCUT" -> { app(intent.getStringExtra("appKey").orEmpty())?.let(::openApp); true }
        else -> false
    }

    override fun onStart() {
        super.onStart()
        runCatching { widgets.start() }
        registered = runCatching { catalog.launcher.registerCallback(updates) }.isSuccess
        refreshApps()
    }

    override fun onStop() {
        if (registered) catalog.launcher.unregisterCallback(updates)
        registered = false
        handler.removeCallbacks(refresh)
        widgets.stop()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("page", page)
        widgets.save(outState)
        outState.putString("icon", pendingIcon)
        outState.putString("pendingInstall", pendingInstall)
    }

    @Deprecated("Uses the platform widget and document activity result flows")
    override fun onActivityResult(requestCode: Int, resultCode: Int, result: Intent?) {
        super.onActivityResult(requestCode, resultCode, result)
        if (!widgets.onResult(requestCode, resultCode)) handleDocumentResult(requestCode, resultCode, result)
    }

    @Deprecated("Uses Android's Home back behavior")
    override fun onBackPressed() {
        when {
            screen == "settings" && section.isNotEmpty() -> showSettings()
            screen != "home" || selected.isNotEmpty() -> { selected.clear(); showHome() }
            else -> super.onBackPressed()
        }
    }

    private fun refreshApps() {
        handler.removeCallbacks(refresh)
        handler.postDelayed(refresh, 220)
    }

    private fun loadApps() {
        apps = runCatching { catalog.load() }.getOrDefault(emptyList())
        if (apps.isNotEmpty() && !data.state.has("pages")) {
            val initial = catalog.defaultApps(apps)
            data.change(false) {
                put("pages", JSONArray().put(JSONArray(initial)))
                put("dock", JSONArray(initial.take(4)))
            }
        }
    }

    internal fun app(key: String) = apps.firstOrNull { it.key == key }
    internal fun openApp(app: Launchable) { runCatching { catalog.open(app) }.onFailure { toast("App is unavailable") } }
    internal fun details(app: Launchable) { runCatching { catalog.details(app) }.onFailure { toast("App settings are unavailable") } }
    internal fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    internal fun frame(name: String) {
        screen = name
        drawerRefresh = null
        palette = Palette.from(this, data.state)
        val wallpaper = name == "home" && data.state.optBoolean("wallpaperVisible")
        root = vertical().apply {
            val opacity = data.state.optInt("opacity", 100).coerceIn(45, 100)
            val translucent = (palette.bg and 0x00ffffff) or ((255 * opacity / 100) shl 24)
            setBackgroundColor(if (wallpaper) translucent else palette.bg)
        }
        if (wallpaper) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            window.setBackgroundDrawableResource(android.R.color.transparent)
        } else window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if ((palette.bg and 0xff) > 150) mask else 0, mask)
        }
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val keyboard = insets.getInsets(WindowInsets.Type.ime())
                view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, keyboard.bottom))
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        setContentView(root)
        root.requestApplyInsets()
        if (data.state.optBoolean("motion", true)) root.apply { alpha = .93f; animate().alpha(1f).setDuration(130).start() }
    }

    internal fun vertical() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    internal fun horizontal() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    internal fun text(value: String, size: Float, color: Int = palette.ink, mono: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        includeFontPadding = false
        if (mono) typeface = Typeface.MONOSPACE
    }

    internal fun action(label: String, compact: Boolean = false, filled: Boolean = false, click: () -> Unit) =
        text(label, if (compact) 12f else 14f, if (filled) palette.bg else palette.ink).apply {
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(13), dp(8), dp(13), dp(8))
            background = surface(if (filled) palette.accent else palette.raised, dp(15))
            isFocusable = true
            setOnClickListener { click() }
        }

    internal fun choose(title: String, items: List<String>, select: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setItems(items.toTypedArray()) { _, number -> select(number) }
            .setNegativeButton("Cancel", null).show()
    }

    internal fun input(title: String, value: String, numeric: Boolean = false, save: (String) -> String?) {
        val field = EditText(this).apply {
            setText(value)
            setSingleLine()
            if (numeric) inputType = InputType.TYPE_CLASS_NUMBER
        }
        val box = vertical().apply { setPadding(dp(22), dp(8), dp(22), 0); addView(field) }
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(box).setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val error = save(field.text.toString().trim())
            if (error == null) dialog.dismiss() else field.error = error
        }
    }

    internal fun number(title: String, current: Int, range: IntRange, save: (Int) -> Unit) =
        input(title, current.toString(), true) { value ->
            val n = value.toIntOrNull()
            if (n == null || n !in range) "Enter ${range.first}-${range.last}" else { save(n); null }
        }

    internal fun topbar(title: String, right: View? = null) {
        val bar = horizontal().apply { setPadding(dp(20), dp(7), dp(20), dp(10)) }
        bar.addView(action("<", compact = true) { if (screen == "settings" && section.isNotEmpty()) showSettings() else showHome() }.apply {
            contentDescription = "Back"
        })
        bar.addView(text(title, 23f).apply { setPadding(dp(13), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        right?.let { bar.addView(it) }
        root.addView(bar)
    }

    internal fun scrollBody(): LinearLayout {
        val body = vertical().apply { setPadding(dp(22), 0, dp(22), dp(10)) }
        val scroll = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; addView(body) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        return body
    }

    internal fun requestHome() {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val roles = getSystemService(RoleManager::class.java)
            if (roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
                if (runCatching { startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 50) }.isSuccess) return
            }
        }
        system(Settings.ACTION_HOME_SETTINGS)
    }

    internal fun system(action: String) {
        runCatching { startActivity(Intent(action)) }.onFailure { toast("Android settings are unavailable") }
    }

    internal fun goToPage(index: Int) {
        page = index.coerceIn(0, data.pageCount() - 1)
        selected.clear()
        data.change(false) { put("activePage", page) }
        showHome()
    }

    internal fun gesture(key: String, fallback: String): Boolean = when (val target = data.state.optString("gesture:$key", fallback)) {
        "App drawer" -> { showDrawer(); true }
        "Search" -> { showDrawer(true); true }
        "Settings" -> { showSettings(); true }
        "Android settings" -> { system(Settings.ACTION_SETTINGS); true }
        "Edit layout" -> { layoutMenu(); true }
        "Next page" -> { goToPage(page + 1); true }
        "Previous page" -> { goToPage(page - 1); true }
        else -> app(target.removePrefix("app:"))?.let { openApp(it); true } ?:
            if (target.startsWith("folder:")) { openFolder(target); true } else false
    }

    private var startX = 0f
    private var startY = 0f
    private var fingers = 1
    private var spread = 0f
    private var pinched = false
    private var lastTap = 0L

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (screen != "home") return super.dispatchTouchEvent(event)
        fun distance() = kotlin.math.hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0))
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { startX = event.x; startY = event.y; fingers = 1; spread = 0f; pinched = false }
            MotionEvent.ACTION_POINTER_DOWN -> if (event.pointerCount == 2) { fingers = 2; spread = distance() }
            MotionEvent.ACTION_MOVE -> if (event.pointerCount == 2 && abs(distance() - spread) > dp(28)) pinched = true
            MotionEvent.ACTION_UP -> {
                val dx = event.x - startX
                val dy = event.y - startY
                val elapsed = event.eventTime - event.downTime
                val handled = when {
                    fingers > 1 -> if (pinched) gesture("Pinch", "Edit layout") else gesture("Two-finger tap", "None")
                    elapsed < 700 && abs(dx) > dp(55) && abs(dx) > abs(dy) * 1.35f -> {
                        goToPage(page + if (dx < 0) 1 else -1); true
                    }
                    elapsed < 520 && abs(dy) > dp(66) && abs(dy) > abs(dx) * 1.5f ->
                        if (dy < 0) gesture("Swipe up", "App drawer") else gesture("Swipe down", "None")
                    abs(dx) < dp(15) && abs(dy) < dp(15) && elapsed < 200 && startY in dp(90).toFloat()..(root.height - dp(150)).toFloat() -> {
                        val doubleTap = event.eventTime - lastTap < 280L
                        lastTap = if (doubleTap) 0L else event.eventTime
                        doubleTap && gesture("Double tap", "None")
                    }
                    else -> false
                }
                if (handled) {
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }
}

