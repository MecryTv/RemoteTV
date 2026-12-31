package de.mecrytv.remotetv

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xhdpi")
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val log = mutableListOf<String>()
    private val actions = object : Actions {
        override fun endSplash() { log += "endSplash" }
        override fun search() { log += "search" }
        override fun open(sheet: Sheet?) { log += "open $sheet" }
        override fun connect(tv: Tv) { log += "connect ${tv.ip}" }
        override fun connectAddress(input: String) { log += "address $input" }
        override fun recheck() { log += "recheck" }
        override fun reconnect() { log += "reconnect" }
        override fun press(key: Key, isRepeat: Boolean) { log += if (isRepeat) "repeat ${key.ecp}" else key.ecp }
        override fun launch(app: TvApp) { log += "launch ${app.id}" }
        override fun type(text: String) { log += "type $text" }
        override fun openWifi() { log += "wifi" }
        override fun lookForUpdate() { log += "look" }
        override fun update() { log += "update" }
        override fun confirmUpdate() { log += "confirm" }
    }
    private val tv = Tv("192.168.0.82", "Sharp Roku TV", "50FJ2E", "50", "")
    private val remote = UiState(splash = false, screen = Screen.Remote, tv = tv, app = "YouTube", play = "play", sent = "Verbunden", version = "1.8")
    private var state by mutableStateOf(remote)

    private fun show(s: UiState) {
        state = s
        rule.mainClock.autoAdvance = false
        rule.setContent { App(state, actions) }
        rule.mainClock.advanceTimeBy(1000)
    }

    private fun shot(name: String) {
        val file = File("build/shots/$name.png").apply { parentFile!!.mkdirs() }
        // captureToImage wartet auf die angehaltene Testuhr, deshalb direkt zeichnen (ohne Schlagschatten).
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun click(label: String) {
        rule.onNodeWithContentDescription(label).performClick()
        rule.mainClock.advanceTimeBy(300)
    }

    @Test fun `Bilder aller Ansichten`() {
        show(remote)
        shot("fernbedienung")
        val states = mapOf(
            "suche" to UiState(splash = false),
            "gefunden" to UiState(splash = false, screen = Screen.Found, found = listOf(tv)),
            "leer" to UiState(splash = false, screen = Screen.Empty),
            "gesperrt" to UiState(splash = false, screen = Screen.Blocked, tv = tv),
            "verloren" to remote.copy(isLost = true),
            "verloren-verbinde" to remote.copy(isLost = true, isBusy = true),
            "verloren-wlan" to remote.copy(isLost = true, isAway = true),
            "stockt" to remote.copy(isSlow = true),
            "pausiert" to remote.copy(play = "pause", sent = "Zurückspulen"),
            "aus" to remote.copy(isOn = false),
            "eingaenge" to remote.copy(sheet = Sheet.Inputs, app = "HDMI 2"),
            "text" to remote.copy(sheet = Sheet.Text),
            "geraet" to remote.copy(sheet = Sheet.Device),
            "adresse" to UiState(splash = false, sheet = Sheet.Address, addressError = "Bitte eine Adresse eingeben."),
        )
        for ((name, s) in states) {
            state = s
            rule.mainClock.advanceTimeBy(1000)
            shot(name)
        }
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun `kleines Handy`() {
        show(remote)
        shot("klein")
        state = remote.copy(isLost = true)
        rule.mainClock.advanceTimeBy(1000)
        shot("klein-verloren")
    }

    @Test @Config(qualifiers = "w844dp-h390dp-land-xhdpi") fun `Handy waagerecht`() {
        show(remote)
        shot("quer")
        val keys = Key.entries - Key.Delete
        keys.forEach { click(it.label) }
        APPS.forEach { click("${it.name} starten") }
        click("Eingänge")
        assertEquals(keys.map { it.ecp } + APPS.map { "launch ${it.id}" } + "open Inputs", log)
        for ((name, s) in mapOf(
            "suche" to UiState(splash = false),
            "gefunden" to UiState(splash = false, screen = Screen.Found, found = listOf(tv)),
            "gesperrt" to UiState(splash = false, screen = Screen.Blocked, tv = tv),
            "verloren" to remote.copy(isLost = true),
            "eingaenge" to remote.copy(sheet = Sheet.Inputs),
            "geraet" to remote.copy(sheet = Sheet.Device),
            "text" to remote.copy(sheet = Sheet.Text),
            "adresse" to remote.copy(sheet = Sheet.Address, addressError = "Bitte eine Adresse eingeben."),
        )) {
            state = s
            rule.mainClock.advanceTimeBy(1000)
            shot("quer-$name")
        }
    }

    @Test @Config(qualifiers = "w640dp-h360dp-land-xhdpi") fun `kleines Handy waagerecht`() {
        show(remote)
        shot("quer-klein")
        state = remote.copy(isLost = true)
        rule.mainClock.advanceTimeBy(1000)
        shot("quer-klein-verloren")
    }

    @Test @Config(qualifiers = "w430dp-h932dp-xhdpi") fun `grosses Handy`() { show(remote); shot("gross") }

    @Test fun `grosse Systemschrift`() {
        RuntimeEnvironment.setFontScale(1.3f)
        show(remote)
        shot("grosse-schrift")
    }

    @Test fun `Startanimation laeuft durch`() {
        state = UiState()
        rule.mainClock.autoAdvance = false
        rule.setContent { App(state, actions) }
        for (t in listOf(240, 530, 940)) {
            rule.mainClock.advanceTimeBy(t - (rule.mainClock.currentTime))
            shot("start-$t")
        }
        assertTrue(log.isEmpty())
        rule.mainClock.advanceTimeBy(1000)
        assertEquals(listOf("endSplash"), log)
    }

    @Test fun `jede Taste sendet genau ihren Befehl`() {
        show(remote)
        val keys = Key.entries - Key.Delete
        keys.forEach { click(it.label) }
        assertEquals(keys.map { it.ecp }, log)
        log.clear()
        APPS.forEach { click("${it.name} starten") }
        click("Eingänge")
        click("Text eingeben")
        assertEquals(APPS.map { "launch ${it.id}" } + listOf("open Inputs", "open Text"), log)
    }

    @Test fun `Gedrueckthalten wiederholt`() {
        show(remote)
        val node = rule.onNodeWithContentDescription("Hoch")
        node.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(1000)
        node.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(500)
        assertTrue("$log", log.size in 4..7 && log.first() == "Up" && log.drop(1).all { it == "repeat Up" })
        log.clear()
        click("Hoch")
        assertEquals(listOf("Up"), log)
    }

    @Test fun `Lautstaerke wiederholt nur so schnell, wie der Fernseher mitkommt`() {
        show(remote)
        log.clear()
        val key = rule.onNodeWithContentDescription("Lauter")
        fun hold(ms: Long): Int {
            log.clear()
            key.performTouchInput { down(center) }
            rule.mainClock.advanceTimeBy(ms)
            key.performTouchInput { up() }
            rule.mainClock.advanceTimeBy(500)
            return log.size
        }
        assertEquals(1, hold(400))
        assertTrue("nach 1 s: $log", hold(1100) in 3..4)
    }

    @Test fun `Tasten senden beim Beruehren, Ein-Aus und Apps erst beim Loslassen`() {
        show(remote)
        for ((label, down, up) in listOf(
            Triple("OK", listOf("Select"), listOf("Select")), Triple("Hoch", listOf("Up"), listOf("Up")),
            Triple("Ein/Aus", listOf(), listOf("Power")), Triple("Netflix starten", listOf(), listOf("launch 12")),
        )) {
            log.clear()
            val node = rule.onNodeWithContentDescription(label)
            node.performTouchInput { down(center) }
            assertEquals(label, down, log)
            rule.mainClock.advanceTimeBy(100)
            node.performTouchInput { up() }
            rule.mainClock.advanceTimeBy(200)
            assertEquals(label, up, log)
        }
        // Die Vorlesefunktion löst ohne Berührung aus.
        log.clear()
        rule.onNodeWithContentDescription("OK").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("Select"), log)
    }

    @Test fun `ohne Verbindung gibt es keine Tasten, aber einen Weg zurueck`() {
        show(remote.copy(isLost = true))
        listOf("OK", "Lauter", "Netflix starten").forEach { rule.onNodeWithContentDescription(it).assertDoesNotExist() }
        listOf("Neu verbinden", "Einschalten", "Anderer Fernseher").forEach(::click)
        assertEquals(listOf("reconnect", "Power", "search"), log)
        log.clear()
        state = remote.copy(isLost = true, isAway = true)
        rule.mainClock.advanceTimeBy(1000)
        click("WLAN-Einstellungen öffnen")
        assertEquals(listOf("wifi"), log)
        state = remote.copy(isSlow = true)
        rule.mainClock.advanceTimeBy(1000)
        log.clear()
        click("OK")
        assertEquals(listOf("Select"), log)
    }

    @Test fun `Textfeld zeigt den letzten Text und Lostippen ersetzt ihn`() {
        show(remote.copy(sheet = Sheet.Text, typed = "Frozen"))
        shot("text-gefuellt")
        rule.onNode(hasSetTextAction()).assertTextEquals("Frozen")
        state = state.copy(typed = "Froze")
        rule.mainClock.advanceTimeBy(200)
        rule.onNode(hasSetTextAction()).assertTextEquals("Froze")
        state = remote
        rule.mainClock.advanceTimeBy(1000)
        state = remote.copy(sheet = Sheet.Text, typed = "Frozen")
        rule.mainClock.advanceTimeBy(1000)
        rule.onNode(hasSetTextAction()).performTextInput("Ashoka")
        rule.mainClock.advanceTimeBy(200)
        click("Senden")
        assertEquals(listOf("type Ashoka"), log)
    }

    @Test fun `Eingaenge Text und Adresse`() {
        show(remote.copy(sheet = Sheet.Inputs))
        INPUTS.forEach { click("${it.name} wählen") }
        assertEquals(INPUTS.map { "launch ${it.id}" }, log)
        log.clear()
        state = remote.copy(sheet = Sheet.Text)
        rule.mainClock.advanceTimeBy(1000)
        rule.onNode(hasSetTextAction()).performTextInput("Tatort")
        rule.mainClock.advanceTimeBy(100)
        click("Senden")
        assertEquals(listOf("type Tatort"), log)
    }

    private val release = Release("1.9", listOf("Updates kommen jetzt direkt in der App", "Am Handy und auf dem Raspi läuft dieselbe Version"), 1_342_259, "")

    private fun updates(prefix: String) {
        show(remote.copy(sheet = Sheet.Update, release = release))
        shot("$prefix-info")
        click("Jetzt aktualisieren")
        click("Später")
        for ((step, button) in mapOf(UpdateStep.Load to null, UpdateStep.Install to null, UpdateStep.Confirm to "Weiter", UpdateStep.Done to "Fertig", UpdateStep.Failed to "Nochmal versuchen")) {
            state = state.copy(updateStep = step, loaded = 67)
            rule.mainClock.advanceTimeBy(700)
            shot("$prefix-$step")
            if (button != null) click(button)
        }
        state = remote.copy(sheet = Sheet.Device, updateNote = "Aktuell, eben geprüft")
        rule.mainClock.advanceTimeBy(1000)
        shot("$prefix-geraet")
        click("Nach Update suchen")
        assertEquals(listOf("update", "open null", "confirm", "open null", "update", "look"), log)
    }

    @Test fun `Update hochkant`() = updates("update")

    @Test @Config(qualifiers = "w844dp-h390dp-land-xhdpi") fun `Update waagerecht`() = updates("update-quer")

    @Test @Config(qualifiers = "w640dp-h360dp-land-xhdpi") fun `Update auf kleinem Handy waagerecht`() = updates("update-klein")
}
