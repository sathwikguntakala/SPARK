package com.spark.optimizer.ui.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.launch

/** One data ring. A null [fraction] is drawn as an empty dashed track, never as zero. */
@Immutable
data class ReactorRing(val fraction: Float?, val color: Color)

/**
 * The centre of the cockpit. The three bright arcs are real readings; the thin rings, sweep and
 * particles around them are decoration that speeds up only while a session is running.
 */
@Composable
fun Reactor(
    rings: List<ReactorRing>,
    active: Boolean,
    accent: Color,
    onTap: () -> Unit,
    onTapLabel: String,
    modifier: Modifier = Modifier,
    content: @Composable BoxWithConstraintsScope.() -> Unit,
) {
    val time = rememberSparkClock()
    val reduced = LocalMotion.current.reduced
    val scope = rememberCoroutineScope()
    val pulse = remember { Animatable(1f) }
    val tilt = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val particles = remember { Particles(26) }
    val energy by animateFloatAsState(if (active) 1f else 0f, spring(stiffness = 60f), label = "energy")
    val fractions = rings.map { r ->
        animateFloatAsState(r.fraction ?: 0f, spring(dampingRatio = 0.75f, stiffness = 90f), label = "ring")
    }

    Box(
        modifier
            .aspectRatio(1f)
            .pointerInput(reduced) {
                if (reduced) return@pointerInput
                // Watches the finger without consuming it, so the page still scrolls.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val e = awaitPointerEvent(PointerEventPass.Final)
                        val p = e.changes.first().position
                        val o = Offset(p.x / size.width - 0.5f, p.y / size.height - 0.5f)
                        scope.launch { tilt.snapTo(Offset(o.x.coerceIn(-0.6f, 0.6f), o.y.coerceIn(-0.6f, 0.6f))) }
                    } while (e.changes.any { it.pressed })
                    scope.launch { tilt.animateTo(Offset.Zero, spring(dampingRatio = 0.4f, stiffness = 120f)) }
                }
            }
            .clip(CircleShape)
            .clickable(remember { MutableInteractionSource() }, null, onClickLabel = onTapLabel) {
                onTap()
                if (!reduced) scope.launch { pulse.snapTo(0f); pulse.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
            }
            .drawWithCache {
                val r = min(size.width, size.height) / 2
                val c = Offset(size.width / 2, size.height / 2)
                val halo = Brush.radialGradient(
                    0f to accent.copy(alpha = 0.20f), 0.45f to accent.copy(alpha = 0.075f), 1f to Color.Transparent,
                    center = c, radius = r,
                )
                val core = Brush.radialGradient(
                    0f to Color(0xFF16241A), 0.7f to Color(0xFF080D09), 1f to Color(0xFF030503), center = c, radius = r * 0.5f,
                )
                val rim = Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.55f), 0.35f to accent.copy(alpha = 0.18f), 1f to accent.copy(alpha = 0.65f),
                    start = Offset(c.x - r * 0.5f, c.y - r * 0.5f), end = Offset(c.x + r * 0.5f, c.y + r * 0.5f),
                )
                val sweep = Brush.sweepGradient(
                    0f to Color.Transparent, 0.78f to Color.Transparent, 0.965f to accent.copy(alpha = 0.24f), 0.985f to Color.Transparent, 1f to Color.Transparent,
                    center = c,
                )
                onDrawBehind {
                    val t = time.floatValue
                    val e = energy
                    val tx = tilt.value.x * r * 0.09f
                    val ty = tilt.value.y * r * 0.09f
                    val back = Offset(c.x - tx, c.y - ty)
                    val front = Offset(c.x + tx * 0.7f, c.y + ty * 0.7f)
                    val breath = 0.5f + 0.5f * sin(t * (1.1f + e))

                    drawCircle(halo, r, c, alpha = 0.72f + 0.28f * breath)
                    bezel(back, r, accent, t * (2f + 4f * e))
                    rotate(t * (26f + 34f * e) % 360f, c) { drawCircle(sweep, r * 0.90f, c) }

                    // Mechanical rings, turning against each other.
                    segments(back, r * 0.80f, accent.copy(alpha = 0.38f), -t * (7f + 10f * e), 3, 62f, 1.dp.toPx())
                    segments(front, r * 0.555f, Color.White.copy(alpha = 0.30f), t * (11f + 16f * e), 6, 22f, 1.dp.toPx())

                    val w = 5.dp.toPx()
                    rings.forEachIndexed { i, ring ->
                        dataArc(c, r * (0.74f - i * 0.062f), ring, fractions[i].value, w)
                    }

                    particles.draw(this, c, r, t, e, accent)

                    drawCircle(core, r * 0.5f, front)
                    drawCircle(rim, r * 0.5f, front, style = Stroke(1.2.dp.toPx()))

                    if (pulse.value < 1f) {
                        val p = pulse.value
                        drawCircle(accent.copy(alpha = (1 - p) * 0.75f), r * (0.5f + 0.48f * p), c, style = Stroke((1 - p) * 5.dp.toPx() + 0.5f))
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) { BoxWithConstraints(Modifier.fillMaxSize(0.5f), Alignment.Center, content = content) }
}

private const val START_ANGLE = 135f
private const val SWEEP_ANGLE = 270f

private fun DrawScope.dataArc(c: Offset, radius: Float, ring: ReactorRing, value: Float, width: Float) {
    val topLeft = Offset(c.x - radius, c.y - radius)
    val box = Size(radius * 2, radius * 2)
    if (ring.fraction == null) {
        // Short dashes read as "no data".
        for (n in 0 until 45) drawArc(
            Color.White.copy(alpha = 0.16f), START_ANGLE + n * 6f, 1.6f, false, topLeft, box, style = Stroke(1.dp.toPx()),
        )
        return
    }
    drawArc(Color.White.copy(alpha = 0.075f), START_ANGLE, SWEEP_ANGLE, false, topLeft, box, style = Stroke(width, cap = StrokeCap.Round))
    val a = SWEEP_ANGLE * value.coerceIn(0f, 1f)
    if (a < 0.5f) return
    // Two soft passes under the line give the glow without an expensive blur.
    drawArc(ring.color.copy(alpha = 0.10f), START_ANGLE, a, false, topLeft, box, style = Stroke(width * 3.2f, cap = StrokeCap.Round))
    drawArc(ring.color.copy(alpha = 0.16f), START_ANGLE, a, false, topLeft, box, style = Stroke(width * 1.9f, cap = StrokeCap.Round))
    drawArc(ring.color, START_ANGLE, a, false, topLeft, box, style = Stroke(width * 0.72f, cap = StrokeCap.Round))
    val end = (START_ANGLE + a) * PI.toFloat() / 180f
    drawCircle(Color.White, width * 0.42f, Offset(c.x + cos(end) * radius, c.y + sin(end) * radius))
}

private fun DrawScope.bezel(c: Offset, r: Float, accent: Color, drift: Float) {
    val thin = 1.dp.toPx()
    for (n in 0 until 120) {
        val major = n % 10 == 0
        val angle = (n * 3f + drift) * PI.toFloat() / 180f
        val cosA = cos(angle); val sinA = sin(angle)
        val outer = r * 0.965f
        val inner = r * if (major) 0.905f else 0.94f
        drawLine(
            if (major) accent.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.17f),
            Offset(c.x + cosA * inner, c.y + sinA * inner), Offset(c.x + cosA * outer, c.y + sinA * outer), thin,
        )
    }
}

private fun DrawScope.segments(c: Offset, r: Float, color: Color, rotation: Float, count: Int, sweep: Float, width: Float) {
    val topLeft = Offset(c.x - r, c.y - r)
    val box = Size(r * 2, r * 2)
    for (n in 0 until count) drawArc(color, rotation + n * 360f / count, sweep, false, topLeft, box, style = Stroke(width))
}

/** Fixed set of particles computed from time, so nothing is allocated or updated per frame. */
private class Particles(private val count: Int) {
    private val seed = Random(7)
    private val angle = FloatArray(count) { seed.nextFloat() * 6.283f }
    private val speed = FloatArray(count) { 0.05f + seed.nextFloat() * 0.16f }
    private val phase = FloatArray(count) { seed.nextFloat() }
    private val dot = FloatArray(count) { 0.6f + seed.nextFloat() * 1.1f }

    fun draw(scope: DrawScope, c: Offset, r: Float, t: Float, energy: Float, color: Color) = with(scope) {
        for (i in 0 until count) {
            // Each one drifts from the rim to the core and fades at both ends.
            val life = (phase[i] + t * speed[i] * (0.45f + 0.55f * energy)) % 1f
            val dist = r * (0.94f - 0.40f * life)
            val a = angle[i] + t * speed[i] + life * 1.4f
            val alpha = sin(life * PI.toFloat()) * 0.8f
            val p = Offset(c.x + cos(a) * dist, c.y + sin(a) * dist)
            drawCircle(color.copy(alpha = alpha * 0.22f), dot[i] * 2.6f.dp.toPx(), p)
            drawCircle(Color.White.copy(alpha = alpha), dot[i] * 0.8f.dp.toPx(), p)
        }
    }
}
