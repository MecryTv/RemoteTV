package de.mecrytv.remotetv

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** [arcs] sind die gefüllten Bögen über dem Fernseher, der nächste pulsiert, solange [isBusy]. */
enum class UpdateStep(val arcs: Int = 0, val isBusy: Boolean = false, internal val sign: String = "") {
    Offer, Load(0, true), Install(2, true, "M122 88v42M104 113l18 18 18-18"),
    Confirm(2, false, "M122 92v28M122 138v.1"), Done(3, false, "M96 114l18 18 36-36"), Failed(0, false, "M122 88v32M122 138v.1"),
}

@Composable
internal fun UpdateSheet(state: UiState, actions: Actions) {
    if (state.updateStep == UpdateStep.Offer) Offer(state, actions) else Progress(state, actions)
}

@Composable
private fun Offer(state: UiState, actions: Actions) {
    val release = state.release ?: return
    val isWide = isWide()
    SheetFrame("Version ${release.version} ist da", actions) {
        Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Label("Du hast ${state.version}", size = 14, color = Muted)
            Glyph(Icon.Chevron, Muted, size = 14.dp, turn = 90f)
            Label(release.version, Modifier.weight(1f), 14, 700)
            Label("%.1f MB".format(java.util.Locale.GERMANY, release.size / 1e6), size = 14, color = Muted)
        }
        if (isWide) {
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.Bottom) {
                Notes(release, Modifier.weight(1f).align(Alignment.Top))
                Column(Modifier.width(220.dp)) { OfferButtons(actions) }
            }
        } else {
            Notes(release, Modifier.padding(bottom = 18.dp))
            OfferButtons(actions)
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Notes(release: Release, modifier: Modifier) = Column(modifier, Arrangement.spacedBy(11.dp)) {
    for (note in release.notes) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Glyph(Icon.Check, Accent, Modifier.padding(top = 1.dp), 18.dp)
            Label(note)
        }
    }
}

@Composable
private fun OfferButtons(actions: Actions) {
    ActionButton("Jetzt aktualisieren", actions::update, icon = Icon.Download)
    Spacer(Modifier.height(8.dp))
    ActionButton("Später", { actions.open(null) }, isPrimary = false)
}

@Composable
private fun Progress(state: UiState, actions: Actions) = SheetFrame(null, actions) {
    val step = state.updateStep
    val (title, text) = when (step) {
        UpdateStep.Install -> "Update wird eingespielt" to "Die App schließt sich dabei. Öffne sie danach einfach neu."
        UpdateStep.Confirm -> "Android fragt noch einmal nach" to "Tippe im nächsten Fenster auf „Aktualisieren“. Danach öffnest du die App einfach neu."
        UpdateStep.Done -> "Version ${state.version} läuft" to "Dein Fernseher ist weiter verbunden."
        UpdateStep.Failed -> "Das Update hat nicht geklappt" to "Version ${state.version} läuft weiter wie bisher. Meist fehlt nur kurz das Internet."
        else -> "Update wird geladen" to "Lass die App offen, das dauert nur einen Moment."
    }
    if (isWide()) {
        Row(Modifier.fillMaxWidth().padding(6.dp, 6.dp), Arrangement.spacedBy(30.dp), Alignment.CenterVertically) {
            Mark(state)
            Column(Modifier.weight(1f)) { Said(title, text, TextAlign.Start) }
        }
    } else {
        Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Mark(state)
            Spacer(Modifier.height(14.dp))
            Said(title, text, TextAlign.Center)
        }
    }
    Spacer(Modifier.height(if (isWide()) 8.dp else 18.dp))
    when (step) {
        UpdateStep.Confirm -> ActionButton("Weiter", actions::confirmUpdate)
        UpdateStep.Done -> ActionButton("Fertig", { actions.open(null) })
        UpdateStep.Failed -> if (isWide()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionButton("Nochmal versuchen", actions::update, Modifier.weight(1f))
                ActionButton("Später", { actions.open(null) }, Modifier.weight(1f), isPrimary = false)
            }
        } else {
            ActionButton("Nochmal versuchen", actions::update)
            Spacer(Modifier.height(8.dp))
            ActionButton("Später", { actions.open(null) }, isPrimary = false)
        }
        else -> Unit
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun Said(title: String, text: String, align: TextAlign) {
    Label(title, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, 19, 700, align = align)
    Label(text, Modifier.padding(top = 5.dp), 14, color = Muted, align = align)
}

private val ARCS = listOf("M108 52q14-10 28 0", "M92 36q30-23 60 0", "M76 20q46-36 92 0").map(::svgPath)
private val TV = svgPath("M92 178h60M30 62h184v106H30z")
private val SIGNS = UpdateStep.entries.associateWith { svgPath(it.sign.ifEmpty { "M0 0" }) }

/** Der Fernseher aus dem Logo. Seine Bögen zeigen, wie weit das Update ist. */
@Composable
private fun Mark(state: UiState) {
    val step = state.updateStep
    // Ist alles geladen, wird geprüft.
    val arcs = if (step == UpdateStep.Load && state.loaded >= 100) 1 else step.arcs
    Box(Modifier.size(148.dp, 115.dp)) {
        val pulse = if (step.isBusy) {
            val alpha by rememberInfiniteTransition(label = "Update").animateFloat(.25f, 1f, infiniteRepeatable(tween(1000), RepeatMode.Reverse), label = "Bogen")
            alpha
        } else 0f
        Canvas(Modifier.matchParentSize()) {
            scale(size.width / 244f, Offset.Zero) {
                ARCS.forEachIndexed { i, arc ->
                    val color = if (i < arcs) Accent else if (i == arcs && step.isBusy) Accent.copy(alpha = pulse) else Color(0xFF34313F)
                    drawPath(arc, color, style = Stroke(9f, cap = StrokeCap.Round))
                }
                val isGood = step == UpdateStep.Done || step == UpdateStep.Confirm
                drawPath(TV, if (isGood) Color(0xFFE7DBFF) else Color(0xFF6D6A7A), style = Stroke(6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                if (step != UpdateStep.Load) {
                    drawPath(SIGNS.getValue(step), if (step == UpdateStep.Failed) Color(0xFFFFB454) else Color(0xFFE7DBFF), style = Stroke(9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
        // Mitte des Bildschirms im Logo
        if (step == UpdateStep.Load) Label("${state.loaded} %", Modifier.align(Alignment.Center).offset(y = 12.dp), 18, 800)
    }
}

/** Zeile unter „Dein Fernseher“. */
@Composable
internal fun VersionRow(state: UiState, actions: Actions) = Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Label("Version ${state.version}", weight = 700)
        val news = state.release?.takeIf { isNewer(it.version, state.version) }
        val text = state.updateNote.ifEmpty { if (news != null) "Version ${news.version} ist da" else "" }
        if (text.isNotEmpty()) Label(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, 14, color = Muted)
    }
    val shape = RoundedCornerShape(14.dp)
    Tappable("Nach Update suchen", actions::lookForUpdate) {
        Box(Modifier.heightIn(min = 48.dp).border(1.dp, Fg.copy(alpha = .18f), shape).padding(horizontal = 16.dp), Alignment.Center) { Label("Nach Update suchen", size = 14, weight = 700) }
    }
}
