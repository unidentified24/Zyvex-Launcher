package com.velixio.zyvex

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.GridView
import android.widget.LinearLayout

private val searchSettings = linkedMapOf("Wi-Fi settings" to Settings.ACTION_WIFI_SETTINGS,
    "Bluetooth settings" to Settings.ACTION_BLUETOOTH_SETTINGS, "Display settings" to Settings.ACTION_DISPLAY_SETTINGS,
    "Android settings" to Settings.ACTION_SETTINGS, "Home app settings" to Settings.ACTION_HOME_SETTINGS)

internal fun HomeActivity.showDrawer(focus: Boolean = false) {
    if (screen != "drawer") { drawerQuery = ""; drawerFilter = "All" }
    frame("drawer")
    val list = data.state.optBoolean("drawerList")
    topbar("Apps", action(if (list) "Grid" else "List", compact = true) {
        data.change { put("drawerList", !list) }
        showDrawer()
    })
    val header = vertical().apply { setPadding(dp(22), 0, dp(22), dp(10)) }
    val search = EditText(this).apply {
        textSize = 16f
        setTextColor(palette.ink)
        setHintTextColor(palette.soft)
        hint = "Search apps and device"
        setText(drawerQuery)
        setSingleLine()
        setPadding(dp(15), 0, dp(15), 0)
        background = surface(palette.panel, dp(palette.radius), palette.border)
    }
    header.addView(search, LinearLayout.LayoutParams(-1, dp(52)))
    val controls = horizontal()
    val count = text("", 11f, palette.accent3, true)
    controls.addView(count, LinearLayout.LayoutParams(0, -2, 1f))
    controls.addView(action(drawerFilter, compact = true) {
        val filters = listOf("All", "Favorites", "Recently installed", "Hidden") + apps.map { it.category }.distinct().sorted()
        choose("Filter apps", filters) { drawerFilter = filters[it]; showDrawer() }
    })
    header.addView(controls, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    val related = vertical()
    header.addView(related)
    root.addView(header)
    val columns = if (list) 1 else data.state.optInt("drawerColumns", 4).coerceIn(3, 8)
    val adapter = DrawerAdapter(this, list, columns)
    search.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
    search.setOnEditorActionListener { _, _, _ ->
        adapter.items.firstOrNull()?.let { openApp(it) }
        true
    }
    val grid = GridView(this).apply {
        numColumns = columns
        horizontalSpacing = dp(5)
        verticalSpacing = dp(8)
        setPadding(dp(22), 0, dp(22), dp(13))
        clipToPadding = false
        stretchMode = GridView.STRETCH_COLUMN_WIDTH
        setAdapter(adapter)
    }
    root.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))

    fun render() {
        val hidden = data.state.strings("hidden").toSet()
        val favorites = data.state.strings("favorites").toSet()
        val query = drawerQuery.trim()
        val filtered = apps.filter {
            val visible = if (drawerFilter == "Hidden") it.key in hidden else it.key !in hidden
            val category = when (drawerFilter) {
                "All", "Hidden", "Recently installed" -> true
                "Favorites" -> it.key in favorites
                else -> it.category == drawerFilter
            }
            visible && category && (it.title.contains(query, true) || it.component.packageName.contains(query, true))
        }
        adapter.items = if (drawerFilter == "Recently installed") filtered.filter { it.installed > 0 }.sortedByDescending { it.installed }.take(20) else filtered
        adapter.notifyDataSetChanged()
        count.text = if (adapter.items.isEmpty()) "NO APPS FOUND" else "${adapter.items.size} APPS"
        related.removeAllViews()
        if (query.isEmpty()) return
        val matches = mutableListOf<Pair<String, () -> Unit>>()
        searchSettings.filterKeys { it.contains(query, true) }.forEach { (key, target) -> matches.add(key to { system(target) }) }
        WidgetKind.entries.filter { it.label.contains(query, true) }.forEach { kind ->
            matches.add("Widget \u00b7 ${kind.label}" to { configureWidget(kind) })
        }
        data.state.optJSONObject("folders")?.keys()?.forEach { key ->
            val name = folder(key)?.optString("name").orEmpty()
            if (name.contains(query, true)) matches.add("Folder \u00b7 $name" to { openFolder(key) })
        }
        if (query.length >= 2 && checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            contacts(query).forEach { (name, uri) -> matches.add("Contact \u00b7 $name" to {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }.onFailure { toast("No contacts app available") }
            }) }
        }
        fileSearch.matches(query).forEach { match ->
            matches.add("File \u00b7 ${match.title}" to { fileSearch.open(match) })
        }
        matches.take(4).forEach { (title, command) ->
            related.addView(action(title, compact = true, click = command), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        }
    }

    val pendingRender = Runnable { render() }
    search.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { drawerQuery = s.toString(); search.removeCallbacks(pendingRender); search.postDelayed(pendingRender, 120) }
        override fun afterTextChanged(s: Editable?) {}
    })
    drawerRefresh = ::render
    render()
    if (focus) search.post {
        search.requestFocus()
        search.setSelection(search.length())
        getSystemService(InputMethodManager::class.java).showSoftInput(search, InputMethodManager.SHOW_IMPLICIT)
    } else {
        root.isFocusableInTouchMode = true
        root.requestFocus()
    }
}

private fun HomeActivity.contacts(query: String): List<Pair<String, Uri>> {
    val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_FILTER_URI, Uri.encode(query))
    val projection = arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
    return runCatching {
        contentResolver.query(uri, projection, null, null, null)?.use {
            buildList {
                while (size < 3 && it.moveToNext()) {
                    val name = it.getString(2) ?: continue
                    val contact = ContactsContract.Contacts.getLookupUri(it.getLong(0), it.getString(1)) ?: continue
                    add(name to contact)
                }
            }
        }.orEmpty()
    }.getOrDefault(emptyList())
}

private class DrawerAdapter(private val activity: HomeActivity, private val list: Boolean, private val columns: Int) : BaseAdapter() {
    var items = emptyList<Launchable>()
    override fun getCount() = items.size
    override fun getItem(position: Int) = items[position]
    override fun getItemId(position: Int) = position.toLong()
    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
        activity.appTile(getItem(position), list = list, columns = columns)
}
