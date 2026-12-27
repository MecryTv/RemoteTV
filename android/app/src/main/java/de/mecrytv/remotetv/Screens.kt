package de.mecrytv.remotetv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min

@Composable
fun App(state: UiState, actions: Actions) {
    BackHandler(state.sheet != null) { actions.open(null) }
    Box(Modifier.fillMaxSize().background(Ground)) {
        val level = when {
            state.splash -> .9f
            state.screen != Screen.Remote -> .55f
            state.isLost || !state.isOn -> .35f
            else -> .9f
        }
        LightBands(level, state.sentCount)
        if (state.splash) {
            Splash(actions::endSplash)
            return@Box
        }
        Crossfade(state.screen, animationSpec = tween(150), label = "Ansicht") { screen ->
            when (screen) {
                Screen.Remote -> Remote(state, actions)
                Screen.Search -> SearchScreen(actions)
                Screen.Found -> FoundScreen(state, actions)
                Screen.Empty -> EmptyScreen(actions)
                Screen.Blocked -> BlockedScreen(state, actions)
            }
        }
        Sheets(state, actions)
    }
}

/* ---------- Fernbedienung ---------- */

@Composable
private fun Remote(state: UiState, actions: Actions) = BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
    val side = if (maxWidth <= 375.dp) 18.dp else 22.dp
    val ring = min(maxWidth * .66f, maxHeight * .31f).coerceIn(200.dp, 264.dp)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(side, 10.dp),
        Arrangement.SpaceBetween,
    ) {
        Header(state, actions)
        Spacer(Modifier.height(10.dp))
        Box {
            val isDim = !state.isOn || state.isLost
            Column(Modifier.alpha(if (state.isLost) 0f else if (isDim) .45f else 1f), Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    APPS.take(3).forEach { AppTile(it, state, actions, Modifier.weight(1f)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    APPS.drop(3).forEach { AppTile(it, state, actions, Modifier.weight(1f)) }
                    val isActive = state.isOn && INPUTS.any { it.name == state.app }
                    MetalKey(
                        "Eingänge", { actions.open(Sheet.Inputs) }, Modifier.weight(1f).aspectRatio(4 / 3f),
                        RoundedCornerShape(14.dp), if (isActive) Accent else KeyFg, isEnabled = !state.isLost,
                    ) { tint ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Glyph(Icon.Hdmi, tint, size = 26.dp, stroke = 1.5f)
                            Label("Eingänge", size = 13, weight = 600, color = tint)
                        }
                    }
                }
            }
            if (state.isLost) LostCard(state, actions, Modifier.matchParentSize())
        }
        Spacer(Modifier.height(10.dp))
        Controls(ring, !state.isLost, actions)
    }
}

private fun playLabel(play: String) = when (play) {
    "play" -> "läuft"
    "pause" -> "pausiert"
    "buffer", "startup" -> "lädt"
    else -> "geöffnet"
}

@Composable
private fun Header(state: UiState, actions: Actions) = Row(
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    val shape = RoundedCornerShape(22.dp)
    val title = when {
        state.isLost -> "Keine Verbindung"
        !state.isOn -> "Fernseher aus"
        else -> state.app ?: "Startseite"
    }
    Tappable("$title. Fernseher wechseln oder neu suchen", { actions.open(Sheet.Device) }, Modifier.weight(1f)) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = 80.dp).background(Color(0xFF050408), shape)
                .border(1.dp, Brush.verticalGradient(listOf(Color.Black, Color.White.copy(alpha = .1f))), shape)
                .padding(18.dp, 13.dp, 16.dp, 12.dp),
            Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(6.dp).background(if (state.isLost || !state.isOn) Color(0xFF4A4853) else Accent, CircleShape))
                Label(state.tv?.name.orEmpty().uppercase(), Modifier.weight(1f), 11, 700, Muted, .12f, maxLines = 1)
                Label(if (state.isLost) "" else state.sent.uppercase(), Modifier.semantics { if (state.sent != CONNECTED) liveRegion = LiveRegionMode.Polite }, 11, 700, Accent, .08f, maxLines = 1)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Label(title, Modifier.weight(1f, fill = false), 23, 700, if (state.isOn || state.isLost) Fg else Muted, -.01f, maxLines = 1)
                    if (state.isOn && !state.isLost && state.app != null) Label(playLabel(state.play), size = 13, color = Muted)
                }
                Glyph(Icon.Chevron, Muted, size = 18.dp, turn = 90f)
            }
        }
    }
    MetalKey("Ein/Aus", { actions.press(Key.Power) }, Modifier.size(64.dp), tint = PowerRed, pressedTint = PowerRed, isEnabled = !state.isBusy) {
        if (state.isBusy) Spinner() else Glyph(Icon.Power, it, size = 24.dp)
    }
}

@Composable
private fun AppTile(app: TvApp, state: UiState, actions: Actions, modifier: Modifier) {
    val isActive = state.isOn && state.app == app.name
    Tappable("${app.name} starten", { actions.launch(app) }, modifier.semantics { selected = isActive }, !state.isLost) { isPressed ->
        val shape = RoundedCornerShape(14.dp)
        Box(
            Modifier.fillMaxWidth().aspectRatio(4 / 3f)
                .graphicsLayer { val s = if (isPressed) .96f else 1f; scaleX = s; scaleY = s }
                .shadow(8.dp, shape).background(Color(0xFF1A1A1D), shape).clip(shape)
                .border(if (isActive) 2.5.dp else 1.dp, if (isActive) Accent else Color.White.copy(alpha = .1f), shape),
            Alignment.Center,
        ) {
            TvImage(app, state.icons[app.id], if (isActive) 1f else .84f) { Label(app.name, size = 14, weight = 700, align = TextAlign.Center) }
        }
    }
}

/** Bild vom Fernseher, etwas gedimmt, damit helle Kacheln im Dunkeln nicht blenden. */
@Composable
private fun TvImage(app: TvApp, image: ImageBitmap?, light: Float, fallback: @Composable () -> Unit) {
    if (image == null) fallback() else Image(
        image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
        colorFilter = ColorFilter.lighting(Color(light, light, light), Color.Black),
    )
}

@Composable
private fun LostCard(state: UiState, actions: Actions, modifier: Modifier) = Column(
    modifier.background(CardBg, RoundedCornerShape(20.dp)).border(1.dp, Color.White.copy(alpha = .08f), RoundedCornerShape(20.dp))
        .padding(16.dp).semantics { liveRegion = LiveRegionMode.Assertive },
    Arrangement.SpaceBetween,
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Label("Verbindung verloren", size = 18, weight = 700)
        Label("Der Fernseher antwortet nicht. Ist er noch an und im WLAN?", size = 14, color = Muted)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionButton(if (state.isBusy) "Verbinde …" else "Neu verbinden", actions::reconnect, Modifier.weight(1.2f), isEnabled = !state.isBusy)
        ActionButton("Neu suchen", actions::search, Modifier.weight(1f), isPrimary = false)
    }
}

@Composable
private fun Controls(ring: Dp, isEnabled: Boolean, actions: Actions) {
    @Composable
    fun Round(key: Key, icon: Icon, modifier: Modifier) =
        MetalKey(key.label, { actions.press(key) }, modifier.size(56.dp), isEnabled = isEnabled, isInstant = true) { Glyph(icon, it) }

    Column(Modifier.alpha(if (isEnabled) 1f else .32f), Arrangement.spacedBy(18.dp)) {
        Box(Modifier.fillMaxWidth().height(ring)) {
            Dpad(ring, isEnabled, actions, Modifier.align(Alignment.Center))
            Round(Key.Back, Icon.Back, Modifier.align(Alignment.TopStart))
            Round(Key.Home, Icon.Home, Modifier.align(Alignment.TopEnd))
            Round(Key.Options, Icon.Star, Modifier.align(Alignment.BottomStart))
            MetalKey("Text eingeben", { actions.open(Sheet.Text) }, Modifier.align(Alignment.BottomEnd).size(56.dp), isEnabled = isEnabled) {
                Glyph(Icon.Keyboard, it)
            }
        }
        VolumeBar(isEnabled, actions)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(Triple(Key.Rewind, Icon.Rewind, 1f), Triple(Key.Play, Icon.Play, 1.5f), Triple(Key.Forward, Icon.Forward, 1f)).forEach { (key, icon, share) ->
                MetalKey(key.label, { actions.press(key) }, Modifier.weight(share).height(58.dp), isEnabled = isEnabled, isInstant = true) { Glyph(icon, it) }
            }
        }
    }
}

@Composable
private fun Dpad(size: Dp, isEnabled: Boolean, actions: Actions, modifier: Modifier) = Box(
    modifier.size(size).shadow(16.dp, CircleShape)
        .background(
            Brush.sweepGradient(
                0f to Color(0xFF2B2A33), .22f to Color(0xFF1B1A20), .48f to Color(0xFF2E2D36), .72f to Color(0xFF1A191E), 1f to Color(0xFF2B2A33),
            ),
            CircleShape,
        )
        .border(1.dp, KeyEdge, CircleShape).clip(CircleShape),
) {
    @Composable
    fun Direction(key: Key, turn: Float, align: Alignment, modifier: Modifier) =
        Tappable(key.label, { actions.press(key) }, modifier.align(align), isEnabled, { actions.press(key, isRepeat = true) }) { isPressed ->
            if (isPressed) Canvas(Modifier.fillMaxSize()) {
                drawCircle(Brush.radialGradient(listOf(Accent.copy(alpha = .22f), Color.Transparent), radius = this.size.minDimension * .8f), this.size.minDimension * .8f)
            }
            Glyph(Icon.Chevron, if (isPressed) Accent else KeyFg, size = 28.dp, stroke = 2.3f, turn = turn)
        }

    val long = size * .56f
    val short = size * .31f
    Direction(Key.Up, 0f, Alignment.TopCenter, Modifier.size(long, short))
    Direction(Key.Down, 180f, Alignment.BottomCenter, Modifier.size(long, short))
    Direction(Key.Left, -90f, Alignment.CenterStart, Modifier.size(short, long))
    Direction(Key.Right, 90f, Alignment.CenterEnd, Modifier.size(short, long))
    Tappable("OK", { actions.press(Key.Ok) }, Modifier.align(Alignment.Center).size(size * .41f), isEnabled, isInstant = true) { isPressed ->
        Box(
            Modifier.fillMaxSize().background(Color(0xFF0B0A0F), CircleShape).padding(5.dp)
                .graphicsLayer { val s = if (isPressed) .96f else 1f; scaleX = s; scaleY = s }
                .background(Brush.verticalGradient(if (isPressed) listOf(Color(0xFFA36BFF), Violet) else listOf(Color(0xFF8B45FF), Color(0xFF6A1FE6))), CircleShape)
                .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = .3f), Color.Transparent)), CircleShape),
            Alignment.Center,
        ) { Label("OK", size = 18, weight = 800, color = Color.White, spacing = .08f) }
    }
}

@Composable
private fun VolumeBar(isEnabled: Boolean, actions: Actions) = Row(
    Modifier.fillMaxWidth().height(62.dp).shadow(9.dp, CircleShape).background(KeyBrush, CircleShape).border(1.dp, KeyEdge, CircleShape).clip(CircleShape),
) {
    @Composable
    fun Part(key: Key, modifier: Modifier, canRepeat: Boolean, content: @Composable (Color) -> Unit) = Tappable(
        key.label, { actions.press(key) }, modifier.fillMaxHeight(), isEnabled, if (canRepeat) ({ actions.press(key, isRepeat = true) }) else null, isInstant = true,
        // Der Fernseher braucht 250 ms je Tastendruck. Schneller gesendete stauen sich dort und laufen nach dem Loslassen weiter.
        repeatAfter = 500, repeatEvery = 250,
    ) { isPressed ->
        Row(
            Modifier.fillMaxSize().background(if (isPressed) Color.Black.copy(alpha = .3f) else Color.Transparent),
            Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
        ) { content(if (isPressed) Accent else KeyFg) }
    }

    @Composable
    fun Divider() = Box(Modifier.width(1.dp).fillMaxHeight().background(Color.Black.copy(alpha = .55f)))

    Part(Key.VolumeDown, Modifier.weight(1f), true) { Glyph(Icon.Minus, it); Label("Leiser", size = 14, weight = 600, color = it) }
    Divider()
    Part(Key.Mute, Modifier.width(76.dp), false) { Glyph(Icon.Mute, it) }
    Divider()
    Part(Key.VolumeUp, Modifier.weight(1f), true) { Label("Lauter", size = 14, weight = 600, color = it); Glyph(Icon.Plus, it) }
}

/* ---------- Suchen und verbinden ---------- */

/** Inhalt oben (scrollt bei Bedarf), Knöpfe unten. */
@Composable
private fun SetupFrame(buttons: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(22.dp, 12.dp)) {
        BoxWithConstraints(Modifier.weight(1f)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = min(maxHeight * .08f, 64.dp)), content = content)
        }
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = buttons)
    }

@Composable
private fun Title(text: String, lead: String, isCentered: Boolean = false) {
    val align = if (isCentered) TextAlign.Center else TextAlign.Start
    Label(text, Modifier.semantics { heading() }, 25, 700, spacing = -.015f, align = align)
    Spacer(Modifier.height(8.dp))
    Label(lead, color = Muted, align = align)
}

@Composable
private fun AddressButton(actions: Actions) = ActionButton("Adresse von Hand eingeben", { actions.open(Sheet.Address) }, isPrimary = false)

@Composable
private fun SearchScreen(actions: Actions) = Column(Modifier.fillMaxSize().safeDrawingPadding().padding(22.dp, 12.dp)) {
    Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.Center, Alignment.CenterHorizontally) {
        val wave by rememberInfiniteTransition(label = "Suche").animateFloat(
            0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "Welle",
        )
        Box(Modifier.size(220.dp), Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                repeat(3) { i ->
                    val p = (wave + i / 3f) % 1f
                    drawCircle(Accent, size.width / 2 * (.38f + .62f * p), alpha = .9f * (1 - p), style = Stroke(2.dp.toPx()))
                }
            }
            Disc(Icon.Tv)
        }
        Spacer(Modifier.height(28.dp))
        Title("Suche Fernseher …", "Handy und Fernseher müssen\nim selben WLAN sein.", isCentered = true)
    }
    AddressButton(actions)
}

@Composable
private fun FoundScreen(state: UiState, actions: Actions) = SetupFrame({
    ActionButton("Erneut suchen", actions::search, isPrimary = false, icon = Icon.Redo)
    AddressButton(actions)
}) {
    Title(
        "${state.found.size} Fernseher gefunden",
        if (state.found.size == 1) "Tippe ihn an, um zu verbinden." else "Tippe den an, den du steuern willst.",
    )
    Spacer(Modifier.height(22.dp))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        state.found.forEach { tv ->
            val link = if (tv.ip == state.tv?.ip) state.link else Link.Idle
            Tappable("${tv.name} verbinden", { actions.connect(tv) }, isEnabled = state.link == Link.Idle) { TvCard(tv, link, isAsleep = tv == state.asleep) }
        }
    }
}

@Composable
private fun TvCard(tv: Tv, link: Link, status: String? = null, isAsleep: Boolean = false) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().background(KeyBrush, shape)
            .border(if (link == Link.Connected) 2.dp else 1.dp, if (link == Link.Connected) SolidColor(Accent) else KeyEdge, shape).padding(14.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp).background(Color(0xFF08070B), RoundedCornerShape(16.dp)), Alignment.Center) { Glyph(Icon.Tv, Accent, size = 28.dp, stroke = 1.6f) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Label(tv.name, size = 17, weight = 700)
            Label(
                when (link) {
                    Link.Idle -> if (isAsleep) "Ausgeschaltet" else listOf(tv.model, tv.size.takeIf(String::isNotBlank)?.plus(" Zoll").orEmpty()).filter(String::isNotBlank).joinToString(" · ")
                    Link.Connecting -> "Verbinde …"
                    Link.Connected -> "Verbunden"
                },
                size = 14, color = Muted,
            )
            Label(tv.ip, size = 14, color = Muted)
        }
        when {
            status != null -> Label(status, size = 13, weight = 700, color = Accent)
            link == Link.Idle -> Glyph(Icon.Chevron, Muted, turn = 90f)
            link == Link.Connecting -> Spinner()
            else -> Glyph(Icon.Check, Accent, size = 26.dp, stroke = 2.4f)
        }
    }
}

@Composable
private fun ListCard(rows: List<@Composable () -> Unit>) = Column(
    Modifier.fillMaxWidth().background(CardBg, RoundedCornerShape(22.dp)).border(1.dp, Color.White.copy(alpha = .07f), RoundedCornerShape(22.dp)).padding(16.dp, 6.dp),
) {
    rows.forEachIndexed { i, row ->
        if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = .06f)))
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { row() }
    }
}

@Composable
private fun EmptyScreen(actions: Actions) = SetupFrame({
    ActionButton("Erneut suchen", actions::search, icon = Icon.Redo)
    AddressButton(actions)
}) {
    Disc(Icon.TvOff)
    Spacer(Modifier.height(22.dp))
    Title("Kein Fernseher gefunden", "Meist liegt es an einem dieser Punkte:")
    Spacer(Modifier.height(20.dp))
    ListCard(
        listOf("Ist der Fernseher eingeschaltet?", "Sind Handy und Fernseher im selben WLAN?", "Kein Gast-WLAN? Dort sehen sich Geräte oft nicht.").map {
            { Glyph(Icon.Check, Accent); Label(it) }
        },
    )
}

@Composable
private fun BlockedScreen(state: UiState, actions: Actions) = SetupFrame({
    ActionButton(if (state.isBusy) "Prüfe …" else "Nochmal prüfen", actions::recheck, isEnabled = !state.isBusy)
    ActionButton("Anderen Fernseher suchen", actions::search, isPrimary = false)
}) {
    Title("Der Fernseher lässt die Steuerung noch nicht zu", "${state.tv?.name.orEmpty()} ist gefunden. Stell das einmal um:")
    Spacer(Modifier.height(20.dp))
    Label("AM FERNSEHER, MIT SEINER FERNBEDIENUNG", size = 11, weight = 700, color = Color(0xFFC3A1FF), spacing = .12f)
    Spacer(Modifier.height(8.dp))
    val steps = listOf("Home-Taste drücken", "Einstellungen", "System", "Erweiterte Systemeinstellungen", "Steuerung durch mobile Apps", "Netzwerkzugriff auf „Aktiviert“")
    ListCard(
        steps.mapIndexed { i, step ->
            {
                Box(Modifier.size(24.dp).background(Color(0xFF4B2A8F), CircleShape), Alignment.Center) { Label("${i + 1}", size = 12, weight = 800, color = Color.White) }
                Label(step, weight = if (i == steps.lastIndex) 700 else 500)
            }
        },
    )
}

/* ---------- Panels ---------- */

@Composable
private fun Sheets(state: UiState, actions: Actions) {
    // Beim Schließen bleibt der letzte Inhalt stehen, bis das Panel unten verschwunden ist.
    var last by remember { mutableStateOf(state.sheet) }
    if (state.sheet != null) last = state.sheet
    AnimatedVisibility(state.sheet != null, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = .68f))
                .clickable(null, null, onClickLabel = "Schließen") { actions.open(null) },
        )
    }
    Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
        AnimatedVisibility(
            state.sheet != null, enter = slideInVertically(tween(200)) { it }, exit = slideOutVertically(tween(150)) { it },
        ) {
            when (last) {
                Sheet.Text -> TextSheet(actions)
                Sheet.Inputs -> InputsSheet(state, actions)
                Sheet.Device -> DeviceSheet(state, actions)
                Sheet.Address -> AddressSheet(state, actions)
                null -> Unit
            }
        }
    }
}

@Composable
private fun SheetFrame(title: String, actions: Actions, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
    Column(
        Modifier.fillMaxWidth().background(Color(0xFF1B1A21), shape).border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = .1f), Color.Transparent)), shape)
            .clickable(null, null) {}
            .imePadding().navigationBarsPadding().padding(22.dp, 12.dp),
    ) {
        Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp).background(Color.White.copy(alpha = .2f), CircleShape))
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(title, Modifier.weight(1f).semantics { heading() }, 19, 700)
            Tappable("Schließen", { actions.open(null) }, Modifier.size(48.dp)) { Glyph(Icon.Close, Muted) }
        }
        content()
    }
}

@Composable
private fun Field(
    value: String, onChange: (String) -> Unit, hint: String, label: String, keyboard: KeyboardOptions, onDone: () -> Unit, modifier: Modifier = Modifier, errorText: String = "",
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val shape = RoundedCornerShape(18.dp)
    BasicTextField(
        value, onChange, modifier.focusRequester(focus).semantics { contentDescription = label; if (errorText.isNotEmpty()) error(errorText) },
        textStyle = labelStyle(17, 600, Fg), singleLine = true, cursorBrush = SolidColor(Accent),
        keyboardOptions = keyboard, keyboardActions = KeyboardActions { onDone() },
    ) { field ->
        Box(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).background(Color(0xFF08070B), shape)
                .border(if (errorText.isEmpty()) 1.dp else 2.dp, if (errorText.isEmpty()) Color.White.copy(alpha = .12f) else Color(0xFFFF8A93), shape).padding(horizontal = 18.dp),
            Alignment.CenterStart,
        ) {
            if (value.isEmpty()) Label(hint, size = 17, color = Muted)
            field()
        }
    }
}

@Composable
private fun TextSheet(actions: Actions) = SheetFrame("Text eingeben", actions) {
    var text by rememberSaveable { mutableStateOf("") }
    Label("Landet im offenen Suchfeld am Fernseher.", size = 14, color = Muted)
    Spacer(Modifier.height(14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Field(text, { text = it }, "z. B. Tatort", "Text für den Fernseher", KeyboardOptions(imeAction = ImeAction.Send), { actions.type(text) }, Modifier.weight(1f))
        MetalKey(
            "Zeichen am Fernseher löschen", { actions.press(Key.Delete) }, Modifier.size(56.dp), RoundedCornerShape(18.dp),
            onRepeat = { actions.press(Key.Delete, isRepeat = true) },
        ) { Glyph(Icon.Backspace, it) }
    }
    Spacer(Modifier.height(10.dp))
    ActionButton("Senden", { actions.type(text) })
}

@Composable
private fun InputsSheet(state: UiState, actions: Actions) = SheetFrame("Eingang wählen", actions) {
    Spacer(Modifier.height(8.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        INPUTS.forEach { input ->
            val isActive = state.isOn && state.app == input.name
            Tappable("${input.name} wählen", { actions.launch(input) }, Modifier.semantics { selected = isActive }) { isPressed ->
                val shape = RoundedCornerShape(18.dp)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp).background(if (isPressed) Color(0xFF35343E) else Color(0xFF2B2A33), shape)
                        .border(if (isActive) 2.dp else 1.dp, if (isActive) Accent else Color.White.copy(alpha = .05f), shape).padding(8.dp, 8.dp, 16.dp, 8.dp),
                    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(64.dp, 48.dp).clip(RoundedCornerShape(11.dp)).background(Color(0xFF0B0B0D)), Alignment.Center) {
                        TvImage(input, state.icons[input.id], 1f) { Glyph(Icon.Hdmi, Color.White, size = 34.dp, stroke = 1.3f) }
                    }
                    Label(input.name, Modifier.weight(1f), 16, 600)
                    Label(if (isActive) "aktiv" else input.port, size = 13, weight = 600, color = if (isActive) Color(0xFFC3A1FF) else Muted)
                }
            }
        }
    }
}

@Composable
private fun DeviceSheet(state: UiState, actions: Actions) = SheetFrame("Dein Fernseher", actions) {
    Spacer(Modifier.height(10.dp))
    state.tv?.let { TvCard(it, Link.Idle, if (state.isLost) "Getrennt" else "Verbunden") }
    Spacer(Modifier.height(12.dp))
    Label("Beim nächsten Start verbindet sich die App von selbst mit diesem Fernseher.", size = 14, color = Muted)
    Spacer(Modifier.height(14.dp))
    ActionButton("Anderen Fernseher suchen", actions::search, isPrimary = false, icon = Icon.Redo)
}

@Composable
private fun AddressSheet(state: UiState, actions: Actions) = SheetFrame("Adresse eingeben", actions) {
    var ip by rememberSaveable { mutableStateOf("") }
    Label("Steht am Fernseher in den Einstellungen unter Netzwerk.", size = 14, color = Muted)
    Spacer(Modifier.height(14.dp))
    Field(
        ip, { ip = it }, "192.168.0.82", "IP-Adresse des Fernsehers", KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Go),
        { actions.connectAddress(ip) }, Modifier.fillMaxWidth(), state.addressError,
    )
    if (state.addressError.isNotEmpty()) {
        Label(state.addressError, Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Assertive }, 14, 600, Color(0xFFFF9BA3))
    }
    Spacer(Modifier.height(12.dp))
    ActionButton(if (state.isBusy) "Verbinde …" else "Verbinden", { actions.connectAddress(ip) }, isEnabled = !state.isBusy)
}
