package de.mecrytv.remotetv

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

val Ground = Color(0xFF07060B)
val Fg = Color(0xFFE7E2F3)
val Muted = Color(0xFFA9A4BA)
val Accent = Color(0xFFA974FF)
val Violet = Color(0xFF7B2CFF)
val Amber = Color(0xFFFFB454)
val PowerRed = Color(0xFFFF5A66)
val KeyFg = Color(0xFFD9D3E8)
val CardBg = Color(0xFF131218)
val KeyBrush = Brush.verticalGradient(listOf(Color(0xFF2C2B34), Color(0xFF1C1B21)))
private val KeyPressedBrush = Brush.verticalGradient(listOf(Color(0xFF222128), Color(0xFF19181D)))
val KeyEdge = Brush.verticalGradient(listOf(Color.White.copy(alpha = .13f), Color.White.copy(alpha = .02f)))

@OptIn(ExperimentalTextApi::class)
private val Manrope = FontFamily(
    listOf(500, 600, 700, 800).map {
        Font(R.font.manrope, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
    },
)

@Composable
fun Label(
    text: String,
    modifier: Modifier = Modifier,
    size: Int = 15,
    weight: Int = 500,
    color: Color = Fg,
    spacing: Float = 0f,
    align: TextAlign = TextAlign.Start,
    italic: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
) = BasicText(text, modifier, labelStyle(size, weight, color, spacing, align, italic), overflow = TextOverflow.Ellipsis, maxLines = maxLines)

fun labelStyle(
    size: Int, weight: Int, color: Color, spacing: Float = 0f, align: TextAlign = TextAlign.Start, italic: Boolean = false,
) = TextStyle(
    color = color, fontSize = size.sp, fontWeight = FontWeight(weight), fontFamily = Manrope, letterSpacing = spacing.em,
    textAlign = align, lineHeight = 1.28.em, fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
)

/** Liniensymbole aus dem Entwurf, gezeichnet auf einem Raster von 24 mal 24. */
enum class Icon(path: String) {
    Chevron("M6 15l6-6 6 6"),
    Back("M9 14L4 9l5-5M4 9h10a6 6 0 0 1 0 12h-3"),
    Home("M4 11l8-7 8 7M6 10v9h12v-9"),
    Star("M12 4v16M5.1 8l13.8 8M18.9 8L5.1 16"),
    Power("M12 3v8M6.3 6.8a8 8 0 1 0 11.4 0"),
    Plus("M12 5v14M5 12h14"),
    Minus("M5 12h14"),
    Mute("M4 9.5h3l5-4v13l-5-4H4zM16 9.5l5 5M21 9.5l-5 5"),
    Rewind("M11 6l-7 6 7 6zM20 6l-7 6 7 6z"),
    Forward("M13 6l7 6-7 6zM4 6l7 6-7 6z"),
    Play("M5 5l9 7-9 7zM18 6v12M21.5 6v12"),
    Keyboard("M5 6h14a2.5 2.5 0 0 1 2.5 2.5v7a2.5 2.5 0 0 1 -2.5 2.5h-14a2.5 2.5 0 0 1 -2.5 -2.5v-7a2.5 2.5 0 0 1 2.5 -2.5zM6.5 10h.01M10 10h.01M13.5 10h.01M17 10h.01M8 14h8"),
    Backspace("M9 5h11v14H9l-6-7zM12 9.5l5 5M17 9.5l-5 5"),
    Close("M6 6l12 12M18 6L6 18"),
    Hdmi("M3 8h18v5l-3 3H6l-3-3zM8 11.5h8"),
    Tv("M5 5h14a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2zM8 20.5h8"),
    TvOff("M5 5h14a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2zM8 20.5h8M9.5 8.5l5 5M14.5 8.5l-5 5"),
    Phone("M9.5 2.5h5a2.5 2.5 0 0 1 2.5 2.5v14a2.5 2.5 0 0 1 -2.5 2.5h-5a2.5 2.5 0 0 1 -2.5 -2.5v-14a2.5 2.5 0 0 1 2.5 -2.5zM11 18.5h2"),
    Alert("M12 5v9M12 18.5v.01"),
    Check("M5 12.5l4.5 4.5L19 7.5"),
    Download("M12 4v11M7 11l5 5 5-5M5 20h14"),
    Redo("M20 11a8 8 0 1 0 -2.3 6.3M20 5v6h-6");

    val path: Path by lazy { svgPath(path) }
}

fun svgPath(d: String): Path = PathParser().parsePathString(d).toPath()

@Composable
fun Glyph(icon: Icon, color: Color, modifier: Modifier = Modifier, size: Dp = 22.dp, stroke: Float = 1.8f, turn: Float = 0f) =
    Canvas(modifier.size(size).graphicsLayer { rotationZ = turn }) {
        scale(this.size.width / 24f, Offset.Zero) {
            drawPath(icon.path, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

/**
 * Antippbare Fläche mit Vibration. Mit [isInstant] feuert sie schon beim Berühren statt beim Loslassen,
 * mit [onRepeat] beim Gedrückthalten weiter.
 * [content] bekommt, ob gerade gedrückt wird.
 */
@Composable
fun Tappable(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isEnabled: Boolean = true,
    onRepeat: (() -> Unit)? = null,
    isInstant: Boolean = onRepeat != null,
    repeatAfter: Long = 420,
    repeatEvery: Long = 130,
    content: @Composable (Boolean) -> Unit,
) {
    val view = LocalView.current
    // Eigene Erkennung, weil clickable in scrollbaren Flächen den Druck erst nach rund 100 ms meldet.
    var isPressed by remember { mutableStateOf(false) }
    var hasFired by remember { mutableStateOf(false) }
    val fire by rememberUpdatedState {
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        onClick()
    }
    val currentRepeat by rememberUpdatedState(onRepeat)
    if (onRepeat != null) {
        LaunchedEffect(isPressed) {
            if (!isPressed) return@LaunchedEffect
            delay(repeatAfter)
            while (true) {
                currentRepeat?.invoke()
                delay(repeatEvery)
            }
        }
    }
    Box(
        modifier
            .semantics { contentDescription = label }
            // Bleibt für Vorlesefunktion und Tastatur zuständig, die keine Berührung auslösen.
            .clickable(null, null, isEnabled, role = Role.Button) {
                if (!hasFired) fire()
                hasFired = false
            }
            .pointerInput(isEnabled, isInstant) {
                if (!isEnabled) return@pointerInput
                try {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        isPressed = true
                        hasFired = isInstant
                        if (isInstant) fire()
                        if (waitForUpOrCancellation() == null) hasFired = false
                        isPressed = false
                    }
                } finally {
                    isPressed = false
                }
            },
        Alignment.Center,
    ) { content(isPressed) }
}

/** Erhabene Taste aus dunklem Metall. */
@Composable
fun MetalKey(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    tint: Color = KeyFg,
    pressedTint: Color = Accent,
    isEnabled: Boolean = true,
    onRepeat: (() -> Unit)? = null,
    isInstant: Boolean = onRepeat != null,
    content: @Composable (Color) -> Unit,
) = Tappable(label, onClick, modifier, isEnabled, onRepeat, isInstant) { isPressed ->
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { translationY = if (isPressed) 1.5.dp.toPx() else 0f }
            .shadow(if (isPressed) 2.dp else 9.dp, shape)
            .background(if (isPressed) KeyPressedBrush else KeyBrush, shape)
            .border(1.dp, KeyEdge, shape),
        Alignment.Center,
    ) { content(if (isPressed) pressedTint else tint) }
}

@Composable
fun ActionButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    isPrimary: Boolean = true, icon: Icon? = null, isEnabled: Boolean = true,
) = Tappable(text, onClick, modifier.fillMaxWidth().heightIn(min = if (isPrimary) 56.dp else 52.dp), isEnabled) { isPressed ->
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (isPrimary) 56.dp else 52.dp)
            .graphicsLayer { val s = if (isPressed) .98f else 1f; scaleX = s; scaleY = s }
            .then(
                if (isPrimary) Modifier.background(if (isPressed) Color(0xFF9250FF) else Violet, shape)
                else Modifier.background(if (isPressed) Fg.copy(alpha = .08f) else Color.Transparent, shape)
                    .border(1.dp, Fg.copy(alpha = .18f), shape),
            ),
        Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        Alignment.CenterVertically,
    ) {
        val color = if (isPrimary) Color.White else Fg
        if (icon != null) Glyph(icon, color)
        Label(text, weight = if (isPrimary) 700 else 600, color = color)
    }
}

/** Vertiefter Kreis mit Symbol, etwa in der Suche. */
@Composable
fun Disc(icon: Icon) = Box(
    Modifier.size(100.dp).background(Color(0xFF08070B), CircleShape).border(1.dp, Color.White.copy(alpha = .06f), CircleShape),
    Alignment.Center,
) {
    Box(Modifier.size(88.dp).background(KeyBrush, CircleShape).border(1.dp, KeyEdge, CircleShape), Alignment.Center) {
        Glyph(icon, Fg, size = 36.dp, stroke = 1.5f)
    }
}

/** Dreht sich, solange etwas läuft. */
@Composable
fun Spinner() {
    val turn by rememberInfiniteTransition(label = "Warten").animateFloat(
        0f, 360f, infiniteRepeatable(tween(800, easing = LinearEasing)), label = "Drehung",
    )
    Canvas(Modifier.size(22.dp).graphicsLayer { rotationZ = turn }) {
        val stroke = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(Fg.copy(alpha = .18f), style = stroke)
        drawArc(Accent, -90f, 90f, false, style = stroke)
    }
}

private class Band(path: String, val brush: Brush, val alpha: Float = 1f, val width: Float = 0f) {
    val path = svgPath(path)
}

private fun sweep(from: Color, mid: Color, to: Color) =
    Brush.horizontalGradient(0f to from.copy(alpha = 0f), .5f to mid, 1f to to.copy(alpha = 0f), startX = -90f, endX = 480f)

private val SweepA = sweep(Violet, Violet.copy(alpha = .62f), Color(0xFF4A12B8))
private val SweepB = sweep(Color(0xFF3B0E94), Color(0xFF6A1FE6).copy(alpha = .52f), Color(0xFF9A5CFF))
private val Line = sweep(Color(0xFFC9A8FF), Color(0xFFC9A8FF).copy(alpha = .55f), Color(0xFFC9A8FF))

private val FrontBands by lazy {
    listOf(
        Band("M-90 250C40 60 250 -10 480 60V130C260 60 80 130 -90 330Z", SweepA),
        Band("M-90 250C40 60 250 -10 480 60", Line, width = 1.4f),
        Band("M-90 300C50 100 255 30 480 104", Line, .5f, .8f),
        Band("M-90 930C60 760 280 700 480 760V800C290 760 90 820 -90 980Z", SweepB),
        Band("M-90 930C60 760 280 700 480 760", Line, width = 1f),
    )
}
private val BackBands by lazy {
    listOf(
        Band("M-90 600C60 400 270 330 480 420V470C270 390 80 460 -90 660Z", SweepB, .8f),
        Band("M-90 600C60 400 270 330 480 420", Line, .8f, 1.2f),
        Band("M-90 636C64 432 270 366 480 452", Line, .4f, .8f),
        Band("M-90 120C80 -40 300 -60 480 -20V10C300 -20 90 0 -90 160Z", SweepA, .6f),
    )
}

/** Violette Lichtbahnen aus dem Logo in sehr langsamer Bewegung. [pulse] lässt sie kurz aufleuchten. */
@Composable
fun LightBands(level: Float, pulse: Int) {
    val drift = rememberInfiniteTransition(label = "Lichtbahnen")
    val a by drift.animateFloat(0f, 1f, infiniteRepeatable(tween(46_000), RepeatMode.Reverse), label = "vorn")
    val b by drift.animateFloat(0f, 1f, infiniteRepeatable(tween(62_000), RepeatMode.Reverse), label = "hinten")
    var isLit by remember { mutableStateOf(false) }
    LaunchedEffect(pulse) {
        if (pulse == 0) return@LaunchedEffect
        isLit = true
        delay(120)
        isLit = false
    }
    val light by animateFloatAsState(if (isLit) (level + .25f).coerceAtMost(1f) else level, tween(if (isLit) 80 else 500), label = "Helligkeit")
    Canvas(Modifier.fillMaxSize().clip(RoundedCornerShape(0.dp)).graphicsLayer { alpha = light }) {
        val s = maxOf(size.width / 390f, size.height / 844f)
        fun mix(from: Float, to: Float, t: Float) = from + (to - from) * t
        fun layer(bands: List<Band>, x: Float, y: Float, turn: Float, pivotY: Float) = withTransform({
            translate((size.width - 390 * s) / 2, (size.height - 844 * s) / 2)
            scale(s, s, Offset.Zero)
            translate(x, y)
            rotate(turn, Offset(195f, 844 * pivotY))
        }) {
            for (band in bands) {
                if (band.width > 0) drawPath(band.path, band.brush, band.alpha, Stroke(band.width)) else drawPath(band.path, band.brush, band.alpha)
            }
        }
        layer(FrontBands, mix(-14f, 16f, a), mix(-10f, 22f, a), mix(-3f, 3.5f, a), .3f)
        layer(BackBands, mix(18f, -16f, b), mix(14f, -20f, b), mix(2.5f, -3f, b), .7f)
    }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(
            Brush.radialGradient(
                0f to Ground.copy(alpha = .72f), .7f to Ground.copy(alpha = .25f), 1f to Color.Transparent,
                center = Offset(size.width / 2, size.height * .58f), radius = size.height * .6f,
            ),
        )
    }
}
