package de.mecrytv.remotetv

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class Screen { Search, Found, Empty, Blocked, Remote }
enum class Sheet { Text, Inputs, Device, Address, Update }
enum class Link { Idle, Connecting, Connected }

data class UiState(
    val splash: Boolean = true,
    val screen: Screen = Screen.Search,
    val sheet: Sheet? = null,
    val found: List<Tv> = emptyList(),
    /** Der zuletzt benutzte Fernseher, wenn er ausgeschaltet ist und deshalb auf keine Suche antwortet. */
    val asleep: Tv? = null,
    val tv: Tv? = null,
    val link: Link = Link.Idle,
    val isOn: Boolean = true,
    val isLost: Boolean = false,
    /** Keine Verbindung, weil das Handy gar nicht im Netz des Fernsehers ist. */
    val isAway: Boolean = false,
    /** Der Fernseher lässt sich gerade Zeit. Die Tasten bleiben bedienbar. */
    val isSlow: Boolean = false,
    val isBusy: Boolean = false,
    val app: String? = null,
    val play: String = "",
    val sent: String = "",
    val sentCount: Int = 0,
    val addressError: String = "",
    /** Zuletzt an den Fernseher geschriebener Text. Er selbst verrät nicht, was im Suchfeld steht. */
    val typed: String = "",
    /** Diese App. [release] ist das neueste auf GitHub, auch wenn es nicht neuer ist. */
    val version: String = "",
    val release: Release? = null,
    val updateStep: UpdateStep = UpdateStep.Offer,
    val loaded: Int = 0,
    val updateNote: String = "",
    val icons: Map<String, ImageBitmap> = emptyMap(),
)

const val CONNECTED = "Verbunden"

/** Alles, was die Oberfläche auslösen kann. */
interface Actions {
    fun endSplash()
    fun search()
    fun open(sheet: Sheet?)
    fun connect(tv: Tv)
    fun connectAddress(input: String)
    fun recheck()
    fun reconnect()
    fun press(key: Key, isRepeat: Boolean = false)
    fun launch(app: TvApp)
    fun type(text: String)
    fun openWifi()
    fun lookForUpdate()
    fun update()
    fun confirmUpdate()
}

class RemoteViewModel @JvmOverloads constructor(application: Application, private val updater: Updater = Updater()) : AndroidViewModel(application), Actions {
    var state by mutableStateOf(UiState())
        private set

    private val roku = Roku()
    private val prefs = application.getSharedPreferences("tv", Context.MODE_PRIVATE)
    private val commands = Channel<String>(Channel.UNLIMITED)
    private var pending = 0
    private var job: Job? = null
    private var sentJob: Job? = null

    /** Meldet [watch], dass sich am Fernseher gleich etwas ändert. */
    private val nudge = Channel<Unit>(Channel.CONFLATED)

    // Direkt nach einem Befehl meldet der Fernseher noch den alten Stand, so lange gilt die eigene Anzeige.
    private var appFixedUntil = 0L
    private var playFixedUntil = 0L
    private var powerFixedUntil = 0L

    private var lookedAt: Long? = null
    private var isOffered = false
    private var confirmation: Intent? = null

    init {
        val version = application.packageManager.getPackageInfo(application.packageName, 0).versionName.orEmpty()
        // Nach dem Einspielen startet die neue Version frisch und meldet, dass es geklappt hat.
        val isUpdated = pref("updating") == version
        if (isUpdated) prefs.edit().remove("updating").apply()
        state = state.copy(version = version, updateStep = if (isUpdated) UpdateStep.Done else UpdateStep.Offer)
        viewModelScope.launch { UpdateReceiver.results.collect(::onInstallResult) }
        viewModelScope.launch {
            for (command in commands) {
                deliver(command)
                pending--
                nudge.trySend(Unit)
            }
        }
        state = state.copy(typed = pref("typed"))
        val tv = lastTv()
        if (tv == null) search() else {
            state = state.copy(screen = Screen.Remote, tv = tv)
            loadIcons(tv)
            reconnect()
        }
    }

    private fun lastTv() = prefs.getString("ip", null)?.let { Tv(it, pref("name"), pref("model"), pref("size"), pref("mac")) }

    /** Ohne MAC-Adresse lässt sich der Fernseher nicht wecken. */
    private suspend fun isAsleep(tv: Tv) = tv.mac.isNotEmpty() && io { isInSameNet(tv.ip) } == true

    private fun pref(key: String) = prefs.getString(key, "").orEmpty()

    /** Ein laufender Suchlauf oder Verbindungsversuch wird vom nächsten abgelöst. */
    private fun replaceJob(block: suspend () -> Unit) {
        job?.cancel()
        job = viewModelScope.launch { block() }
    }

    private suspend fun <T> io(block: () -> T): T? = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (_: IOException) {
            null
        }
    }

    override fun endSplash() { state = state.copy(splash = false); offerUpdate() }

    override fun open(sheet: Sheet?) {
        if (sheet == null && state.sheet == Sheet.Update && state.updateStep == UpdateStep.Offer) prefs.edit().putString("later", today()).apply()
        state = state.copy(sheet = sheet, addressError = "", updateNote = "")
    }

    override fun search() = replaceJob {
        state = state.copy(screen = Screen.Search, sheet = null, link = Link.Idle, isLost = false, isBusy = false)
        val awake = io { roku.discover() }.orEmpty().map { it.tv }
        val asleep = lastTv()?.takeIf { last -> awake.none { it.mac == last.mac } && isAsleep(last) }
        val found = awake + listOfNotNull(asleep)
        state = state.copy(screen = if (found.isEmpty()) Screen.Empty else Screen.Found, found = found, asleep = asleep)
    }

    override fun connect(tv: Tv) = replaceJob {
        if (tv == state.asleep) {
            state = state.copy(screen = Screen.Remote, tv = tv, isOn = false, isLost = false, app = null, play = "")
            loadIcons(tv)
            return@replaceJob
        }
        state = state.copy(screen = Screen.Found, tv = tv, link = Link.Connecting)
        val info = io { roku.info(tv.ip) }
        if (info == null) state = state.copy(screen = Screen.Empty, link = Link.Idle) else enter(info)
    }

    override fun connectAddress(input: String) {
        val ip = input.trim()
        val error = when {
            ip.isEmpty() -> "Bitte eine Adresse eingeben."
            !isPrivateIp(ip) -> "Das ist keine gültige Adresse im Heimnetz. Beispiel: 192.168.0.82"
            else -> null
        }
        if (error != null) {
            state = state.copy(addressError = error)
            return
        }
        replaceJob {
            state = state.copy(isBusy = true, addressError = "")
            val info = io { roku.info(ip) }
            state = state.copy(isBusy = false)
            if (info == null) {
                state = state.copy(addressError = "Unter $ip antwortet kein Fernseher.")
            } else {
                state = state.copy(screen = Screen.Found, sheet = null, found = listOf(info.tv), tv = info.tv, link = Link.Connecting)
                enter(info)
            }
        }
    }

    override fun recheck() = replaceJob {
        val tv = state.tv ?: return@replaceJob
        state = state.copy(isBusy = true)
        val info = io { roku.info(tv.ip) }
        state = state.copy(isBusy = false)
        if (info?.controllable == true) {
            state = state.copy(screen = Screen.Found, found = listOf(info.tv), link = Link.Connecting)
            enter(info)
        }
    }

    private suspend fun enter(info: TvInfo) {
        remember(info.tv)
        if (!info.controllable) {
            state = state.copy(screen = Screen.Blocked, tv = info.tv, link = Link.Idle)
            return
        }
        state = state.copy(tv = info.tv, link = Link.Connected)
        val (app, play) = running(info.tv)
        delay(250)
        state = state.copy(screen = Screen.Remote, isOn = info.isOn, isLost = false, app = app, play = play).withSent(CONNECTED)
        loadIcons(info.tv)
    }

    override fun reconnect() = replaceJob {
        val tv = state.tv ?: return@replaceJob
        state = state.copy(isBusy = true)
        // Der Router vergibt manchmal eine neue Adresse, dann hilft die Suche nach demselben Gerät.
        // Aus antwortet er gar nicht, deshalb nicht erst die lange Zeitüberschreitung abwarten.
        val first = viewModelScope.async { io { roku.info(tv.ip) } }
        val info = withTimeoutOrNull(800) { first.await() }
            ?: io { roku.discover() }.orEmpty().find { it.tv.mac.isNotEmpty() && it.tv.mac == tv.mac }
        val isAsleep = info == null && isAsleep(tv)
        state = state.copy(isBusy = false)
        when {
            info != null -> apply(info)
            isAsleep -> state = state.copy(isOn = false, isLost = false, app = null, play = "")
            else -> lose()
        }
    }

    private suspend fun lose() {
        val ip = state.tv?.ip ?: return
        val isAway = io { !isInSameNet(ip) } == true
        state = state.copy(isLost = true, isAway = isAway, isSlow = false)
    }

    private suspend fun running(tv: Tv) = coroutineScope {
        val play = async { io { roku.player(tv.ip) }.orEmpty() }
        io { roku.activeApp(tv.ip) } to play.await()
    }

    private suspend fun apply(info: TvInfo) {
        if (info.tv != state.tv) remember(info.tv)
        if (!info.controllable) {
            state = state.copy(screen = Screen.Blocked, sheet = null, tv = info.tv, isLost = false)
            return
        }
        val (app, play) = running(info.tv)
        val now = SystemClock.elapsedRealtime()
        val wasLost = state.isLost || state.sentCount == 0
        state = state.copy(
            tv = info.tv, isLost = false, isSlow = false,
            isOn = if (now < powerFixedUntil) state.isOn else info.isOn,
            app = if (now < appFixedUntil) state.app else app,
            play = if (now < playFixedUntil) state.play else play,
        )
        if (state.typed.isNotEmpty() && prefs.getString("typedApp", null) != state.app) keepTyped("")
        if (wasLost) state = state.withSent(CONNECTED)
        offerUpdate()
    }

    /** Fragt jede Sekunde und direkt nach jedem Befehl, was läuft, solange die App sichtbar ist. */
    suspend fun watch() {
        lookedAt.let { if (it == null || SystemClock.elapsedRealtime() - it > 6 * 3_600_000) viewModelScope.launch { look() } }
        var misses = 0
        while (true) {
            if (withTimeoutOrNull(1000) { nudge.receive() } != null) delay(250)
            val tv = state.tv
            if (tv == null || state.screen != Screen.Remote || state.isBusy) continue
            val info = coroutineScope {
                val hint = launch {
                    delay(1200)
                    state = state.copy(isSlow = true)
                }
                io { roku.info(tv.ip) }.also { hint.cancel() }
            }
            // Inzwischen kann gesucht oder gewechselt worden sein.
            if (state.screen != Screen.Remote || state.tv != tv) continue
            if (info != null) {
                misses = 0
                apply(info)
            } else if (++misses >= 2 && (state.isOn || state.isLost)) {
                lose()
            } else {
                state = state.copy(isSlow = true)
            }
        }
    }

    override fun press(key: Key, isRepeat: Boolean) {
        // Beim Gedrückthalten nichts anstauen, sonst läuft der Fernseher nach dem Loslassen weiter.
        if (isRepeat && pending > 0) return
        val now = SystemClock.elapsedRealtime()
        if (key == Key.Play) {
            val next = when (state.play) { "play" -> "pause"; "pause" -> "play"; else -> state.play }
            val label = when (next) { "pause" -> "Pause"; "play" -> "Weiter"; else -> "Play" }
            if (next != state.play) playFixedUntil = now + 1500
            state = state.copy(play = next).withSent(label)
        } else {
            state = state.withSent(key.label)
        }
        if (key == Key.Delete && state.typed.isNotEmpty()) keepTyped(state.typed.run { substring(0, offsetByCodePoints(length, -1)) })
        if (key == Key.Power) powerFixedUntil = now + 5000
        if (key == Key.Power && (!state.isOn || state.isLost)) replaceJob { powerOn() } else enqueue("keypress/${key.ecp}")
        // Ein Tastendruck ist am Fernseher nur ein halber Lautstärkeschritt.
        if ((key == Key.VolumeUp || key == Key.VolumeDown) && !isRepeat) enqueue("keypress/${key.ecp}")
        if (key == Key.Power && !state.isLost) state = state.copy(isOn = !state.isOn)
    }

    private suspend fun powerOn() {
        val tv = state.tv ?: return
        state = state.copy(isBusy = true)
        var isUp = false
        for (attempt in 1..8) {
            io { roku.wake(tv.mac) }
            isUp = io { roku.send(tv.ip, "keypress/PowerOn") } != null
            if (isUp) break
            delay(1000)
        }
        if (isUp) powerFixedUntil = SystemClock.elapsedRealtime() + 5000
        if (!isUp) lose()
        state = state.copy(isBusy = false, isOn = isUp || state.isOn, isLost = !isUp)
    }

    override fun launch(app: TvApp) {
        if (!state.isOn) return replaceJob {
            state = state.copy(sheet = null)
            powerOn()
            if (!state.isLost) launch(app)
        }
        val now = SystemClock.elapsedRealtime()
        appFixedUntil = now + 6000
        playFixedUntil = now + 3000
        powerFixedUntil = now + 3000
        state = state.copy(app = app.name, play = "startup", isOn = true, sheet = null).withSent(if (app in INPUTS) "Eingang" else "App starten")
        enqueue("launch/${app.id}")
    }

    override fun type(text: String) {
        if (text.isEmpty() && state.typed.isEmpty()) return
        repeat(textCommands(state.typed).size) { enqueue("keypress/${Key.Delete.ecp}") }
        textCommands(text).forEach(::enqueue)
        keepTyped(text)
        state = state.copy(sheet = null).withSent(if (text.isEmpty()) "Text gelöscht" else "Text gesendet")
    }

    /** Gilt nur, solange dieselbe App läuft, siehe [apply]. */
    private fun keepTyped(text: String) {
        state = state.copy(typed = text)
        prefs.edit().putString("typed", text).putString("typedApp", state.app).apply()
    }

    override fun openWifi() {
        try {
            getApplication<Application>().startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            // Manche Geräte bieten die Seite nicht an, der Hinweis auf dem Bildschirm reicht dann.
        }
    }

    /* ---------- Update ---------- */

    private fun today() = "${state.release?.version} ${LocalDate.now()}"

    private suspend fun look(): Release? {
        lookedAt = SystemClock.elapsedRealtime()
        isOffered = false
        val release = io { updater.newest() }
        if (release != null) state = state.copy(release = release)
        offerUpdate()
        return release
    }

    /** Geht beim Öffnen einmal von selbst auf, nach „Später“ erst am nächsten Tag wieder. */
    private fun offerUpdate() {
        if (isOffered || state.splash || state.screen != Screen.Remote || state.sheet != null || state.isLost) return
        if (state.updateStep == UpdateStep.Done) {
            isOffered = true
            state = state.copy(sheet = Sheet.Update)
            return
        }
        val release = state.release ?: return
        isOffered = true
        if (state.updateStep == UpdateStep.Offer && isNewer(release.version, state.version) && pref("later") != today()) state = state.copy(sheet = Sheet.Update)
    }

    override fun lookForUpdate() {
        state = state.copy(updateNote = "Suche …")
        viewModelScope.launch {
            val release = look()
            if (state.sheet != Sheet.Device) return@launch
            state = when {
                release == null -> state.copy(updateNote = "GitHub ist nicht erreichbar")
                !isNewer(release.version, state.version) -> state.copy(updateNote = "Aktuell, eben geprüft")
                // Läuft gerade ein Update, zeigt das Panel dessen Stand.
                else -> state.copy(sheet = Sheet.Update, updateNote = "", updateStep = if (state.updateStep == UpdateStep.Done) UpdateStep.Offer else state.updateStep)
            }
        }
    }

    override fun update() {
        val release = state.release ?: return
        if (state.updateStep.isBusy) return
        state = state.copy(updateStep = UpdateStep.Load, loaded = 0)
        viewModelScope.launch {
            val isHandedOver = io {
                updater.install(
                    getApplication(), release,
                    onPercent = { viewModelScope.launch { state = state.copy(loaded = it) } },
                    onDownloaded = {
                        prefs.edit().putString("updating", release.version).commit()
                        viewModelScope.launch { state = state.copy(updateStep = UpdateStep.Install) }
                    },
                )
            } != null
            if (!isHandedOver) showUpdate(UpdateStep.Failed)
        }
    }

    private fun showUpdate(step: UpdateStep) { state = state.copy(sheet = Sheet.Update, updateStep = step) }

    @Suppress("DEPRECATION") // Die neue Fassung von getParcelableExtra gibt es erst ab Android 13.
    private fun onInstallResult(result: Intent) {
        when (result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                confirmation = result.getParcelableExtra(Intent.EXTRA_INTENT)
                showUpdate(UpdateStep.Confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // Android beendet die App und tauscht sie aus.
            // Im Fenster von Android auf „Abbrechen“ getippt.
            PackageInstaller.STATUS_FAILURE_ABORTED -> showUpdate(UpdateStep.Offer)
            else -> showUpdate(UpdateStep.Failed)
        }
    }

    override fun confirmUpdate() {
        try {
            getApplication<Application>().startActivity((confirmation ?: return).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            showUpdate(UpdateStep.Failed)
        }
    }

    private fun enqueue(command: String) {
        pending++
        commands.trySend(command)
    }

    private suspend fun deliver(command: String) {
        val tv = state.tv ?: return
        if (state.isLost) return
        if (io { roku.send(tv.ip, command) } != null) return
        // Abgelehnt oder nicht erreichbar? Die Geräteinfo verrät, was von beidem.
        val info = io { roku.info(tv.ip) }
        if (info != null) apply(info) else if (state.isOn) lose()
    }

    /** Zeigt [text] kurz an, danach steht dort wieder „Verbunden“. */
    private fun UiState.withSent(text: String): UiState {
        sentJob?.cancel()
        sentJob = viewModelScope.launch {
            delay(1200)
            state = state.copy(sent = CONNECTED)
        }
        return copy(sent = text, sentCount = sentCount + 1)
    }

    private fun remember(tv: Tv) {
        prefs.edit().putString("ip", tv.ip).putString("name", tv.name).putString("model", tv.model)
            .putString("size", tv.size).putString("mac", tv.mac).apply()
    }

    /** Kleine Dateien können riesige Bilder enthalten, deshalb zuerst nur die Maße lesen. */
    private fun decodeIcon(bytes: ByteArray): Bitmap? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        return if (size.outWidth > 2048 || size.outHeight > 2048) null else BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    /** App-Bilder kommen vom Fernseher und bleiben im Cache. */
    private fun loadIcons(tv: Tv) {
        for (app in APPS + INPUTS) {
            viewModelScope.launch {
                if (app.id in state.icons) return@launch
                val file = File(getApplication<Application>().cacheDir, "icon-${app.id}")
                val image = io {
                    val bytes = if (file.exists()) file.readBytes() else roku.icon(tv.ip, app.id)
                    decodeIcon(bytes)?.also { if (!file.exists()) file.writeBytes(bytes) }
                }
                if (image != null) state = state.copy(icons = state.icons + (app.id to image.asImageBitmap()))
            }
        }
    }
}
