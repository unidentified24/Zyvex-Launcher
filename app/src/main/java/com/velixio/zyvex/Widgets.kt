package com.velixio.zyvex

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.text.format.DateFormat
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.Spinner
import android.widget.TextView
import org.json.JSONObject
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection
import kotlin.math.roundToInt

internal enum class WidgetKind(val label: String, val provider: Class<out ZyWidget>) {
    CLOCK("Clock", ClockWidget::class.java), BATTERY("Battery", BatteryWidget::class.java),
    CALENDAR("Calendar", CalendarWidget::class.java), MUSIC("Music", MusicWidget::class.java),
    SHORTCUTS("Shortcuts", ShortcutsWidget::class.java), INFORMATION("Information", InformationWidget::class.java),
    WEATHER("Weather", WeatherWidget::class.java);

    companion object {
        fun from(component: ComponentName?) = entries.firstOrNull { it.provider.name == component?.className }
    }
}

abstract class ZyWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        WidgetViews.worker.execute {
            try {
                WidgetViews.refresh(context, WidgetKind.from(ComponentName(context, javaClass))
                    ?: return@execute, ids)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        WidgetViews.prefs(context).edit().apply { ids.forEach { remove("widget:$it") } }.apply()
    }
}

class ClockWidget : ZyWidget()
class BatteryWidget : ZyWidget()
class CalendarWidget : ZyWidget()
class MusicWidget : ZyWidget()
class ShortcutsWidget : ZyWidget()
class InformationWidget : ZyWidget()
class WeatherWidget : ZyWidget()

internal object WidgetViews {
    val worker = Executors.newSingleThreadExecutor()
    fun prefs(context: Context) = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    fun options(context: Context, id: Int, kind: WidgetKind): JSONObject {
        val prefs = prefs(context)
        return runCatching { JSONObject(prefs.getString(if (id >= 0 && prefs.contains("widget:$id")) "widget:$id" else kind.name, "{}")!!) }
            .getOrDefault(JSONObject())
    }

    fun refresh(context: Context, kind: WidgetKind, ids: IntArray = AppWidgetManager.getInstance(context)
        .getAppWidgetIds(ComponentName(context, kind.provider))) {
        val manager = AppWidgetManager.getInstance(context)
        ids.forEach { id ->
            runCatching { manager.updateAppWidget(id, render(context, kind, id)) }
        }
    }

    fun render(context: Context, kind: WidgetKind, id: Int = -1): RemoteViews {
        val config = options(context, id, kind)
        val lock = LauncherData(context).state.optJSONObject("lockTheme") ?: JSONObject()
        val appearance = JSONObject(lock.toString()).apply {
            if (config.optString("theme").isNotBlank()) put("theme", config.optString("theme"))
            if (config.has("accent")) put("accent", config.optInt("accent"))
        }
        val p = Palette.from(context, appearance)
        val clock = kind == WidgetKind.CLOCK
        val click = Intent(context, HomeActivity::class.java).setAction("com.velixio.zyvex.WIDGETS")
        val result = when (kind) {
            WidgetKind.CLOCK -> "" to DateFormat.getMediumDateFormat(context).format(Date())
            WidgetKind.BATTERY -> battery(context)
            WidgetKind.CALENDAR -> agenda(context)
            WidgetKind.MUSIC -> prefs(context).getString("musicTitle", null).orEmpty().ifBlank { "No media" } to
                prefs(context).getString("musicArtist", null).orEmpty().ifBlank { "Enable media access for live titles" }
            WidgetKind.SHORTCUTS -> {
                val app = AppCatalog(context).load().firstOrNull { it.key == config.optString("content") }
                if (app != null) click.setAction("com.velixio.zyvex.SHORTCUT").putExtra("appKey", app.key)
                (app?.title ?: "Choose an app") to "Shortcut"
            }
            WidgetKind.INFORMATION -> config.optString("content").ifBlank { "ZYVEX" } to "Information"
            WidgetKind.WEATHER -> forecast(context, config.optString("content"))
        }
        return RemoteViews(context.packageName, R.layout.widget).apply {
            setTextViewText(R.id.widget_label, kind.label.uppercase(Locale.getDefault()))
            setTextColor(R.id.widget_label, p.accent)
            setInt(R.id.widget_bg, "setColorFilter", p.panel)
            setTextColor(R.id.widget_value, p.ink)
            setTextColor(R.id.widget_clock, p.ink)
            setTextColor(R.id.widget_detail, p.soft)
            if (clock) {
                setViewVisibility(R.id.widget_clock, View.VISIBLE)
                setViewVisibility(R.id.widget_value, View.GONE)
                if (config.optString("content") == "24-hour") {
                    setCharSequence(R.id.widget_clock, "setFormat12Hour", "HH:mm")
                }
            } else {
                setTextViewText(R.id.widget_value, result.first)
            }
            if (config.optBoolean("compact")) {
                setViewVisibility(R.id.widget_detail, View.GONE)
                setTextViewTextSize(R.id.widget_clock, android.util.TypedValue.COMPLEX_UNIT_SP, 24f)
                setTextViewTextSize(R.id.widget_value, android.util.TypedValue.COMPLEX_UNIT_SP, 18f)
            }
            setTextViewText(R.id.widget_detail, result.second)
            setOnClickPendingIntent(R.id.widget_panel, PendingIntent.getActivity(context, id + 10_000,
                click, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }
    }

    fun battery(context: Context): Pair<String, String> {
        val info = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = info?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = info?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val charging = (info?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        return (if (level < 0 || scale <= 0) "-" else "${level * 100 / scale}%") to
            if (charging) "Plugged in" else "On battery"
    }

    private fun agenda(context: Context): Pair<String, String> {
        if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED)
            return "Calendar" to "Allow calendar access in ZYVEX"
        val now = System.currentTimeMillis()
        val range = CalendarContract.Instances.CONTENT_URI.buildUpon().appendPath(now.toString())
            .appendPath((now + 7L * 86_400_000).toString()).build()
        return runCatching {
            context.contentResolver.query(range, arrayOf("title", "begin"), "visible=1", null, "begin ASC")?.use {
                if (it.moveToFirst()) it.getString(0).orEmpty().ifBlank { "Event" } to
                    DateFormat.getMediumDateFormat(context).format(Date(it.getLong(1)))
                else null
            }
        }.getOrNull() ?: ("No upcoming events" to "Next 7 days")
    }

    fun coordinates(text: String): Pair<Double, Double>? {
        val pair = text.split(',')
        if (pair.size != 2) return null
        val lat = pair[0].trim().toDoubleOrNull()?.takeIf { it in -90.0..90.0 } ?: return null
        val lon = pair[1].trim().toDoubleOrNull()?.takeIf { it in -180.0..180.0 } ?: return null
        return lat to lon
    }

    private fun forecast(context: Context, text: String): Pair<String, String> {
        val (lat, lon) = coordinates(text) ?: return "Weather" to "Set coordinates in ZYVEX"
        val storage = prefs(context)
        val key = "forecast:$lat,$lon"
        val cached = runCatching { JSONObject(storage.getString(key, "{}")!!) }.getOrDefault(JSONObject())
        val now = System.currentTimeMillis()
        val forecast = if (now - cached.optLong("seen") < 1_800_000L) cached else runCatching {
            val url = java.net.URI("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code").toURL()
            val connection = url.openConnection() as HttpsURLConnection
            connection.connectTimeout = 3000
            connection.readTimeout = 3000
            try {
                val data = connection.inputStream.bufferedReader().use { JSONObject(it.readText()).getJSONObject("current") }
                data.put("seen", now)
                storage.edit().putString(key, data.toString()).apply()
                data
            } finally { connection.disconnect() }
        }.getOrDefault(cached)
        val temp = forecast.optDouble("temperature_2m")
        if (!temp.isFinite()) return "Weather unavailable" to "Open-Meteo"
        val conditions = when (forecast.optInt("weather_code")) {
            0 -> "Clear"
            in 1..3 -> "Cloud cover"
            45, 48 -> "Fog"
            in 51..57 -> "Drizzle"
            in 61..67, in 80..82 -> "Rain"
            in 71..77, 85, 86 -> "Snow"
            in 95..99 -> "Thunderstorms"
            else -> "Current conditions"
        }
        val detail = if (now - forecast.optLong("seen") > 3_600_000) "Last update \u00b7 Open-Meteo" else "$conditions \u00b7 Open-Meteo"
        return "${temp.roundToInt()}\u00b0C" to detail
    }
}

class MusicAccess : NotificationListenerService() {
    override fun onListenerConnected() = sync()
    override fun onNotificationPosted(sbn: StatusBarNotification?) = sync()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = sync()
    override fun onListenerDisconnected() {
        WidgetViews.prefs(this).edit().remove("musicTitle").remove("musicArtist").apply()
        WidgetViews.worker.execute { WidgetViews.refresh(applicationContext, WidgetKind.MUSIC) }
    }

    private fun sync() {
        val media = runCatching { activeNotifications.firstOrNull {
            it.notification.extras.containsKey(android.app.Notification.EXTRA_MEDIA_SESSION)
        }?.notification?.extras }.getOrNull()
        val title = media?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()
        val artist = media?.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString()
        val prefs = WidgetViews.prefs(this)
        if (title == prefs.getString("musicTitle", null) && artist == prefs.getString("musicArtist", null)) return
        prefs.edit().putString("musicTitle", title).putString("musicArtist", artist).apply()
        WidgetViews.worker.execute { WidgetViews.refresh(applicationContext, WidgetKind.MUSIC) }
    }
}

class WidgetConfiguration : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
        val kind = if (id >= 0) WidgetKind.from(AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider)
            else runCatching { WidgetKind.valueOf(intent.getStringExtra("kind").orEmpty()) }.getOrNull()
        if (kind == null) { finish(); return }
        val config = WidgetViews.options(this, id, kind)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(20), dp(24), dp(28))
        }
        fun label(value: String, size: Float = 15f) = TextView(this).apply {
            text = value
            textSize = size
            setPadding(0, dp(14), 0, dp(6))
            content.addView(this)
        }
        fun select(values: List<String>, index: Int): Spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@WidgetConfiguration, android.R.layout.simple_spinner_dropdown_item, values)
            setSelection(index.coerceIn(values.indices))
            content.addView(this)
        }
        label("ZYVEX ${kind.label}", 29f)
        label("Appearance")
        val themes = listOf("Follow lock theme", "Dark", "Light", "System")
        val theme = select(themes, themes.indexOf(config.optString("theme")).coerceAtLeast(0))
        label("Accent")
        val accents = listOf("Follow lock theme", "Citron", "Coral", "Glacier", "Lilac")
        val accent = select(accents, config.optInt("accent", -1) + 1)
        label("Size")
        val size = select(listOf("Standard", "Compact"), if (config.optBoolean("compact")) 1 else 0)
        var field: EditText? = null
        var clock: Spinner? = null
        var shortcut: Spinner? = null
        val apps = if (kind == WidgetKind.SHORTCUTS) AppCatalog(this).load() else emptyList()
        when (kind) {
            WidgetKind.CLOCK -> { label("Time format"); clock = select(listOf("System", "24-hour"), if (config.optString("content") == "24-hour") 1 else 0) }
            WidgetKind.SHORTCUTS -> { label("Application"); shortcut = select(listOf("Choose an app") + apps.map { it.title }, apps.indexOfFirst { it.key == config.optString("content") } + 1) }
            WidgetKind.INFORMATION, WidgetKind.WEATHER -> {
                label(if (kind == WidgetKind.WEATHER) "Latitude, longitude" else "Information text")
                field = EditText(this).apply {
                    setSingleLine()
                    setText(config.optString("content"))
                    hint = if (kind == WidgetKind.WEATHER) "43.52, -79.88" else "ZYVEX"
                    content.addView(this)
                }
                if (kind == WidgetKind.WEATHER) label("These coordinates are sent to Open-Meteo for local conditions.")
            }
            WidgetKind.CALENDAR -> content.addView(Button(this).apply {
                text = "Allow calendar access"
                setOnClickListener { requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), 1) }
            })
            WidgetKind.MUSIC -> content.addView(Button(this).apply {
                text = "Open notification access settings"
                setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            })
            else -> Unit
        }
        content.addView(Button(this).apply {
            text = "Save widget"
            setOnClickListener {
                val value = field?.text?.toString()?.trim() ?: when {
                    clock != null -> clock.selectedItem.toString()
                    shortcut != null -> apps.getOrNull(shortcut.selectedItemPosition - 1)?.key.orEmpty()
                    else -> config.optString("content")
                }
                if (kind == WidgetKind.WEATHER && value.isNotEmpty() && WidgetViews.coordinates(value) == null) {
                    field?.error = "Enter valid latitude and longitude"
                    return@setOnClickListener
                }
                val next = JSONObject().put("content", value.take(160)).put("compact", size.selectedItemPosition == 1)
                if (theme.selectedItemPosition > 0) next.put("theme", theme.selectedItem.toString())
                if (accent.selectedItemPosition > 0) next.put("accent", accent.selectedItemPosition - 1)
                WidgetViews.prefs(this@WidgetConfiguration).edit().putString(if (id >= 0) "widget:$id" else kind.name, next.toString()).apply()
                WidgetViews.worker.execute { WidgetViews.refresh(applicationContext, kind) }
                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                finish()
            }
        })
        val scroll = android.widget.ScrollView(this).apply {
            clipToPadding = false
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                setOnApplyWindowInsetsListener { view, insets ->
                    val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or
                        android.view.WindowInsets.Type.displayCutout() or android.view.WindowInsets.Type.ime())
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                    android.view.WindowInsets.CONSUMED
                }
            } else fitsSystemWindows = true
            addView(content)
        }
        setContentView(scroll)
    }
}
