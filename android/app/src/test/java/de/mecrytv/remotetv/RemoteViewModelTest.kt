package de.mecrytv.remotetv

import android.app.Application
import android.content.Context
import kotlinx.coroutines.withTimeoutOrNull
import java.security.MessageDigest
import android.content.pm.PackageInstaller
import android.content.Intent
import android.os.Looper
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Spielt einen Fernseher auf 127.0.0.1:8060 und prüft die Verbindungslogik. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RemoteViewModelTest {
    private val posts = CopyOnWriteArrayList<String>()
    @Volatile private var mode = "enabled"
    @Volatile private var play = "play"
    @Volatile private var running = "<app id=\"12\" type=\"appl\">Netflix</app>"
    @Volatile private var lag = 0L
    private val github = ConcurrentHashMap<String, ByteArray>()
    private var server: HttpServer? = null
    private val app: Application get() = RuntimeEnvironment.getApplication()

    private fun startTv() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 8060), 0).apply {
            createContext("/") { x ->
                val path = x.requestURI.rawPath
                if (path == "/query/device-info") Thread.sleep(lag)
                val isAllowed = x.requestMethod == "GET" || mode == "enabled"
                if (x.requestMethod == "POST" && isAllowed) posts += path
                val body = if ("/releases/" in path) github[path.substringAfter("/releases/")] ?: ByteArray(0) else when (path) {
                    "/query/device-info" -> "<vendor-name>SHARP</vendor-name><power-mode>PowerOn</power-mode><ecp-setting-mode>$mode</ecp-setting-mode>"
                    "/query/active-app" -> "<active-app>$running</active-app>"
                    "/query/media-player" -> "<player state=\"$play\" error=\"false\"></player>"
                    else -> ""
                }.toByteArray()
                x.sendResponseHeaders(if (isAllowed) 200 else 403, if (body.isEmpty()) -1 else body.size.toLong())
                if (body.isNotEmpty()) x.responseBody.write(body)
                x.close()
            }
            start()
        }
    }

    /** Der nachgestellte Fernseher spielt auch GitHub, ohne [release] gibt es dort nichts. */
    private fun newModel() = RemoteViewModel(app, Updater("http://127.0.0.1:8060", "http://127.0.0.1:8060"))

    private fun stopTv() { server?.stop(0); server = null }

    @Before fun setUp() {
        app.getSharedPreferences("tv", Context.MODE_PRIVATE).edit().putString("ip", "127.0.0.1").putString("name", "Sharp Roku TV").commit()
        startTv()
    }

    @After fun tearDown() = stopTv()

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = System.nanoTime() + 12_000_000_000
        while (!check()) {
            assertTrue("Zeit abgelaufen: $what", System.nanoTime() < end)
            Thread.sleep(20)
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
        }
    }

    @Test fun `verbindet sich beim Start mit dem letzten Fernseher und sendet Text in Reihenfolge`() {
        val vm = newModel()
        waitFor("verbunden") { vm.state.app == "Netflix" }
        assertEquals(Screen.Remote, vm.state.screen)
        vm.type("Tatort 1")
        vm.press(Key.Ok)
        waitFor("gesendet") { posts.size == 9 }
        assertEquals("Tatort%201".let { listOf("T", "a", "t", "o", "r", "t", "%20", "1") }.map { "/keypress/Lit_$it" } + "/keypress/Select", posts.toList())
    }

    @Test fun `neuer Text ersetzt den alten, auch nach einem Neustart, aber nicht in einer anderen App`() {
        var vm = newModel()
        waitFor("verbunden") { vm.state.app == "Netflix" }
        fun typed(text: String, count: Int): String {
            posts.clear()
            vm.type(text)
            waitFor("$text gesendet") { posts.size >= count }
            return posts.joinToString("") { it.removePrefix("/keypress/").removePrefix("Lit_").replace("Backspace", "<") }
        }
        assertEquals("abc", typed("abc", 3))
        assertEquals("<<<de", typed("de", 5))
        vm.press(Key.Delete)
        waitFor("gelöscht") { posts.size == 6 }
        assertEquals("d", vm.state.typed)
        vm = newModel()
        waitFor("neu verbunden") { vm.state.app == "Netflix" }
        assertEquals("d", vm.state.typed)
        assertEquals("<xy", typed("xy", 3))
        running = "<app>Roku</app>"
        vm.reconnect()
        waitFor("Startseite") { vm.state.app != "Netflix" }
        running = "<app id=\"12\" type=\"appl\">Netflix</app>"
        vm.reconnect()
        waitFor("wieder Netflix") { vm.state.app == "Netflix" }
        assertEquals("z", typed("z", 1))
        assertEquals("<", typed("", 1))
    }

    @Test fun `gesperrte Steuerung zeigt die Anleitung, danach geht es weiter`() {
        mode = "limited"
        val vm = newModel()
        waitFor("gesperrt") { vm.state.screen == Screen.Blocked }
        vm.recheck()
        waitFor("geprüft") { !vm.state.isBusy }
        assertEquals(Screen.Blocked, vm.state.screen)
        mode = "enabled"
        vm.recheck()
        waitFor("frei") { vm.state.screen == Screen.Remote }
    }

    @Test fun `Abbruch wird erkannt und Neu verbinden hilft`() {
        val vm = newModel()
        waitFor("verbunden") { vm.state.app == "Netflix" }
        stopTv()
        vm.press(Key.Home)
        waitFor("verloren") { vm.state.isLost }
        startTv()
        vm.reconnect()
        waitFor("wieder da") { !vm.state.isLost }
        vm.press(Key.Home)
        waitFor("Taste") { posts.contains("/keypress/Home") }
    }

    @Test fun `kurzer Aussetzer zeigt nur einen Hinweis, ein langer die Unterbrechung, danach geht es von selbst weiter`() {
        val vm = newModel()
        waitFor("verbunden") { vm.state.app == "Netflix" }
        val watch = CoroutineScope(Dispatchers.Main).launch { vm.watch() }
        lag = 2000
        waitFor("stockt") { vm.state.isSlow }
        assertEquals(false, vm.state.isLost)
        lag = 0
        waitFor("wieder flüssig") { !vm.state.isSlow }
        assertEquals(false, vm.state.isLost)
        stopTv()
        waitFor("verloren") { vm.state.isLost }
        assertEquals(false, vm.state.isAway)
        startTv()
        waitFor("von selbst zurück") { !vm.state.isLost && !vm.state.isSlow }
        watch.cancel()
    }

    @Test fun `im fremden Netz liegt es am Handy`() {
        // 192.0.2.0/24 ist für Beispiele reserviert, dort ist nie ein Gerät.
        app.getSharedPreferences("tv", Context.MODE_PRIVATE).edit().putString("ip", "192.0.2.1").putString("mac", "02:00:00:00:00:01").commit()
        val vm = newModel()
        waitFor("verloren") { vm.state.isLost }
        assertTrue(vm.state.isAway)
    }

    @Test fun `Wiedergabe wird live angezeigt`() {
        val vm = newModel()
        waitFor("verbunden") { vm.state.play == "play" }
        val watch = CoroutineScope(Dispatchers.Main).launch { vm.watch() }
        play = "pause"
        waitFor("am Fernseher angehalten") { vm.state.play == "pause" }
        vm.press(Key.Play)
        assertEquals("play" to "Weiter", vm.state.play to vm.state.sent)
        play = "play"
        waitFor("Anzeige zurück") { vm.state.sent == CONNECTED }
        waitFor("Taste") { posts.contains("/keypress/Play") }
        assertEquals("play", vm.state.play)
        play = "close"
        waitFor("beendet") { vm.state.play == "close" }
        watch.cancel()
    }

    @Test fun `jeder Klick auf die Lautstaerke ist ein ganzer Schritt, Halten staut nichts an`() {
        val vm = newModel()
        waitFor("verbunden") { vm.state.app == "Netflix" }
        repeat(5) { vm.press(Key.VolumeUp, isRepeat = true) }
        repeat(3) { vm.press(Key.VolumeDown) }
        vm.press(Key.Ok)
        waitFor("alles gesendet") { posts.contains("/keypress/Select") }
        assertEquals(1, posts.count { it == "/keypress/VolumeUp" })
        assertEquals(6, posts.count { it == "/keypress/VolumeDown" })
    }

    @Test fun `ausschalten und wieder einschalten`() {
        val vm = newModel()
        waitFor("verbunden") { vm.state.app == "Netflix" }
        vm.press(Key.Power)
        assertEquals(false, vm.state.isOn)
        waitFor("aus") { posts.contains("/keypress/Power") }
        vm.press(Key.Power)
        waitFor("an") { posts.contains("/keypress/PowerOn") && !vm.state.isBusy }
        assertTrue(vm.state.isOn && !vm.state.isLost)
    }

    @Test fun `ausgeschalteter Fernseher bleibt bekannt und eine App weckt ihn`() {
        app.getSharedPreferences("tv", Context.MODE_PRIVATE).edit().putString("mac", "02:00:00:00:00:01").commit()
        stopTv()
        val vm = newModel()
        waitFor("aus") { !vm.state.isOn && !vm.state.isBusy }
        assertEquals(false, vm.state.isLost)
        vm.search()
        waitFor("gelistet") { vm.state.screen == Screen.Found }
        assertEquals(vm.state.found.last(), vm.state.asleep)
        vm.connect(vm.state.found.last())
        waitFor("Fernbedienung") { vm.state.screen == Screen.Remote }
        startTv()
        vm.launch(APPS[1])
        waitFor("gestartet") { posts.contains("/launch/12") }
        assertEquals("/keypress/PowerOn", posts.first())
        assertTrue(vm.state.isOn && !vm.state.isLost)
    }

    @Test fun `falsche Adresse wird am Feld gemeldet`() {
        val vm = newModel()
        for (bad in listOf("", "8.8.8.8", "abc")) {
            vm.connectAddress(bad)
            assertTrue(bad, vm.state.addressError.isNotEmpty())
        }
    }

    private val apk = ByteArray(100_000) { (it % 251).toByte() }

    private fun publish(version: String, sha256: String = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }) {
        github["latest"] = releaseJson(version, apk.size, sha256).toByteArray()
        github["download/v$version/Remote-TV-$version.apk"] = apk
    }

    private fun result(status: Int, confirm: Intent? = null) =
        UpdateReceiver().onReceive(app, Intent().putExtra(PackageInstaller.EXTRA_STATUS, status).putExtra(Intent.EXTRA_INTENT, confirm))

    private fun started(vm: RemoteViewModel): RemoteViewModel {
        vm.endSplash()
        waitFor("verbunden") { vm.state.app == "Netflix" }
        CoroutineScope(Dispatchers.Main).launch { withTimeoutOrNull(100) { vm.watch() } }
        waitFor("GitHub gefragt") { vm.state.release != null }
        return vm
    }

    @Test fun `neue Version meldet sich beim Oeffnen, nach Spaeter erst wieder am naechsten Tag`() {
        publish("99.1")
        var vm = started(newModel())
        waitFor("Blatt") { vm.state.sheet == Sheet.Update }
        assertEquals(UpdateStep.Offer, vm.state.updateStep)
        vm.open(null)
        vm = started(newModel())
        assertEquals(null, vm.state.sheet)
        vm.open(Sheet.Device)
        vm.lookForUpdate()
        waitFor("von Hand gefunden") { vm.state.sheet == Sheet.Update }
        app.getSharedPreferences("tv", Context.MODE_PRIVATE).edit().putString("later", "99.1 2020-01-01").commit()
        vm = started(newModel())
        waitFor("Blatt am nächsten Tag") { vm.state.sheet == Sheet.Update }
    }

    @Test fun `ohne neue Version bleibt es still`() {
        publish("1.0")
        val vm = started(newModel())
        assertEquals(null, vm.state.sheet)
        vm.open(Sheet.Device)
        vm.lookForUpdate()
        waitFor("aktuell") { vm.state.updateNote == "Aktuell, eben geprüft" }
        github.clear()
        vm.lookForUpdate()
        waitFor("kein GitHub") { vm.state.updateNote == "GitHub ist nicht erreichbar" }
    }

    @Test fun `Update laedt, laesst bestaetigen und meldet sich danach`() {
        publish("99.1")
        val vm = started(newModel())
        vm.update()
        // Der nachgestellte Installer nimmt die Datei an und meldet sofort ein leeres Ergebnis.
        waitFor("übergeben") { vm.state.updateStep == UpdateStep.Failed }
        assertEquals(100, vm.state.loaded)
        assertEquals("99.1", app.getSharedPreferences("tv", Context.MODE_PRIVATE).getString("updating", ""))
        result(PackageInstaller.STATUS_PENDING_USER_ACTION, Intent("bestaetigen"))
        waitFor("Nachfrage") { vm.state.updateStep == UpdateStep.Confirm }
        vm.confirmUpdate()
        assertEquals("bestaetigen", shadowOf(app).nextStartedActivity.action)
        result(PackageInstaller.STATUS_FAILURE_ABORTED)
        waitFor("abgebrochen") { vm.state.updateStep == UpdateStep.Offer }
        result(PackageInstaller.STATUS_FAILURE_CONFLICT)
        waitFor("abgelehnt") { vm.state.updateStep == UpdateStep.Failed }
        // So startet die neue Version nach dem Einspielen.
        app.getSharedPreferences("tv", Context.MODE_PRIVATE).edit().putString("updating", vm.state.version).commit()
        val next = started(newModel())
        assertEquals(Sheet.Update to UpdateStep.Done, next.state.sheet to next.state.updateStep)
        next.open(null)
        assertEquals(null, started(newModel()).state.sheet.takeIf { it != Sheet.Update })
    }

    @Test fun `beschaedigte Datei wird nicht eingespielt`() {
        publish("99.1", "0".repeat(64))
        val vm = started(newModel())
        vm.update()
        waitFor("fehlgeschlagen") { vm.state.updateStep == UpdateStep.Failed }
        assertEquals("", app.getSharedPreferences("tv", Context.MODE_PRIVATE).getString("updating", ""))
    }
}
