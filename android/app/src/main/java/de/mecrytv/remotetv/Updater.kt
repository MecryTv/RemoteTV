package de.mecrytv.remotetv

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableSharedFlow
import org.json.JSONException
import org.json.JSONObject

/** [sha256] nennt GitHub zu jeder Datei, damit fällt ein beschädigter Download auf. */
data class Release(val version: String, val notes: List<String>, val size: Long, val sha256: String)

private const val REPO = "MecryTv/RemoteTV"
private const val MAX_APK = 50_000_000L

fun isNewer(version: String, than: String): Boolean {
    val (a, b) = listOf(version, than).map { v -> v.split(".").map { it.toIntOrNull() ?: 0 } }
    for (i in 0 until maxOf(a.size, b.size)) {
        val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
        if (d != 0) return d > 0
    }
    return false
}

/** Null, wenn das Release keine passende APK mit Prüfsumme hat. */
fun parseRelease(json: String): Release? = try {
    val data = JSONObject(json)
    val version = Regex("v(\\d{1,4}(?:\\.\\d{1,4}){1,2})").matchEntire(data.getString("tag_name"))?.groupValues?.get(1)
    val assets = data.getJSONArray("assets")
    val apk = (0 until assets.length()).map(assets::getJSONObject).find { it.getString("name") == "Remote-TV-$version.apk" }
    val sha256 = apk?.optString("digest").orEmpty().removePrefix("sha256:")
    val size = apk?.getLong("size") ?: 0
    if (version == null || !sha256.matches(Regex("[0-9a-f]{64}")) || size !in 1..MAX_APK) null else {
        val notes = Regex("^[-*] +(.+)", RegexOption.MULTILINE).findAll(data.optString("body")).take(4)
            .map { it.groupValues[1].replace(Regex("\\*\\*|`|\\[([^\\]]*)\\]\\([^)]*\\)"), "$1").trim().take(200) }
        Release(version, notes.toList(), size, sha256)
    }
} catch (_: JSONException) {
    null
}

/** Holt neue Versionen von GitHub. Blockiert, immer aus Dispatchers.IO aufrufen. */
class Updater(private val api: String = "https://api.github.com", private val files: String = "https://github.com") {

    private fun <T> get(url: String, read: (HttpURLConnection) -> T): T {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            return read(c)
        } finally {
            c.disconnect()
        }
    }

    fun newest(): Release? = get("$api/repos/$REPO/releases/latest") { c -> parseRelease(c.inputStream.use { it.readAtMost(1_000_000) }.decodeToString()) }

    /** Schreibt die APK nach [out] und meldet den Fortschritt in Prozent. */
    fun download(release: Release, out: OutputStream, onPercent: (Int) -> Unit) =
        get("$files/$REPO/releases/download/v${release.version}/Remote-TV-${release.version}.apk") { c ->
            val hash = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(32_768)
            var done = 0L
            var percent = 0
            c.inputStream.use { input ->
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    done += n
                    if (done > release.size) throw IOException("Datei ist zu groß")
                    hash.update(buffer, 0, n)
                    out.write(buffer, 0, n)
                    val now = (done * 100 / release.size).toInt()
                    if (now != percent) onPercent(now)
                    percent = now
                }
            }
            if (hash.digest().joinToString("") { "%02x".format(it) } != release.sha256) throw IOException("Prüfsumme stimmt nicht")
        }

    /**
     * Lädt die APK und übergibt sie Android. Das Ergebnis meldet [UpdateReceiver].
     * Android selbst lehnt ältere Versionen und fremde Signaturen ab.
     */
    fun install(context: Context, release: Release, onPercent: (Int) -> Unit, onDownloaded: () -> Unit) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(release.size)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = installer.createSession(params)
        var isHandedOver = false
        try {
            installer.openSession(id).use { session ->
                session.openWrite("app.apk", 0, release.size).use { out ->
                    download(release, out, onPercent)
                    session.fsync(out)
                }
                onDownloaded()
                // Android trägt das Ergebnis in den Intent ein, deshalb muss er veränderbar sein. Er geht nur an diese App.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                session.commit(PendingIntent.getBroadcast(context, id, Intent(context, UpdateReceiver::class.java), flags).intentSender)
                isHandedOver = true
            }
        } catch (e: SecurityException) {
            throw IOException(e)
        } finally {
            if (!isHandedOver) runCatching { installer.abandonSession(id) }
        }
    }
}

/** Nimmt entgegen, was Android zur Installation meldet. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        results.tryEmit(intent)
    }

    companion object {
        val results = MutableSharedFlow<Intent>(extraBufferCapacity = 4)
    }
}
