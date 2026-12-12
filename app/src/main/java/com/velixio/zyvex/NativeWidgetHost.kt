package com.velixio.zyvex

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject

internal class NativeWidgetHost(private val activity: HomeActivity, saved: Bundle?) {
    private val manager = AppWidgetManager.getInstance(activity)
    private val host = AppWidgetHost(activity, 601)
    private var pendingId = saved?.getInt("widgetId", -1) ?: -1
    private var pendingPage = saved?.getInt("widgetPage", 0) ?: 0

    fun save(out: Bundle) { out.putInt("widgetId", pendingId); out.putInt("widgetPage", pendingPage) }
    private val views = HashMap<Int, android.appwidget.AppWidgetHostView>()

    fun start() { views.clear(); host.startListening() }
    fun stop() = host.stopListening()
    private fun records() = activity.data.state.optJSONArray("widgets") ?: JSONArray()

    fun showPicker() {
        val providers = manager.installedProviders.sortedWith(compareBy(
            { it.provider.packageName != activity.packageName },
            { it.loadLabel(activity.packageManager).lowercase() }))
        if (providers.isEmpty()) { activity.toast("No widgets are available"); return }
        activity.choose("Add a widget", providers.map { it.loadLabel(activity.packageManager) }) { begin(providers[it]) }
    }

    private fun begin(info: AppWidgetProviderInfo) {
        if (pendingId >= 0) return
        pendingId = host.allocateAppWidgetId()
        pendingPage = activity.page
        try {
            if (manager.bindAppWidgetIdIfAllowed(pendingId, info.profile, info.provider, null)) configure()
            else activity.startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingId)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile), 30)
        } catch (_: RuntimeException) { cancel(); activity.toast("Android could not add this widget") }
    }

    private fun configure() {
        val info = manager.getAppWidgetInfo(pendingId)
        if (info == null) { cancel(); return }
        if (info.configure != null && info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL == 0) {
            try { host.startAppWidgetConfigureActivityForResult(activity, pendingId, 0, 31, null) }
            catch (_: RuntimeException) { cancel(); activity.toast("Widget configuration is unavailable") }
        } else commit()
    }

    fun onResult(request: Int, result: Int): Boolean {
        if (request == 32) return true
        if (request != 30 && request != 31) return false
        if (pendingId >= 0) {
            if (result != Activity.RESULT_OK) cancel()
            else if (request == 30) configure()
            else commit()
        }
        return true
    }

    private fun cancel() {
        if (pendingId >= 0) host.deleteAppWidgetId(pendingId)
        pendingId = -1
    }

    private fun commit() {
        val info = manager.getAppWidgetInfo(pendingId)
        if (info == null) { cancel(); return }
        val height = (info.minHeight / activity.resources.displayMetrics.density).toInt().coerceIn(88, 480)
        val record = JSONObject().put("id", pendingId).put("page", pendingPage)
            .put("height", height).put("width", 100).put("provider", info.provider.flattenToString())
        activity.data.change(false) { put("widgets", records().put(record)) }
        pendingId = -1
        activity.showHome()
    }

    fun draw(parent: LinearLayout, page: Int) {
        val records = records()
        for (index in 0 until records.length()) {
            val record = records.optJSONObject(index) ?: continue
            if (record.optInt("page") != page) continue
            val id = record.optInt("id", -1)
            val info = manager.getAppWidgetInfo(id)
            if (info == null) { drawMissing(parent, index, record); continue }
            val title = info.loadLabel(activity.packageManager)
            val shell = activity.vertical().apply {
                background = surface(activity.palette.panel, activity.dp(activity.palette.radius), activity.palette.border)
                clipToOutline = true
            }
            shell.addView(activity.action("$title  \u00b7  Edit", compact = true) { edit(index, record, info) })
            // Reuse the widget view between redraws; creating one is slow and makes Home stutter.
            val view = views.getOrPut(id) { host.createView(activity, id, info) }
            (view.parent as? android.view.ViewGroup)?.removeView(view)
            val height = record.optInt("height", 100).coerceIn(60, 520)
            shell.addView(view, LinearLayout.LayoutParams(-1, activity.dp(height)))
            val fraction = record.optInt("width", 100).coerceIn(50, 100)
            val available = (activity.resources.displayMetrics.widthPixels / activity.resources.displayMetrics.density).toInt() - 44
            val width = if (fraction == 100) -1 else activity.dp((available * fraction / 100).coerceAtLeast(80))
            parent.addView(shell, LinearLayout.LayoutParams(width, -2).apply { bottomMargin = activity.dp(10) })
            view.post {
                val actual = (view.width / activity.resources.displayMetrics.density).toInt().coerceAtLeast(1)
                view.updateAppWidgetSize(null, actual, height, actual, height)
            }
        }
    }

    private fun drawMissing(parent: LinearLayout, index: Int, record: JSONObject) {
        val shell = activity.vertical().apply {
            setPadding(activity.dp(14), activity.dp(12), activity.dp(14), activity.dp(12))
            background = surface(activity.palette.panel, activity.dp(activity.palette.radius), activity.palette.border)
        }
        shell.addView(activity.text("Widget unavailable", 14f))
        shell.addView(activity.text("Its app may have been removed or is updating.", 12f, activity.palette.soft)
            .apply { setPadding(0, activity.dp(4), 0, activity.dp(8)) })
        shell.addView(activity.action("Remove widget", compact = true) {
            val all = records()
            all.remove(index)
            activity.data.change(false) { put("widgets", all) }
            val id = record.optInt("id", -1)
            if (id >= 0) host.deleteAppWidgetId(id)
            activity.showHome()
        })
        parent.addView(shell, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = activity.dp(10) })
    }

    private fun edit(index: Int, record: JSONObject, info: AppWidgetProviderInfo) {
        val id = record.optInt("id")
        fun change(key: String, value: Int) {
            activity.data.change(false) { record.put(key, value); put("widgets", records().put(index, record)) }
            activity.showHome()
        }
        activity.choose(info.loadLabel(activity.packageManager), listOf("Configure", "Resize height", "Resize width", "Move to page", "Remove")) {
            when (it) {
                0 -> if (info.configure == null) activity.toast("This widget has no configuration screen") else {
                    runCatching { host.startAppWidgetConfigureActivityForResult(activity, id, 0, 32, null) }
                        .onFailure { activity.toast("Widget configuration is unavailable") }
                    Unit
                }
                1 -> activity.number("Widget height", record.optInt("height", 100), 60..520) { change("height", it) }
                2 -> activity.number("Widget width (%)", record.optInt("width", 100), 50..100) { change("width", it) }
                3 -> activity.choose("Move widget to page", (1..activity.data.pageCount()).map { page -> "Page $page" }) { change("page", it) }
                4 -> {
                    val records = records(); records.remove(index)
                    activity.data.change(false) { put("widgets", records) }
                    host.deleteAppWidgetId(id)
                    views.remove(id)
                    activity.showHome()
                }
            }
        }
    }
}
