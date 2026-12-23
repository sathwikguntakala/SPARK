package com.spark.optimizer.ui.design

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.spark.core.metric.Metric
import com.spark.optimizer.R

val NavBarSpace = 96.dp

/** Page frame: heading, optional back button, and content kept clear of bars and cut-outs. */
@Composable
fun Page(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    bottomSpace: Dp = 24.dp,
    footer: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val bars = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = if (onBack == null) 20.dp else 8.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) IconAction(R.drawable.ic_chevron_left, "Back", onBack)
                Text(
                    title, Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                actions()
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = if (footer != null) 20.dp else bottomSpace + bars),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
            if (footer != null) Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 14.dp + bars)) { footer() }
        }
    }
}

/** Fades content out under the system navigation buttons, which are drawn without a background. */
@Composable
fun BottomFade(modifier: Modifier = Modifier) {
    val bars = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(
        modifier.fillMaxWidth().height(bars + 28.dp)
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.55f to Spark.Black.copy(alpha = 0.9f), 1f to Spark.Black)),
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier.padding(top = 10.dp).semantics { heading() },
    style = MaterialTheme.typography.titleMedium, color = Spark.White,
)

@Composable
fun Note(text: String, modifier: Modifier = Modifier, color: Color = Spark.Grey) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = color)

@Composable
fun SparkIcon(@DrawableRes id: Int, modifier: Modifier = Modifier, tint: Color = Spark.White, size: Dp = 22.dp, label: String? = null) =
    Icon(painterResource(id), label, modifier.size(size), tint)

@Composable
fun IconAction(@DrawableRes id: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Spark.White) = Box(
    modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
    Alignment.Center,
) { SparkIcon(id, tint = tint, label = label) }

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, @DrawableRes icon: Int? = null) {
    val source = remember { MutableInteractionSource() }
    val bg by animateColorAsState(if (enabled) Spark.Neon else Color(0xFF1B211C), label = "button")
    val fg = if (enabled) Spark.Black else Spark.Grey
    Row(
        modifier.pressDepth(source)
            .heightIn(min = 54.dp).clip(RoundedCornerShape(27.dp)).background(bg)
            .clickable(source, null, enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        if (icon != null) SparkIcon(icon, tint = fg, size = 20.dp)
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg)
    }
}

@Composable
fun GhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Spark.White, @DrawableRes icon: Int? = null) {
    val source = remember { MutableInteractionSource() }
    Row(
        modifier.pressDepth(source).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
            .border(1.dp, tint.copy(alpha = 0.32f), RoundedCornerShape(24.dp))
            .clickable(source, null, role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        if (icon != null) SparkIcon(icon, tint = tint, size = 18.dp)
        Text(text, style = MaterialTheme.typography.labelLarge, color = tint)
    }
}

@Composable
fun SparkSwitch(checked: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val x by animateDpAsState(if (checked) 22.dp else 3.dp, spring(dampingRatio = 0.6f, stiffness = 700f), label = "thumb")
    val track by animateColorAsState(if (checked) Spark.Emerald.copy(alpha = 0.45f) else Color(0xFF1A1F1B), label = "track")
    Box(
        modifier.size(48.dp, 28.dp).clip(CircleShape).background(track)
            .border(1.dp, if (checked) Spark.Neon.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.16f), CircleShape),
    ) {
        Box(
            Modifier.offset { IntOffset(x.roundToPx(), 3.dp.roundToPx()) }.size(22.dp).clip(CircleShape)
                .background(if (!enabled) Spark.Grey.copy(alpha = 0.5f) else if (checked) Spark.Neon else Spark.Grey),
        )
    }
}

@Composable
fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, detail: String? = null, enabled: Boolean = true) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp)
        .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(end = 16.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = if (enabled) Spark.White else Spark.Grey)
        if (detail != null) Note(detail, Modifier.padding(top = 2.dp))
    }
    SparkSwitch(checked, enabled = enabled)
}

@Composable
fun LinkRow(title: String, onClick: () -> Unit, detail: String? = null, @DrawableRes icon: Int? = null, value: String? = null, external: Boolean = false) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (icon != null) { SparkIcon(icon, tint = Spark.Neon); Spacer(Modifier.width(14.dp)) }
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        if (detail != null) Note(detail, Modifier.padding(top = 2.dp))
    }
    if (value != null) Text(value, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleSmall, color = Spark.Grey)
    SparkIcon(if (external) R.drawable.ic_external_link else R.drawable.ic_chevron_right, Modifier.padding(start = 10.dp), Spark.Grey, 18.dp)
}

@Composable
fun Hairline(modifier: Modifier = Modifier) = Box(
    modifier.fillMaxWidth().height(1.dp).background(
        Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.13f), Color.White.copy(alpha = 0.03f))),
    ),
)

/** Number that rolls to its new value. Only this text recomposes while it moves. */
@Composable
fun AnimatedNumber(value: Float, format: (Float) -> String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Spark.White) {
    val v by animateFloatAsState(value, spring(dampingRatio = 1f, stiffness = 120f), label = "number")
    Text(format(v), modifier, color, style = style, maxLines = 1, softWrap = false)
}

/** Label with its reading. An unavailable reading says so, and never shows a number. */
@Composable
fun <T> Reading(
    label: String,
    metric: Metric<T>,
    modifier: Modifier = Modifier,
    color: Color = Spark.White,
    showReason: Boolean = true,
    format: (T) -> String,
) = Column(modifier) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = Spark.Grey)
    when (metric) {
        is Metric.Available -> Text(format(metric.value), style = MaterialTheme.typography.headlineSmall, color = color, maxLines = 1)
        is Metric.Unavailable -> {
            Text("Unavailable", style = MaterialTheme.typography.titleSmall, color = Spark.Grey, modifier = Modifier.padding(top = 4.dp))
            if (showReason) Note(metric.reason, Modifier.padding(top = 2.dp))
        }
    }
}

/** 270 degree instrument dial. */
@Composable
fun Dial(
    fraction: Float?,
    description: String,
    modifier: Modifier = Modifier,
    color: Color = Spark.Neon,
    content: @Composable () -> Unit,
) {
    val f by animateFloatAsState((fraction ?: 0f).coerceIn(0f, 1f), spring(dampingRatio = 0.72f, stiffness = 110f), label = "dial")
    Box(
        modifier.aspectRatio(1f).semantics { contentDescription = description }.drawWithCache {
            val w = size.width * 0.034f
            val inset = w * 2.2f
            val box = Size(size.width - inset * 2, size.height - inset * 2)
            val at = Offset(inset, inset)
            val glow = Brush.radialGradient(listOf(color.copy(alpha = 0.13f), Color.Transparent))
            onDrawBehind {
                drawCircle(glow)
                if (fraction == null) {
                    for (n in 0 until 45) drawArc(Color.White.copy(alpha = 0.18f), 135f + n * 6f, 1.8f, false, at, box, style = Stroke(w * 0.5f))
                } else {
                    // Ticks light up as the needle passes them.
                    val m = w * 3.0f
                    val tickBox = Size(size.width - m * 4, size.height - m * 4)
                    for (n in 0..45) {
                        val lit = n / 45f <= f
                        drawArc(
                            if (lit) color.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.12f),
                            135f + n * 6f - 0.4f, 0.8f, false, Offset(m * 2, m * 2), tickBox, style = Stroke(w * if (n % 5 == 0) 1.7f else 0.9f),
                        )
                    }
                    drawArc(Color.White.copy(alpha = 0.08f), 135f, 270f, false, at, box, style = Stroke(w, cap = StrokeCap.Round))
                    if (f > 0.002f) {
                        drawArc(color.copy(alpha = 0.14f), 135f, 270f * f, false, at, box, style = Stroke(w * 2.8f, cap = StrokeCap.Round))
                        drawArc(color, 135f, 270f * f, false, at, box, style = Stroke(w, cap = StrokeCap.Round))
                    }
                }
            }
        },
        Alignment.Center,
    ) { content() }
}

/** Live trace of recent samples on a fixed scale, so its height means the same thing at any moment. */
@Composable
fun Trace(values: List<Float>, min: Float, max: Float, description: String, modifier: Modifier = Modifier, color: Color = Spark.Neon, slots: Int = 60) = Box(
    modifier.semantics { contentDescription = description }.drawWithCache {
        val step = size.width / (slots - 1)
        val span = (max - min).coerceAtLeast(0.001f)
        val line = Path()
        val area = Path()
        val start = size.width - (values.size - 1).coerceAtLeast(0) * step
        values.forEachIndexed { i, v ->
            val x = start + i * step
            val y = size.height * (1 - ((v - min) / span).coerceIn(0f, 1f))
            if (i == 0) { line.moveTo(x, y); area.moveTo(x, size.height); area.lineTo(x, y) } else { line.lineTo(x, y); area.lineTo(x, y) }
        }
        if (values.isNotEmpty()) { area.lineTo(size.width, size.height); area.close() }
        val fill = Brush.verticalGradient(listOf(color.copy(alpha = 0.24f), Color.Transparent))
        onDrawBehind {
            for (n in 0..4) {
                val y = size.height * n / 4
                drawLine(Color.White.copy(alpha = 0.06f), Offset(0f, y), Offset(size.width, y))
            }
            if (values.size > 1) {
                drawPath(area, fill)
                drawPath(line, color, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    },
)

@Composable
fun AppIcon(pkg: String, load: suspend (String) -> ImageBitmap?, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    val icon by produceState<ImageBitmap?>(null, pkg) { value = load(pkg) }
    Box(modifier.size(size).clip(RoundedCornerShape(size * 0.24f)).background(Color(0xFF151A16))) {
        icon?.let { Image(it, null, Modifier.fillMaxSize()) }
    }
}

@Composable
fun StatusLine(@DrawableRes icon: Int, text: String, tint: Color, modifier: Modifier = Modifier) = Row(modifier, verticalAlignment = Alignment.Top) {
    SparkIcon(icon, Modifier.padding(top = 1.dp), tint, 18.dp)
    Text(text, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium, color = Spark.White)
}

@Composable
fun Meter(fraction: Float, modifier: Modifier = Modifier, color: Color = Spark.Neon) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), spring(stiffness = 120f), label = "meter")
    Box(
        modifier.fillMaxWidth().height(4.dp).drawBehind {
            val y = size.height / 2
            drawLine(Color.White.copy(alpha = 0.09f), Offset(0f, y), Offset(size.width, y), size.height, StrokeCap.Round)
            if (f > 0.005f) drawLine(color, Offset(0f, y), Offset(size.width * f, y), size.height, StrokeCap.Round)
        },
    )
}
