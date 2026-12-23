package com.spark.optimizer.ui.design

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** Border light and sheen shared by every glass surface. The light always comes from the top left. */
private fun Modifier.glassFinish(corner: Dp, tint: Color, strength: Float) = drawWithCache {
    val r = CornerRadius(corner.toPx())
    val fill = Brush.linearGradient(
        0f to Color.White.copy(alpha = 0.085f * strength), 0.45f to Color.White.copy(alpha = 0.035f * strength),
        1f to tint.copy(alpha = 0.055f * strength),
        start = Offset.Zero, end = Offset(size.width * 0.7f, size.height),
    )
    val edge = Brush.linearGradient(
        0f to Color.White.copy(alpha = 0.34f), 0.28f to Color.White.copy(alpha = 0.07f),
        0.72f to Color.White.copy(alpha = 0.05f), 1f to tint.copy(alpha = 0.30f),
        start = Offset.Zero, end = Offset(size.width, size.height),
    )
    val shine = Brush.horizontalGradient(
        0f to Color.Transparent, 0.28f to Color.White.copy(alpha = 0.42f), 0.62f to Color.Transparent,
    )
    val line = 1.dp.toPx()
    onDrawWithContent {
        drawRoundRect(fill, cornerRadius = r)
        drawContent()
        drawRoundRect(edge, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), r, style = Stroke(line))
        drawRect(shine, Offset(r.x, 0f), Size((size.width - 2 * r.x).coerceAtLeast(0f), line))
    }
}

/**
 * Standard surface. It sits on black, where a blurred backdrop would look the same as none,
 * so it uses translucency only and costs almost nothing. Real blur is kept for [BackdropGlass].
 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    corner: Dp = 24.dp,
    tint: Color = Spark.Neon,
    strength: Float = 1f,
    padding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    Column(
        modifier
            .then(if (onClick != null) Modifier.pressDepth(source) else Modifier)
            .clip(RoundedCornerShape(corner))
            .then(
                if (onClick != null) Modifier.clickable(source, null, role = Role.Button, onClickLabel = onClickLabel, onClick = onClick)
                else Modifier,
            )
            .glassFinish(corner, tint, strength)
            .padding(padding),
        content = content,
    )
}

/** Surfaces give way slightly under the finger. */
@Composable
fun Modifier.pressDepth(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.972f else 1f, spring(dampingRatio = 0.55f, stiffness = 900f), label = "press")
    return graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (pressed) 0.86f else 1f }
}

/** Holds what is drawn behind floating glass. */
@Stable
class Backdrop(internal val layer: GraphicsLayer) {
    internal var origin by mutableStateOf(Offset.Zero)
    /** Blur needs RenderEffect, which exists from Android 12. */
    val supported get() = Build.VERSION.SDK_INT >= 31
}

@Composable
fun rememberBackdrop(): Backdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { Backdrop(layer) }
}

fun Modifier.backdropSource(backdrop: Backdrop, enabled: Boolean): Modifier = if (!enabled || !backdrop.supported) this else
    onGloballyPositioned { backdrop.origin = it.positionInRoot() }.drawWithContent {
        backdrop.layer.record { this@drawWithContent.drawContent() }
        drawLayer(backdrop.layer)
    }

/** Floating glass that blurs the content under it, and bends it at the rim on Android 13 and later. */
@Composable
fun BackdropGlass(
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    corner: Dp = 32.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val blur = LocalMotion.current.blur && backdrop.supported
    val lens = rememberGraphicsLayer()
    var position by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier
            .onGloballyPositioned { position = it.positionInRoot() }
            .clip(RoundedCornerShape(corner))
            .drawWithCache {
                val px = corner.toPx()
                if (blur && Build.VERSION.SDK_INT >= 31) {
                    lens.renderEffect = GlassEffect.create(size, px, density).asComposeRenderEffect()
                }
                onDrawBehind {
                    if (blur) {
                        val shift = backdrop.origin - position
                        lens.record(size = IntSize(size.width.toInt(), size.height.toInt())) {
                            drawRect(Spark.Black)
                            translate(shift.x, shift.y) { drawLayer(backdrop.layer) }
                        }
                        drawLayer(lens)
                        drawRect(Spark.Graphite.copy(alpha = 0.52f))
                    } else {
                        drawRect(Spark.Graphite.copy(alpha = 0.96f))
                    }
                }
            }
            .glassFinish(corner, Spark.Neon, 1.2f),
        content = content,
    )
}

@RequiresApi(31)
private object GlassEffect {
    // Samples the picture further inward near the rim, the way a thick lens edge does.
    private const val LENS = """
        uniform shader content;
        uniform float2 size;
        uniform float radius;
        uniform float rim;
        half4 main(float2 p) {
            float2 h = size * 0.5;
            float2 q = abs(p - h) - (h - radius);
            float d = length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - radius;
            float e = clamp(1.0 + d / rim, 0.0, 1.0);
            float2 n = normalize(p - h + float2(0.001));
            half4 c = content.eval(p - n * e * e * rim * 0.9);
            c.rgb += half3(0.05 * e * e);
            return c;
        }
    """

    fun create(size: Size, corner: Float, density: Float): RenderEffect {
        val blur = RenderEffect.createBlurEffect(14f * density, 14f * density, Shader.TileMode.CLAMP)
        if (Build.VERSION.SDK_INT < 33) return blur
        return try {
            val lens = RuntimeShader(LENS).apply {
                setFloatUniform("size", size.width, size.height)
                setFloatUniform("radius", corner)
                setFloatUniform("rim", 16f * density)
            }
            RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(lens, "content"), blur)
        } catch (_: IllegalArgumentException) {
            blur // A driver that rejects the shader still gets plain blur.
        }
    }
}
