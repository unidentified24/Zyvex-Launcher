package com.velixio.zyvex

import android.app.Activity
import android.app.AlertDialog
import android.app.WallpaperManager
import android.content.ClipData
import android.content.Intent
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.Executors

private const val APK = 60
private const val EXPORT = 61
private const val IMPORT = 62
private const val HOME_WALLPAPER = 63
private const val LOCK_WALLPAPER = 64
private const val FILE = 65
private const val INSTALL_RESULT = 66
private const val INSTALL_ACCESS = 68
private const val APK_TYPE = "application/vnd.android.package-archive"
private val fileWorker = Executors.newSingleThreadExecutor()

internal fun HomeActivity.pickApk() = openDocument(APK_TYPE, APK)
internal fun HomeActivity.browseFiles() = openDocument("*/*", FILE)
internal fun HomeActivity.pickWallpaper(lock: Boolean) = openDocument("image/*", if (lock) LOCK_WALLPAPER else HOME_WALLPAPER)
internal fun HomeActivity.pickBackup(export: Boolean) {
    if (export) {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json").putExtra(Intent.EXTRA_TITLE, "ZYVEX-backup.json")
        runCatching { startActivityForResult(intent, EXPORT) }.onFailure { toast("File picker unavailable") }
    } else openDocument("application/json", IMPORT)
}

private fun HomeActivity.openDocument(type: String, request: Int) {
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type)
    runCatching { startActivityForResult(intent, request) }.onFailure { toast("File picker unavailable") }
}

internal fun HomeActivity.handleDocumentResult(request: Int, result: Int, intent: Intent?) {
    if (request == INSTALL_ACCESS) {
        val name = pendingInstall
        if (name != null && packageManager.canRequestPackageInstalls()) {
            val file = File(File(cacheDir, "installer"), name)
            if (file.isFile) installApk(file)
        }
        return
    }
    if (request == INSTALL_RESULT) {
        pendingInstall?.let { File(File(cacheDir, "installer"), it).delete() }
        pendingInstall = null
        toast(if (result == Activity.RESULT_OK) "Android reported installation complete" else "Installation canceled or failed")
        return
    }
    if (request == 50 && screen == "settings") { showSettings(section); return }
    val uri = intent?.data ?: return
    if (result != Activity.RESULT_OK) return
    when (request) {
        APK -> inspectApk(uri)
        ICON_DOCUMENT -> saveIcon(uri)
        SEARCH_FOLDER_REQUEST -> fileSearch.select(uri, intent.flags)
        EXPORT -> exportBackup(uri)
        IMPORT -> importBackup(uri)
        HOME_WALLPAPER, LOCK_WALLPAPER -> applyWallpaper(uri, request == LOCK_WALLPAPER)
        FILE -> {
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, contentResolver.getType(uri) ?: "*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { startActivity(view) }.onFailure { toast("No app can open that file") }
        }
    }
}

private fun InputStream.readBounded(maxBytes: Int): ByteArray {
    val result = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val size = read(buffer)
        if (size < 0) break
        require(result.size() + size <= maxBytes)
        result.write(buffer, 0, size)
    }
    return result.toByteArray()
}

private fun HomeActivity.exportBackup(uri: Uri) {
    val defaultWidgets = JSONObject()
    val prefs = WidgetViews.prefs(this)
    WidgetKind.entries.forEach { kind -> prefs.getString(kind.name, null)?.let { defaultWidgets.put(kind.name, JSONObject(it)) } }
    val backup = JSONObject().put("version", 1).put("launcher", data.forBackup()).put("widgetDefaults", defaultWidgets).toString(2)
    fileWorker.execute {
        val saved = runCatching { requireNotNull(contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(backup) } }.isSuccess
        runOnUiThread { toast(if (saved) "Backup saved" else "Could not save backup") }
    }
}

private fun HomeActivity.importBackup(uri: Uri) {
    fileWorker.execute {
        val backup = runCatching {
            requireNotNull(contentResolver.openInputStream(uri)).use { JSONObject(it.readBounded(2_000_000).toString(Charsets.UTF_8)) }
                .apply {
                    require(optInt("version") == 1)
                    getJSONObject("launcher")
                }
        }.getOrNull()
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (backup == null) { toast("This is not a valid ZYVEX backup"); return@runOnUiThread }
            AlertDialog.Builder(this, dialogTheme()).setTitle("Restore ZYVEX settings?")
                .setMessage("The imported layout and preferences will replace the current ones.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Restore") { _, _ ->
                    val success = runCatching {
                        data.restore(backup)
                        val defaults = backup.optJSONObject("widgetDefaults")
                        WidgetViews.prefs(this).edit().apply {
                            WidgetKind.entries.forEach { kind ->
                                val record = defaults?.optJSONObject(kind.name)
                                if (record == null) remove(kind.name) else putString(kind.name, record.toString())
                            }
                        }.apply()
                        WidgetViews.worker.execute { WidgetKind.entries.forEach { WidgetViews.refresh(applicationContext, it) } }
                    }.isSuccess
                    if (success) { page = data.state.optInt("activePage", 0); showHome(); toast("Backup restored") }
                    else toast("Could not restore backup")
                }.show()
        }
    }
}

private fun HomeActivity.applyWallpaper(uri: Uri, lock: Boolean) {
    fileWorker.execute {
        val ok = runCatching {
            val source = ImageDecoder.createSource(contentResolver, uri)
            val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                var sample = 1
                while (maxOf(info.size.width, info.size.height) / sample > 3200) sample *= 2
                decoder.setTargetSampleSize(sample)
            }
            try {
                WallpaperManager.getInstance(this).setBitmap(bitmap, null, false,
                    if (lock) WallpaperManager.FLAG_LOCK else WallpaperManager.FLAG_SYSTEM)
            } finally { bitmap.recycle() }
        }.isSuccess
        runOnUiThread {
            if (ok && !lock) {
                data.change { put("wallpaperVisible", true); put("opacity", 63) }
                if (screen == "settings") showSettings(section)
            }
            toast(if (ok) "Wallpaper applied" else "Android could not apply the wallpaper")
        }
    }
}

private fun HomeActivity.inspectApk(uri: Uri) {
    fileWorker.execute {
        val inspected = runCatching {
            val directory = File(cacheDir, "installer").apply { mkdirs() }
            val cutoff = System.currentTimeMillis() - 86_400_000
            directory.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
            val apk = File(directory, UUID.randomUUID().toString() + ".apk")
            try {
                requireNotNull(contentResolver.openInputStream(uri)).use { source ->
                    apk.outputStream().use { target -> source.copyTo(target) }
                }
                val info = requireNotNull(packageManager.getPackageArchiveInfo(apk.path, 0))
                val app = info.applicationInfo?.apply { sourceDir = apk.path; publicSourceDir = apk.path }
                val label = app?.loadLabel(packageManager) ?: info.packageName
                val description = "${info.packageName}\nVersion ${info.versionName ?: "Unknown"} (${info.longVersionCode})\n${apk.length() / 1024} KiB"
                Triple(apk, label, description)
            } catch (exception: Exception) {
                apk.delete()
                throw exception
            }
        }.getOrNull()
        runOnUiThread {
            if (isDestroyed || isFinishing) return@runOnUiThread
            if (inspected == null) { toast("This file could not be read as an Android APK"); return@runOnUiThread }
            val (apk, label, description) = inspected
            AlertDialog.Builder(this, dialogTheme()).setTitle(label).setMessage(description)
                .setNegativeButton("Cancel") { _, _ -> apk.delete() }
                .setPositiveButton("Open Android installer") { _, _ -> installApk(apk) }.show()
        }
    }
}

internal fun HomeActivity.installApk(apk: File) {
    pendingInstall = apk.name
    if (!packageManager.canRequestPackageInstalls()) {
        AlertDialog.Builder(this, dialogTheme()).setTitle("Allow APK installation")
            .setMessage("Android requires your permission to open the installer from ZYVEX. Return here after enabling it.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Android settings") { _, _ ->
                val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
                runCatching { startActivityForResult(intent, INSTALL_ACCESS) }.onFailure { toast("Installer permission screen unavailable") }
            }.show()
        return
    }
    val uri = Uri.Builder().scheme("content").authority("$packageName.apk").appendPath(apk.name).build()
    val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
        data = uri
        clipData = ClipData.newRawUri("APK", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        putExtra(Intent.EXTRA_RETURN_RESULT, true)
    }
    runCatching { startActivityForResult(intent, INSTALL_RESULT) }.onFailure { toast("Android installer unavailable") }
}

