package fr.minot.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.minot.ui.theme.*
import kotlin.math.*

/** Temps qui avance par pas de [step] millisecondes. Immobile quand les animations sont coupées. */
@Composable
internal fun ticks(step: Int = 90, start: Int = 0): State<Int> {
    val motion = Motion.current
    val calm by rememberUpdatedState(Calm.current)
    val now = remember { mutableIntStateOf(start) }
    if (motion) LaunchedEffect(step) {
        var first = 0L
        while (true) {
            withInfiniteAnimationFrameMillis { frame ->
                if (first == 0L) first = frame
                val next = start + ((frame - first) / step).toInt()
                if (next != now.intValue) now.intValue = next
            }
            // Entre deux pas, l’écran peut se reposer.
            kotlinx.coroutines.delay((step * (if (calm) 2 else 1) - 12L).coerceAtLeast(1))
        }
    }
    return now
}
/** Hasard stable : la même case donne toujours la même valeur. */
private fun grain(x: Int, y: Int, z: Int = 0): Float { var h = x * 374761393 + y * 668265263 + z * 2147483647; h = (h xor (h ushr 13)) * 1274126177; return ((h xor (h ushr 16)) and 0xFFFF) / 65535f }

/** Décor principal : un soleil en bandes qui se couche dans une calanque de pixels. L’eau et le reflet bougent. */
@Composable
internal fun Horizon(modifier: Modifier = Modifier, sun: Float = 1f) {
    val time by ticks(110, 40)
    val night = Night.current
    Canvas(modifier.clearAndSetSemantics {}) {
        val cell = 6.dp.toPx()
        val cols = ceil(size.width / cell).toInt(); val rows = ceil(size.height / cell).toInt()
        val sea = rows - (rows * .26f).toInt()
        val cx = cols / 2f; val radius = min(sea * .82f, cols * .34f)
        val cy = sea - radius * .55f + (1 - sun) * radius
        fun box(x: Int, y: Int, w: Int, c: Color) = drawRect(c, Offset(x * cell, y * cell), Size(w * cell + .5f, cell + .5f))
        // Points épars dans le ciel : étoiles la nuit, poussière de lumière le jour.
        for (y in 0 until sea) for (x in 0 until cols) {
            val g = grain(x, y)
            if (g > .985f && hypot(x + .5f - cx, y + .5f - cy) > radius + 1.5f) box(x, y, 1, Bands[if (night) 0 else 1].copy(if ((time / 6 + (g * 9000).toInt()) % 5 == 0) .25f else if (night) .8f else .7f))
        }
        // Soleil : cinq bandes, séparées par des filets qui s’élargissent vers l’horizon.
        for (y in 0 until sea) {
            val dy = (y + .5f - cy) / radius
            if (abs(dy) >= 1f) continue
            val half = sqrt(1 - dy * dy) * radius
            val k = (dy + 1f) / 1.55f
            if (k > .42f && (y - sea).mod(4) == 0) continue
            val x0 = (cx - half).roundToInt(); box(x0, y, (cx + half).roundToInt() - x0, Bands[(k * 5).toInt().coerceIn(0, 4)])
        }
        // Eau.
        for (y in sea until rows) {
            val depth = (y - sea).toFloat() / max(1, rows - sea)
            for (x in 0 until cols) {
                val wave = sin(x * .55f + time * .22f + y * 1.7f) + sin(x * .21f - time * .13f + y * 2.9f)
                val glare = abs(x + .5f - cx) < radius * (1f - depth * .55f)
                val c = when {
                    glare && wave > .15f -> Bands[(depth * 2.4f).toInt().coerceIn(0, 2)]
                    wave > .9f -> Bands[3].copy(if (night) .55f else .8f)
                    y == sea -> Bands[4]
                    wave < -.6f -> Bands[4].copy(if (night) .5f else .9f)
                    else -> null
                }
                if (c != null) box(x, y, 1, c)
            }
        }
    }
}

/** Houle de pixels qui monte avec la voix. [level] est lu à chaque image. */
@Composable
internal fun Swell(modifier: Modifier = Modifier, level: () -> Float) {
    val time by ticks(55, 30)
    val read by rememberUpdatedState(level)
    val held = remember { floatArrayOf(0f) }
    Canvas(modifier.clearAndSetSemantics {}) {
        val cell = 7.dp.toPx()
        val cols = ceil(size.width / cell).toInt(); val rows = (size.height / cell).toInt()
        val t = time * .055f
        held[0] = max(read().coerceIn(0f, 1f), held[0] * .82f)
        for (x in 0 until cols) {
            val u = x / cols.toFloat()
            val calm = .16f + .05f * sin(u * 9f + t * 1.6f) + .035f * sin(u * 21f - t * 2.3f)
            val shape = .55f + .45f * sin(u * 13f + t * 6f) * cos(u * 7f - t * 4f)
            val height = ((calm + held[0] * shape * .75f * sin(PI.toFloat() * u).pow(.6f)) * rows).roundToInt().coerceIn(1, rows)
            for (i in 0 until height) {
                val k = 1f - i / (rows * .75f)
                if (i == height - 1 && grain(x, time / 2) > .7f) continue
                drawRect(Bands[(4 * k).roundToInt().coerceIn(0, 4)], Offset(x * cell, size.height - (i + 1) * cell), Size(cell * .9f, cell * .9f))
            }
        }
    }
}

/** Signature des pages : cinq bandes qui se déroulent à l’arrivée. */
@Composable
internal fun Stripe(modifier: Modifier = Modifier, height: Dp = 4.dp) {
    val motion = Motion.current
    val shown = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(620, easing = FastOutSlowInEasing)) }
    Canvas(modifier.fillMaxWidth().height(height)) {
        val part = size.width / 5
        Bands.forEachIndexed { i, c -> val k = (shown.value * 1.8f - i * .2f).coerceIn(0f, 1f); drawRect(c, Offset(i * part, 0f), Size(part * k + .5f, size.height)) }
    }
}
/** Filet qui court pendant que Groak travaille. */
@Composable
internal fun Running(modifier: Modifier = Modifier) {
    val time by ticks(45)
    Canvas(modifier.fillMaxWidth().height(4.dp).clearAndSetSemantics {}) {
        val count = 32; val w = size.width / count
        for (i in 0 until count) {
            val d = (time - i).mod(count)
            if (d < 10) drawRect(Bands[(d / 2).coerceIn(0, 4)].copy(1f - d * .07f), Offset(i * w, 0f), Size(w * .84f, size.height))
        }
    }
}
/** Attente : neuf cases que parcourt une traînée. */
@Composable
internal fun Loader(size: Dp = 18.dp, modifier: Modifier = Modifier) {
    val time by ticks(85)
    val rest = colors.outlineVariant
    Canvas(modifier.size(size).progressSemantics()) {
        val c = this.size.minDimension / 3
        RING.forEachIndexed { i, (x, y) ->
            val d = (time - i).mod(8)
            drawRect(if (d < 5) Bands[d] else rest, Offset(x * c, y * c), Size(c * .82f, c * .82f))
        }
        drawRect(rest, Offset(c, c), Size(c * .82f, c * .82f))
    }
}
private val RING = listOf(0 to 0, 1 to 0, 2 to 0, 2 to 1, 2 to 2, 1 to 2, 0 to 2, 0 to 1)

/** Rideau de pixels : les cases couvrent l’écran, [change] s’exécute dessous, puis elles se retirent. */
@Composable
internal fun Curtain(running: Boolean, change: () -> Unit, done: () -> Unit) {
    if (!running) return
    val motion = Motion.current
    val at = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (motion) at.animateTo(1f, tween(430, easing = LinearEasing))
        change()
        if (motion) { withFrameNanos {}; at.animateTo(2f, tween(520, easing = LinearEasing)) }
        done()
    }
    Canvas(Modifier.fillMaxSize()) {
        val cell = 30.dp.toPx(); val cols = ceil(size.width / cell).toInt(); val rows = ceil(size.height / cell).toInt()
        for (y in 0 until rows) for (x in 0 until cols) {
            val edge = (1f - y / rows.toFloat()) * .62f + grain(x, y) * .36f
            val on = if (at.value <= 1f) at.value >= edge else at.value - 1f < edge
            if (on) drawRect(Bands[(y * 5 / rows).coerceIn(0, 4)], Offset(x * cell, y * cell), Size(cell + 1, cell + 1))
        }
    }
}

/** Entrée en scène décalée des éléments d’une page. */
internal fun Modifier.appear(order: Int = 0): Modifier = composed {
    if (!Motion.current) return@composed Modifier
    val at = remember { Animatable(0f) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(order * 45L); at.animateTo(1f, spring(.82f, 260f)) }
    Modifier.graphicsLayer { alpha = at.value.coerceIn(0f, 1f); translationY = (1 - at.value) * 18.dp.toPx() }
}

/** Surface de base : fond, filet, et un enfoncement élastique au toucher. */
internal fun Modifier.tile(fill: Color = Color.Unspecified, line: Color = Color.Unspecified, shape: Shape? = null, enabled: Boolean = true,
                           label: String? = null, role: Role? = null, click: (() -> Unit)? = null): Modifier = composed {
    val form = shape ?: MaterialTheme.shapes.medium
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down && Motion.current) .965f else 1f, spring(.45f, 700f), label = "appui")
    var m: Modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale }.clip(form)
    if (fill != Color.Unspecified) m = m.background(fill)
    if (line != Color.Unspecified) m = m.border(1.dp, line, form)
    if (click != null) m = m.clickable(source, ripple(), enabled, label, role, click)
    m
}
