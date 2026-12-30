package de.mecrytv.remotetv

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private val Dull = Color(0xFF6D6A7A)
private val Cross = svgPath("M108 101l28 28M136 101l-28 28")

private enum class Hop { Ok, Bad, Unknown }

/** Keine Verbindung: der Fernseher aus dem Logo ohne Signal, darunter die Strecke und die Stelle, an der es hakt. */
@Composable
fun LostScreen(state: UiState, actions: Actions) {
    // Läuft nur beim Verbinden, sonst steht das Bild still.
    val time = if (state.isBusy) {
        rememberInfiniteTransition(label = "Verbinden").animateFloat(
            0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "Welle",
        ).value
    } else {
        null
    }
    if (isWide()) {
        Row(Modifier.fillMaxSize().safeDrawingPadding().padding(22.dp, 6.dp), Arrangement.spacedBy(36.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
                NoSignal(time)
                Problem(state)
                Trying(state)
            }
            BoxWithConstraints(Modifier.weight(1.15f)) {
                Column(Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
                    Route(state, time)
                    Column(Modifier.padding(vertical = 8.dp)) { Tip(state) }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Ways(state, actions) }
                }
            }
        }
        return
    }
    SetupFrame({
        Trying(state, Modifier.fillMaxWidth().padding(bottom = 6.dp))
        Ways(state, actions)
    }) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            NoSignal(time)
            Spacer(Modifier.height(20.dp))
            Problem(state)
            Spacer(Modifier.height(14.dp))
            Route(state, time)
            Spacer(Modifier.height(22.dp))
            Tip(state)
        }
    }
}

@Composable
private fun Problem(state: UiState) = Label(
    if (state.isAway) "Nicht im WLAN von zu Hause" else "Kein Signal vom Fernseher",
    Modifier.semantics { heading(); liveRegion = LiveRegionMode.Assertive }, 25, 700, spacing = -.015f, align = TextAlign.Center,
)

@Composable
private fun Trying(state: UiState, modifier: Modifier = Modifier) =
    Row(modifier, Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).background(Accent, CircleShape))
        Label(if (state.isBusy) "Verbinde …" else "Die App versucht es von selbst weiter", size = 14, weight = 600, color = Muted)
    }

@Composable
private fun Ways(state: UiState, actions: Actions) {
    if (state.isAway) {
        ActionButton("WLAN-Einstellungen öffnen", actions::openWifi)
    } else {
        ActionButton(if (state.isBusy) "Verbinde …" else "Neu verbinden", actions::reconnect, isEnabled = !state.isBusy)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton("Einschalten", { actions.press(Key.Power) }, Modifier.weight(1f), isPrimary = false, icon = Icon.Power, isEnabled = !state.isBusy)
            ActionButton("Anderer Fernseher", actions::search, Modifier.weight(1f), isPrimary = false)
        }
    }
}

@Composable
private fun Route(state: UiState, time: Float?) = Row(Modifier.widthIn(max = 330.dp).fillMaxWidth().padding(top = 12.dp)) {
    Station(Icon.Phone, "Handy", if (state.isAway) Hop.Bad else Hop.Ok, if (state.isAway) "Anderes Netz" else "Verbunden", state.isBusy)
    Wire(if (state.isAway) Hop.Unknown else Hop.Bad, time, Modifier.weight(1f))
    Station(Icon.Tv, "Fernseher", if (state.isAway) Hop.Unknown else Hop.Bad, if (state.isAway) "Unbekannt" else "Antwortet nicht", state.isBusy)
}

@Composable
private fun Tip(state: UiState) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth().background(CardBg, shape).border(1.dp, Color.White.copy(alpha = .07f), shape).padding(16.dp, 14.dp),
        Arrangement.spacedBy(3.dp),
    ) {
        Label(if (state.isAway) "Prüf das WLAN am Handy" else "Prüf den Fernseher", weight = 700)
        Label(
            if (state.isAway) "Die Fernbedienung geht nur, wenn Handy und Fernseher im selben WLAN sind."
            else "Ist er ganz aus, hilft „Einschalten“. Sonst ist oft nur kurz sein WLAN weg.",
            size = 14, color = Muted,
        )
    }
}

/** Mit [time] laufen die Wellen, ohne sind sie nur gepunktet. */
@Composable
private fun NoSignal(time: Float?) = Canvas(Modifier.width((LocalConfiguration.current.screenHeightDp * .21f).coerceIn(120f, 178f).dp).aspectRatio(244f / 190f)) {
    scale(size.width / 244f, Offset.Zero) {
        drawRoundRect(Color(0xFF0D0C13), Offset(36f, 68f), Size(172f, 94f), CornerRadius(5f))
        val line = Stroke(5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(TvFrame, Dull, style = line)
        drawPath(TvStand, Dull, style = line)
        drawPath(Cross, Fg, style = Stroke(7f, cap = StrokeCap.Round))
        TvWaves.forEachIndexed { i, wave ->
            if (time == null) {
                drawPath(wave, Dull, style = Stroke(8f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(.1f, 13f))))
            } else {
                val p = (time - i * .17f + 1f) % 1f
                drawPath(wave, Accent, 1f - .8f * p, Stroke(8f, cap = StrokeCap.Round))
            }
        }
    }
}

@Composable
private fun Station(icon: Icon, name: String, hop: Hop, status: String, isBusy: Boolean) =
    Column(Modifier.width(104.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val isTrying = hop == Hop.Bad && isBusy
        val color = if (hop == Hop.Bad && !isBusy) Amber else Accent
        val shape = RoundedCornerShape(19.dp)
        Box {
            Box(
                Modifier.size(58.dp).alpha(if (hop == Hop.Unknown) .5f else 1f).background(KeyBrush, shape)
                    .border(if (hop == Hop.Bad) 2.dp else 1.dp, if (hop == Hop.Bad) SolidColor(color) else KeyEdge, shape),
                Alignment.Center,
            ) { Glyph(icon, if (hop == Hop.Unknown) Muted else color, size = 27.dp) }
            if (hop != Hop.Unknown && !isTrying) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(11.dp, (-11).dp).size(30.dp).background(Ground, CircleShape).padding(3.dp)
                        .background(if (hop == Hop.Ok) Violet else Amber, CircleShape),
                    Alignment.Center,
                ) { Glyph(if (hop == Hop.Ok) Icon.Check else Icon.Alert, if (hop == Hop.Ok) Color.White else Color(0xFF1A1205), size = 16.dp, stroke = 3f) }
            }
        }
        Spacer(Modifier.height(7.dp))
        Label(name, size = 14, weight = 700, color = if (hop == Hop.Unknown) Muted else Fg, align = TextAlign.Center)
        Label(if (isTrying) "Suche …" else status, size = 13, color = if (hop == Hop.Bad && !isBusy) Amber else Muted, align = TextAlign.Center)
    }

@Composable
private fun Wire(hop: Hop, time: Float?, modifier: Modifier) = Canvas(modifier.height(58.dp)) {
    val y = size.height / 2
    val from = Offset(-12.dp.toPx(), y)
    val to = Offset(size.width + 12.dp.toPx(), y)
    val width = 3.dp.toPx()
    when {
        time != null -> {
            val x = from.x + (to.x - from.x) * (time * 1.6f - .3f)
            val glow = (to.x - from.x) * .3f
            drawLine(Brush.horizontalGradient(listOf(Color.Transparent, Accent, Color.Transparent), x - glow, x + glow), from, to, width)
        }
        hop == Hop.Bad -> drawLine(Amber, from, to, width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 6.dp.toPx())))
        else -> drawLine(Color(0xFF33313D), from, to, width)
    }
}
