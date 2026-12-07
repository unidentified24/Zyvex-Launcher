package com.velixio.zyvex

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.Future
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

internal object Updates {
    const val REPO = "unidentified24/Zyvex-Launcher"
    private const val API = "https://api.github.com/repos/$REPO"
    private const val KEY = "zyvex.github-updates"
    private const val JOB = 6800
    private const val DAY = 86_400_000L
    private const val MAX_APK = 100 * 1024 * 1024
    private val releaseTag = Regex("v?(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})")
    private val assetDigest = Regex("sha256:[0-9a-f]{64}")
    private val worker = Executors.newSingleThreadExecutor()

    fun preferences(context: Context) = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    fun status(context: Context): String = preferences(context).getString("status", null)
        ?: if (hasCredential(context)) "Ready to check" else "Connect to the private GitHub repository"
    fun hasCredential(context: Context) = preferences(context).contains("credential")
    fun ready(context: Context): File? {
        val name = preferences(context).getString("ready", null) ?: return null
        if (!name.matches(Regex("[0-9a-f-]{36}\\.apk"))) return null
        return File(File(context.cacheDir, "installer"), name).takeIf { it.isFile }
    }

    fun setCredential(context: Context, token: String) {
        require(token.length in 20..512 && token.all { it.isLetterOrDigit() || it == '_' || it == '-' })
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encoded = encode(cipher.iv) + ":" + encode(cipher.doFinal(token.toByteArray(Charsets.UTF_8)))
        val prefs = preferences(context)
        val oldApk = ready(context)
        prefs.edit().clear().putString("credential", encoded).apply()
        oldApk?.delete()
        schedule(context)
    }

    fun clearCredential(context: Context) {
        val oldApk = ready(context)
        preferences(context).edit().clear().apply()
        oldApk?.delete()
        schedule(context)
    }

    fun schedule(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (!hasCredential(context) || !preferences(context).getBoolean("automatic", true)) {
            scheduler.cancel(JOB)
            return
        }
        if (scheduler.getPendingJob(JOB) != null) return
        scheduler.schedule(JobInfo.Builder(JOB, ComponentName(context, UpdateJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
            .setPeriodic(DAY)
            .setPersisted(true)
            .build())
    }

    fun check(context: Context, done: (() -> Unit)? = null): Future<*> = worker.submit {
        try { checkRelease(context.applicationContext) } finally { done?.invoke() }
    }

    private fun checkRelease(context: Context) {
        val prefs = preferences(context)
        val encrypted = prefs.getString("credential", null) ?: return
        val app = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val incoming = try {
            val token = decrypt(encrypted)
            val lastRelease = get(URI("$API/releases/latest"), token, "application/vnd.github+json") { input, _ ->
                JSONObject(input.readMax(1_000_000).toString(Charsets.UTF_8))
            }
            val tag = lastRelease.getString("tag_name")
            val version = releaseTag.matchEntire(tag)?.groupValues?.drop(1)?.joinToString(".")
                ?: throw IOException("Latest release has an unsupported version tag")
            if (!isNewer(version, app.versionName.orEmpty())) {
                clearDownload(context, encrypted, "ZYVEX is up to date")
                return
            }
            val assets = lastRelease.getJSONArray("assets")
            val asset = (0 until assets.length()).asSequence().map { assets.getJSONObject(it) }
                .singleOrNull { it.optString("name") == "ZYVEX-$version.apk" }
                ?: throw IOException("Latest release is missing its ZYVEX APK")
            val id = asset.getLong("id")
            val size = asset.getLong("size")
            require(id > 0 && size in 1..MAX_APK.toLong())
            val digest = asset.optString("digest").takeIf(assetDigest::matches)
            if (prefs.getLong("asset", -1) == id && ready(context) != null) {
                saveStatus(context, encrypted, "ZYVEX $version is ready to install")
                return
            }
            val directory = File(context.cacheDir, "installer").apply { mkdirs() }
            val apk = File(directory, UUID.randomUUID().toString() + ".apk")
            try {
                val receivedDigest = get(URI("$API/releases/assets/$id"), token, "application/octet-stream") { source, contentType ->
                    if (contentType?.startsWith("application/json") == true) throw IOException("GitHub did not return an APK")
                    val checksum = MessageDigest.getInstance("SHA-256")
                    apk.outputStream().use { target ->
                        val buffer = ByteArray(32 * 1024)
                        var total = 0L
                        while (true) {
                            if (Thread.currentThread().isInterrupted) throw InterruptedException()
                            val count = source.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > size) throw IOException("APK exceeds release asset size")
                            target.write(buffer, 0, count)
                            checksum.update(buffer, 0, count)
                        }
                        if (total != size) throw IOException("APK download was incomplete")
                    }
                    "sha256:" + checksum.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
                }
                if (digest != null && receivedDigest != digest) throw IOException("APK checksum did not match")
                val candidate = context.packageManager.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
                    ?: throw IOException("Downloaded file is not an Android APK")
                if (candidate.packageName != context.packageName || candidate.versionName != version ||
                    candidate.longVersionCode <= app.longVersionCode || !sameSigner(app, candidate)) {
                    throw IOException("APK package, signing key, or version did not match")
                }
                Triple(apk, version, id)
            } catch (failure: Exception) { apk.delete(); throw failure }
        } catch (_: InterruptedException) {
            return
        } catch (failure: FeedFailure) {
            saveStatus(context, encrypted, when (failure.code) {
                401, 403 -> "GitHub denied access. Check the repository token or try again later."
                404 -> "No release accessible. Check your token access and the repository releases."
                else -> "GitHub returned HTTP ${failure.code}. Try again later."
            })
            return
        } catch (failure: Exception) {
            val message = failure.message
            saveStatus(context, encrypted, when (message) {
                "APK package, signing key, or version did not match", "APK checksum did not match",
                "Latest release is missing its ZYVEX APK", "Latest release has an unsupported version tag" -> message
                else -> "Update check could not finish. Try again later."
            })
            return
        }
        val (apk, version, assetId) = incoming
        if (prefs.getString("credential", null) != encrypted) { apk.delete(); return }
        val previous = ready(context)
        prefs.edit().putString("status", "ZYVEX $version is ready to install")
            .putString("ready", apk.name).putLong("asset", assetId).apply()
        previous?.delete()
    }

    private fun sameSigner(current: PackageInfo, candidate: PackageInfo): Boolean {
        val original = current.signingInfo?.apkContentsSigners?.toSet().orEmpty()
        val replacement = candidate.signingInfo?.apkContentsSigners?.toSet().orEmpty()
        return original.isNotEmpty() && original == replacement
    }

    internal fun isNewer(remote: String, local: String): Boolean {
        fun parse(version: String) = releaseTag.matchEntire(version)?.groupValues?.drop(1)?.map(String::toInt)
        val candidate = parse(remote) ?: return false
        val current = parse(local) ?: return false
        for (index in 0..2) if (candidate[index] != current[index]) return candidate[index] > current[index]
        return false
    }

    private fun clearDownload(context: Context, credential: String, status: String) {
        val prefs = preferences(context)
        if (prefs.getString("credential", null) != credential) return
        val previous = ready(context)
        prefs.edit().putString("status", status).remove("ready").remove("asset").apply()
        previous?.delete()
    }

    private fun saveStatus(context: Context, credential: String, status: String) {
        val prefs = preferences(context)
        if (prefs.getString("credential", null) == credential)
            prefs.edit().putString("status", status).apply()
    }

    private class FeedFailure(val code: Int) : IOException()

    private fun <T> get(url: URI, token: String, accept: String, consume: (InputStream, String?) -> T): T {
        var next = url
        repeat(5) {
            val host = next.host?.lowercase()
            val apiHost = host == "api.github.com"
            val downloadHost = host == "github.com" || host == "objects.githubusercontent.com" ||
                host == "release-assets.githubusercontent.com" || host == "github-releases.githubusercontent.com"
            if (next.scheme != "https" || next.userInfo != null || next.port !in setOf(-1, 443) ||
                !(downloadHost || apiHost && next.path.startsWith("/repos/$REPO/releases/"))) {
                throw IOException("Unrecognized update server")
            }
            val connection = next.toURL().openConnection() as HttpsURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 7000
            connection.readTimeout = 12000
            connection.setRequestProperty("Accept", accept)
            connection.setRequestProperty("User-Agent", "ZYVEX Android updater")
            if (apiHost) connection.setRequestProperty("Authorization", "Bearer $token")
            try {
                val code = connection.responseCode
                if (code in 300..399) {
                    val destination = connection.getHeaderField("Location") ?: throw IOException("Update redirected without a location")
                    next = next.resolve(destination)
                } else {
                    if (code != 200) throw FeedFailure(code)
                    return connection.inputStream.use { consume(it, connection.contentType) }
                }
            } finally { connection.disconnect() }
        }
        throw IOException("Too many update redirects")
    }

    private fun InputStream.readMax(limit: Int): ByteArray {
        val bytes = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = read(buffer)
            if (count < 0) return bytes.toByteArray()
            if (bytes.size() + count > limit) throw IOException("Update metadata is too large")
            bytes.write(buffer, 0, count)
        }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return generator.generateKey()
    }

    private fun decrypt(value: String): String {
        val (iv, text) = value.split(':', limit = 2)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        return cipher.doFinal(Base64.decode(text, Base64.NO_WRAP)).toString(Charsets.UTF_8)
    }

    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
}

class UpdateJob : JobService() {
    private var running: Future<*>? = null
    private var generation = 0

    override fun onStartJob(params: JobParameters): Boolean {
        val current = ++generation
        running = Updates.check(applicationContext) {
            android.os.Handler(mainLooper).post {
                if (generation == current && running != null) {
                    running = null
                    jobFinished(params, false)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        generation++
        running?.cancel(true)
        running = null
        return false
    }
}
