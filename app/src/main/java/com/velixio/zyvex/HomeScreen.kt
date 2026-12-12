package com.velixio.zyvex

import android.content.ClipData
import android.content.Intent
import android.graphics.Typeface
import android.provider.AlarmClock
import android.text.TextUtils
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

internal fun HomeActivity.showHome() {
    getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(window.decorView.windowToken, 0)
    page = page.coerceIn(0, data.pageCount() - 1)
    frame("home")
    val header = horizontal().apply { setPadding(dp(22), dp(12), dp(22), dp(10)) }
    header.addView(ImageView(this).apply {
        setImageResource(R.drawable.mark)
        background = surface(palette.raised, dp(10))
        clipToOutline = true
    }, LinearLayout.LayoutParams(dp(32), dp(32)))
    header.addView(text("ZYVEX", 14f, mono = true).apply {
        letterSpacing = .16f
        setPadding(dp(10), 0, 0, 0)
    }, LinearLayout.LayoutParams(0, -2, 1f))
    header.addView(action("Settings", compact = true) { showSettings() })
    root.addView(header)

    val body = scrollBody()
    fun gap(bottom: Int) = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(bottom) }
    if (data.state.optBoolean("dashboard", true)) body.addView(clockCard(), gap(12))
    if (data.state.optBoolean("homeSearch", true)) body.addView(searchPill(), gap(12))
    if (!data.state.optBoolean("tipSeen")) body.addView(tipCard(), gap(12))
    widgets.draw(body, page)
    body.addView(controlsRow(), gap(8))

    val entries = data.page(page)
    val columns = data.columns(page)
    val horizontalSpace = data.state.optInt("horizontalSpace", 6).coerceIn(0, 16)
    val verticalSpace = data.state.optInt("verticalSpace", 8).coerceIn(0, 20)
    val alignment = data.state.optString("gridAlignment", "Start")
    entries.chunked(columns).forEach { keys ->
        val row = horizontal()
        fun spacer() = row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginEnd = dp(horizontalSpace) })
        val blanks = columns - keys.size
        if (alignment == "Center") repeat(blanks / 2) { spacer() }
        if (alignment == "End") repeat(blanks) { spacer() }
        keys.forEach { key ->
            val tile = if (key.startsWith("folder:")) folderTile(key) else app(key)?.let { appTile(it, home = true, columns = columns, spacing = horizontalSpace) }
                ?: action(fallbackTitle(key), compact = true) { appActions(key) }.apply { alpha = .5f }
            tile.attachReorder(key, false)
            row.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(horizontalSpace) })
        }
        when (alignment) {
            "Start" -> repeat(blanks) { spacer() }
            "Center" -> repeat(blanks - blanks / 2) { spacer() }
        }
        body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(verticalSpace) })
    }
    if (entries.isEmpty()) body.addView(emptyPage(), gap(8))
    body.setOnLongClickListener { gesture("Long press", "Edit layout"); true }
    root.addView(dock())
}

private fun HomeActivity.clockCard(): View {
    val card = vertical().apply {
        setPadding(dp(19), dp(16), dp(19), dp(14))
        background = surface(palette.panel, dp(palette.radius), palette.border)
        isClickable = true
        contentDescription = "Open clock"
        setOnClickListener {
            runCatching { startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS)) }.onFailure { toast("No clock app available") }
        }
        pressFeedback()
    }
    val header = horizontal()
    header.addView(TextClock(this).apply {
        format12Hour = "EEE, MMM d"
        format24Hour = format12Hour
        textSize = 12f
        setTextColor(palette.accent)
        typeface = Typeface.MONOSPACE
    }, LinearLayout.LayoutParams(0, -2, 1f))
    val battery = text(WidgetViews.battery(this).first, 12f, palette.accent3, true)
    header.addView(battery)
    val tick = object : Runnable {
        override fun run() {
            if (!battery.isAttachedToWindow) return
            battery.text = WidgetViews.battery(this@clockCard).first
            battery.postDelayed(this, 60_000)
        }
    }
    battery.postDelayed(tick, 60_000)
    card.addView(header)
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greeting = when {
        hour < 5 -> "Good night"
        hour < 12 -> "Good morning"
        hour < 18 -> "Good afternoon"
        else -> "Good evening"
    }
    card.addView(text(greeting, 13f, palette.accent2).apply { setPadding(0, dp(8), 0, 0) })
    val centerpiece = horizontal()
    centerpiece.addView(TextClock(this).apply {
        format12Hour = "h:mm"
        format24Hour = "HH:mm"
        textSize = 68f
        letterSpacing = -.065f
        gravity = Gravity.CENTER_VERTICAL
        typeface = palette.titleFont
        setTextColor(palette.ink)
        setAutoSizeTextTypeUniformWithConfiguration(32, 68, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
    }, LinearLayout.LayoutParams(0, dp(104), 1f))
    centerpiece.addView(SignalMark(this, palette.accent, palette.accent2), LinearLayout.LayoutParams(dp(96), dp(93)))
    card.addView(centerpiece)
    return card
}

private fun HomeActivity.searchPill(): View = text("Search apps, files and contacts", 14f, palette.soft).apply {
    gravity = Gravity.CENTER_VERTICAL
    minHeight = dp(48)
    setPadding(dp(18), 0, dp(18), 0)
    background = surface(palette.panel, dp(palette.radius), palette.border)
    isFocusable = true
    contentDescription = "Search"
    setOnClickListener { showDrawer(true) }
    pressFeedback()
}

private fun HomeActivity.tipCard(): View {
    val card = vertical().apply {
        setPadding(dp(16), dp(14), dp(16), dp(12))
        background = surface(palette.panel, dp(palette.radius), palette.border)
    }
    card.addView(text("Getting around", 14f, palette.accent2))
    card.addView(text("Swipe up for all apps and sideways for pages. Press and hold an icon for options.", 12f, palette.soft).apply {
        setLineSpacing(dp(3).toFloat(), 1f)
        setPadding(0, dp(6), 0, dp(10))
    })
    card.addView(action("Got it", compact = true, filled = true) {
        data.change(false) { put("tipSeen", true) }
        showHome()
    })
    return card
}

private fun HomeActivity.emptyPage(): View {
    val card = vertical().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(16), dp(22), dp(16), dp(18))
        background = surface(palette.panel, dp(palette.radius), palette.border)
    }
    card.addView(text("This page is empty", 15f))
    card.addView(text("Add apps from the drawer, or press and hold one there and choose Add to home.", 12f, palette.soft).apply {
        gravity = Gravity.CENTER
        setLineSpacing(dp(3).toFloat(), 1f)
        setPadding(0, dp(6), 0, dp(12))
    })
    card.addView(action("Add apps", compact = true, filled = true) { showDrawer() })
    return card
}

private fun HomeActivity.controlsRow(): View {
    val row = horizontal()
    if (selected.isEmpty()) {
        row.addView(text("PAGE %02d".format(page + 1), 11f, palette.soft, true), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(action("Edit layout", compact = true) { layoutMenu() })
    } else {
        row.addView(text("${selected.size} SELECTED", 11f, palette.accent, true), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(action("Clear", compact = true) { selected.clear(); showHome() },
            LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
        row.addView(action("Arrange", compact = true, filled = true) { layoutMenu() })
    }
    return row
}

private fun HomeActivity.pageDots(): View {
    val count = data.pageCount()
    val row = horizontal().apply { gravity = Gravity.CENTER }
    for (i in 0 until count) {
        val active = i == page
        val slot = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(28)
            setPadding(dp(5), 0, dp(5), 0)
            contentDescription = "Page ${i + 1} of $count"
            isFocusable = true
            setOnClickListener { if (!active) goToPage(i) }
        }
        slot.addView(View(this).apply {
            background = surface(if (active) palette.accent4 else palette.soft, dp(3))
            alpha = if (active) 1f else .45f
        }, LinearLayout.LayoutParams(dp(if (active) 18 else 6), dp(6)))
        row.addView(slot)
    }
    if (count < 32) row.addView(text("+", 16f, palette.soft).apply {
        gravity = Gravity.CENTER
        minWidth = dp(32)
        minimumHeight = dp(28)
        contentDescription = "Add home page"
        isFocusable = true
        setOnClickListener { addPage() }
    })
    return row
}

private fun HomeActivity.dock(): View {
    val cover = vertical().apply { setPadding(dp(22), dp(2), dp(22), dp(11)) }
    cover.addView(pageDots(), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
    val dock = horizontal().apply {
        setPadding(dp(7), dp(5), dp(7), dp(5))
        if (data.state.optBoolean("dockBackground", true)) background = surface(palette.panel, dp(palette.radius), palette.border)
    }
    val dockCount = data.state.optInt("dockCount", 4).coerceIn(0, 7)
    for (item in data.state.strings("dock").mapNotNull(::app).take(dockCount)) {
        dock.addView(appTile(item, dock = true, columns = dockCount + 2).apply { attachReorder(item.key, true) }, LinearLayout.LayoutParams(0, -2, 1f))
    }
    if (data.state.optBoolean("dockSearch", false)) dock.addView(action("Search", compact = true) { showDrawer(true) }.apply {
        contentDescription = "Search"
    }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(3) })
    if (data.state.optBoolean("dockDrawer", true)) dock.addView(action("Apps", compact = true, filled = true) { showDrawer() },
        LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(5) })
    cover.addView(dock)
    return cover
}

internal fun HomeActivity.appTile(item: Launchable, home: Boolean = false, dock: Boolean = false,
    list: Boolean = false, columns: Int = 4, spacing: Int = 6): View {
    val tile = if (list) horizontal() else vertical().apply { gravity = Gravity.CENTER_HORIZONTAL }
    val desired = if (dock) data.state.optInt("dockIcon", 28).coerceIn(18, 42) else data.state.optInt("icon", 37).coerceIn(20, 56)
    val available = resources.configuration.screenWidthDp - if (dock) 64 else 44
    val maxSize = ((available - columns * spacing) / columns - 14).coerceAtLeast(16)
    val size = minOf(desired, maxSize)
    val icon = ImageView(this).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        runCatching { setImageDrawable(icons.drawable(item)) }
        val inset = dp(if (dock) 3 else 4)
        setPadding(inset, inset, inset, inset)
        background = surface(if (item.key in selected) palette.accent else palette.raised, dp(if (dock) 11 else 14))
    }
    tile.setPadding(dp(2), dp(4), dp(2), dp(4))
    tile.minimumHeight = dp(48)
    tile.addView(icon, LinearLayout.LayoutParams(dp(size + 8), dp(size + 8)))
    if ((dock && data.state.optBoolean("dockLabels")) || (!dock && (!home || data.state.optBoolean("labels", true)))) {
        tile.addView(text(item.title, data.state.optInt("textSize", 10).coerceIn(8, 15).toFloat(), palette.soft).apply {
            gravity = if (list) Gravity.START else Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(if (list) dp(12) else 0, if (list) 0 else dp(5), 0, 0)
        })
    }
    tile.contentDescription = item.title
    if (!isLive(item.key)) tile.alpha = .5f
    tile.isFocusable = true
    tile.setOnClickListener {
        if (home && selected.isNotEmpty()) toggleSelection(item.key) else openApp(item)
    }
    tile.setOnLongClickListener {
        if (dock || home && selected.isNotEmpty()) tile.drag(item.key, dock) else appActions(item.key, dock)
        true
    }
    if (dock) tile.setOnContextClickListener { appActions(item.key, true); true }
    tile.pressFeedback()
    return tile
}

private data class TileDrag(val key: String, val dock: Boolean)

private fun View.drag(key: String, dock: Boolean) {
    startDragAndDrop(ClipData.newPlainText("Tile", key), View.DragShadowBuilder(this), TileDrag(key, dock), 0)
}

private fun View.attachReorder(key: String, dock: Boolean) {
    val launcher = context as HomeActivity
    setOnDragListener { view, event ->
        val drag = event.localState as? TileDrag
        if (drag == null || drag.dock != dock) return@setOnDragListener false
        when (event.action) {
            DragEvent.ACTION_DRAG_ENTERED -> view.alpha = .6f
            DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> view.alpha = 1f
            DragEvent.ACTION_DROP -> if (drag.key != key) {
                val current = if (dock) launcher.data.state.strings("dock") else launcher.data.page(launcher.page)
                val moving = if (!dock && drag.key in launcher.selected) current.filter { it in launcher.selected } else listOf(drag.key)
                val anchor = current.indexOf(key)
                if (anchor >= 0 && key !in moving) {
                    val next = (current - moving.toSet()).toMutableList()
                    next.addAll(anchor.coerceAtMost(next.size), moving)
                    if (dock) launcher.data.change { put("dock", JSONArray(next)) } else launcher.data.setPage(launcher.page, next)
                    view.post { launcher.showHome() }
                }
            }
        }
        true
    }
}

private fun HomeActivity.folderTile(key: String): View {
    val name = folder(key)?.optString("name") ?: "Folder"
    val count = folder(key)?.strings("apps")?.size ?: 0
    return action("$name\n$count apps", compact = true) {
        if (selected.isNotEmpty()) toggleSelection(key) else openFolder(key)
    }.apply {
        if (key in selected) {
            background = surface(palette.accent, dp(15))
            setTextColor(palette.bg)
        }
        setOnLongClickListener {
            if (selected.isNotEmpty()) drag(key, false) else appActions(key)
            true
        }
    }
}

internal fun HomeActivity.folder(key: String) = data.state.optJSONObject("folders")?.optJSONObject(key)

internal fun HomeActivity.openFolder(key: String) {
    val folder = folder(key) ?: return
    val contents = folder.strings("apps").mapNotNull(::app)
    if (contents.isEmpty()) { toast("Folder is empty"); return }
    choose(folder.optString("name"), contents.map { it.title }) { openApp(contents[it]) }
}

private fun HomeActivity.toggleSelection(key: String) {
    if (!selected.add(key)) selected.remove(key)
    showHome()
}

internal fun HomeActivity.appActions(key: String, dock: Boolean = false) {
    val item = app(key)
    val actions = linkedMapOf<String, () -> Unit>()
    val onHome = screen == "home" && key in data.page(page) && !dock
    if (onHome) {
        actions["Select for drag, group move, or folder"] = { toggleSelection(key) }
        actions["Move to position"] = {
            number("New position", data.page(page).indexOf(key) + 1, 1..data.page(page).size) { position ->
                val items = data.page(page).toMutableList()
                items.remove(key)
                items.add(position - 1, key)
                data.setPage(page, items)
                showHome()
            }
        }
        actions["Remove from home"] = { data.setPage(page, data.page(page) - key); showHome() }
    } else if (item != null && !dock) actions["Add to home"] = {
        addToPage(key)
        toast("Added to home")
    }
    val group = folder(key)
    if (group != null) {
        actions["Rename folder"] = {
            input("Folder name", group.optString("name")) { name ->
                if (name.isBlank()) "Enter a folder name" else {
                    data.change { optJSONObject("folders")?.optJSONObject(key)?.put("name", name.take(35)) }
                    showHome()
                    null
                }
            }
        }
        actions["Ungroup folder"] = {
            val existing = data.page(page)
            val at = existing.indexOf(key)
            if (at >= 0) {
                val contents = group.strings("apps").filter { app(it) != null && it !in existing }
                val next = existing.toMutableList().apply { removeAt(at); addAll(at, contents) }
                data.change {
                    optJSONObject("folders")?.remove(key)
                    put("pages", (optJSONArray("pages") ?: JSONArray()).put(page, JSONArray(next)))
                }
            }
            selected.remove(key)
            showHome()
        }
        actions["Add app to folder"] = {
            val available = apps.filter { it.key !in group.strings("apps") }
            if (available.isEmpty()) toast("All available apps are already in this folder")
            else choose("Add app to folder", available.map { it.title }) {
                val destination = available[it].key
                data.change { optJSONObject("folders")?.optJSONObject(key)?.put("apps", JSONArray(group.strings("apps") + destination)) }
                showHome()
            }
        }
        actions["Remove app from folder"] = {
            val available = group.strings("apps").mapNotNull(::app)
            if (available.isEmpty()) toast("This folder is empty")
            else choose("Remove app from folder", available.map { it.title }) {
                val removed = available[it].key
                data.change { optJSONObject("folders")?.optJSONObject(key)?.put("apps", JSONArray(group.strings("apps") - removed)) }
                showHome()
            }
        }
    }
    if (item != null) {
        val shortcuts = catalog.shortcuts(item)
        shortcuts.forEach { shortcut ->
            val label = (shortcut.shortLabel ?: shortcut.longLabel ?: shortcut.id).toString()
            actions["Open \u00b7 $label"] = {
                runCatching { catalog.openShortcut(item, shortcut) }.onFailure { toast("This shortcut is unavailable") }
            }
        }
        val dockKeys = data.state.strings("dock")
        actions[if (key in dockKeys) "Remove from dock" else "Pin to dock"] = {
            data.change { put("dock", JSONArray(if (key in dockKeys) dockKeys - key else dockKeys + key)) }
            if (screen == "home") showHome() else toast("Dock updated")
        }
        val favorites = data.state.strings("favorites")
        actions[if (key in favorites) "Remove favorite" else "Add favorite"] = {
            data.change { put("favorites", JSONArray(if (key in favorites) favorites - key else favorites + key)) }
            if (screen == "drawer") showDrawer()
        }
        val hidden = data.state.strings("hidden")
        actions[if (key in hidden) "Show in drawer" else "Hide from drawer"] = {
            data.change { put("hidden", JSONArray(if (key in hidden) hidden - key else hidden + key)) }
            if (screen == "drawer") showDrawer()
        }
        actions["Change app icon"] = { pickIcon(key) }
        if (data.state.optJSONObject("customIcons")?.has(key) == true) actions["Reset app icon"] = {
            data.change { optJSONObject("customIcons")?.remove(key) }
            if (screen == "home") showHome() else showDrawer()
        }
        actions["Android app info"] = { details(item) }
    }
    choose(item?.title ?: folder(key)?.optString("name") ?: "Tile", actions.keys.toList()) { actions.values.elementAt(it).invoke() }
}

private fun HomeActivity.addToPage(key: String) {
    val rows = data.state.optInt("rows").coerceIn(0, 12)
    var target = page
    while (target < 31 && rows > 0 && data.page(target).size >= data.columns(target) * rows && key !in data.page(target)) target++
    if (key !in data.page(target)) data.setPage(target, data.page(target) + key)
}

private fun HomeActivity.addPage() {
    if (data.pageCount() >= 32) { toast("Reached 32 pages"); return }
    val next = data.pageCount()
    data.setPage(next, emptyList())
    goToPage(next)
}

internal fun HomeActivity.layoutMenu() {
    val actions = linkedMapOf<String, () -> Unit>()
    if (selected.isNotEmpty()) {
        actions["Move selected to page"] = {
            choose("Move to page", (1..data.pageCount()).map { "Page $it" }) { target ->
                if (target != page) {
                    val existing = data.page(page)
                    val moving = existing.filter { it in selected }
                    data.change {
                        val pages = optJSONArray("pages") ?: JSONArray()
                        pages.put(page, JSONArray(existing - moving.toSet()))
                        pages.put(target, JSONArray((data.page(target) + moving).distinct()))
                        put("pages", pages)
                    }
                    goToPage(target)
                }
            }
        }
        actions["Create folder"] = {
            input("Folder name", "") { name ->
                if (name.isBlank()) "Enter a folder name" else {
                    val existing = data.page(page)
                    val moving = existing.filter { it in selected && !it.startsWith("folder:") }
                    if (moving.isNotEmpty()) {
                        val key = "folder:" + UUID.randomUUID()
                        val next = (existing - moving.toSet()).toMutableList()
                        next.add(existing.indexOf(moving.first()).coerceAtMost(next.size), key)
                        data.change {
                            val folders = optJSONObject("folders") ?: JSONObject()
                            folders.put(key, JSONObject().put("name", name.take(35)).put("apps", JSONArray(moving)))
                            val pages = optJSONArray("pages") ?: JSONArray()
                            put("folders", folders)
                            put("pages", pages.put(page, JSONArray(next)))
                        }
                    }
                    selected.clear()
                    showHome()
                    null
                }
            }
        }
        actions["Clear selection"] = { selected.clear(); showHome() }
    }
    actions["Add widget"] = widgets::showPicker
    actions["Add home page"] = { addPage() }
    actions["Sort page alphabetically"] = {
        data.setPage(page, data.page(page).sortedBy { app(it)?.title?.lowercase() ?: folder(it)?.optString("name")?.lowercase() ?: it })
        showHome()
    }
    actions["Columns on this page"] = { number("Page columns", data.columns(page), 3..8) { data.setColumns(page, it); showHome() } }
    actions["Arrange dock"] = {
        val items = data.state.strings("dock").mapNotNull(::app)
        if (items.isEmpty()) toast("Pin an app from the drawer first") else choose("Dock apps", items.map { it.title }) { index ->
            val item = items[index]
            choose(item.title, listOf("Move to first slot", "Remove from dock")) { choice ->
                val rest = data.state.strings("dock") - item.key
                data.change { put("dock", JSONArray(if (choice == 0) listOf(item.key) + rest else rest)) }
                showHome()
            }
        }
    }
    actions["Undo"] = { if (!data.step(false)) toast("Nothing to undo"); selected.clear(); showHome() }
    actions["Redo"] = { if (!data.step(true)) toast("Nothing to redo"); selected.clear(); showHome() }
    actions["Grid settings"] = { showSettings("Grid & Layout") }
    choose("Edit layout", actions.keys.toList()) { actions.values.elementAt(it).invoke() }
}
