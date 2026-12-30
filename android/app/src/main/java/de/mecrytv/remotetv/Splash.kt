package de.mecrytv.remotetv

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Zeitplan der Animation und die Dauer, in der er abläuft. */
private const val SPLASH_STEPS = 2040
private const val SPLASH_MS = 1200
private val Draw = CubicBezierEasing(.5f, 0f, .2f, 1f)
private val Rise = CubicBezierEasing(.2f, .8f, .2f, 1f)
private val Pop = CubicBezierEasing(.2f, 1.6f, .4f, 1f)

internal val TvFrame = svgPath("M30 62h184v106H30z")
internal val TvStand = svgPath("M92 178h60")
private val Triangle = svgPath("M108 92l34 21-34 21z")
internal val TvWaves = listOf(svgPath("M108 52q14 -10 28 0"), svgPath("M92 36q30 -23 60 0"), svgPath("M76 20q46 -36 92 0"))

/** Startanimation: Der Fernseher zeichnet sich, geht an, die WLAN-Bögen laufen aus, dann kommt der Name. */
@Composable
fun Splash(onEnd: () -> Unit) {
    val time = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        // Bei abgeschalteten Animationen steht nur kurz das fertige Bild.
        if (ValueAnimator.areAnimatorsEnabled()) {
            time.animateTo(SPLASH_STEPS.toFloat(), tween(SPLASH_MS, easing = LinearEasing))
        } else {
            time.snapTo(1700f)
            delay(500)
        }
        onEnd()
    }
    fun at(start: Int, length: Int, easing: Easing = LinearEasing) = easing.transform(((time.value - start) / length).coerceIn(0f, 1f))

    Column(
        Modifier.fillMaxSize()
            .clickable(null, null, onClickLabel = "Startanimation überspringen", onClick = onEnd)
            .graphicsLayer {
                val out = at(1720, 320)
                alpha = 1 - out
                scaleX = 1 + .08f * out
                scaleY = scaleX
            },
        Arrangement.Center,
        Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.width(if (isWide()) 170.dp else 230.dp).aspectRatio(244f / 190f)) {
            scale(size.width / 244f, Offset.Zero) {
                drawRoundRect(
                    Brush.radialGradient(listOf(Violet.copy(alpha = .75f), Violet.copy(alpha = .05f)), Offset(122f, 120f), 100f),
                    Offset(36f, 68f), Size(172f, 94f), CornerRadius(5f), alpha = at(420, 400),
                )
                val drawn = at(0, 600, Draw)
                if (drawn > 0) {
                    val line = Stroke(5f, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(580f * drawn, 700f)))
                    drawPath(TvFrame, Color(0xFFDCD4EE), style = line)
                    drawPath(TvStand, Color(0xFFDCD4EE), at(380, 200), Stroke(5f, cap = StrokeCap.Round))
                }
                val pop = at(600, 400, Pop)
                scale(.4f + .6f * pop, Offset(122f, 113f)) { drawPath(Triangle, Color(0xFFEBE1FF), at(600, 200)) }
                TvWaves.forEachIndexed { i, wave ->
                    val p = at(720 + 140 * i, 340, Rise)
                    translate(top = 12f * (1 - p)) { drawPath(wave, Accent, p, Stroke(8f, cap = StrokeCap.Round)) }
                }
            }
        }
        Spacer(Modifier.height(26.dp))
        Column(
            Modifier.graphicsLayer {
                val p = at(1000, 450, Rise)
                alpha = p
                translationY = 14.dp.toPx() * (1 - p)
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Label("Remote", size = 38, weight = 800, spacing = -.02f, italic = true)
                Label("TV", size = 38, weight = 800, spacing = -.02f, italic = true, color = Accent)
            }
            Label("(Private)", Modifier, 14, 600, Muted, .3f)
        }
    }
}
