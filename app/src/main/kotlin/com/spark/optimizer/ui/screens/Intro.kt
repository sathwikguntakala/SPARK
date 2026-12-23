package com.spark.optimizer.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spark.core.tweak.Access
import com.spark.optimizer.R
import com.spark.optimizer.ui.design.GhostButton
import com.spark.optimizer.ui.design.GlassPanel
import com.spark.optimizer.ui.design.LocalMotion
import com.spark.optimizer.ui.design.Note
import com.spark.optimizer.ui.design.Page
import com.spark.optimizer.ui.design.PrimaryButton
import com.spark.optimizer.ui.design.Spark
import com.spark.optimizer.ui.design.SparkIcon
import kotlinx.coroutines.launch

/** Short brand moment on a cold start. It loads nothing and claims nothing; a tap skips it. */
@Composable
fun SplashScreen(onDone: () -> Unit) {
    val p = remember { Animatable(0f) }
    val reduced = LocalMotion.current.reduced
    LaunchedEffect(Unit) {
        if (reduced) p.snapTo(1f) else p.animateTo(1f, tween(1100, easing = FastOutSlowInEasing))
        onDone()
    }
    Box(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Skip", onClick = onDone)
            .drawBehind {
                val v = p.value
                val base = size.minDimension
                for (i in 0..3) {
                    val r = base * (0.19f + i * 0.055f)
                    drawArc(
                        (if (i % 2 == 0) Spark.Neon else Spark.Emerald).copy(alpha = (0.95f - i * 0.22f) * v),
                        -90f + i * 70f + v * 140f * (if (i % 2 == 0) 1 else -1), 320f * v * (1f - i * 0.12f), false,
                        Offset(center.x - r, center.y - r), Size(r * 2, r * 2), style = Stroke((3.2f - i * 0.6f).dp.toPx(), cap = StrokeCap.Round),
                    )
                }
            },
        Alignment.Center,
    ) {
        SparkIcon(R.drawable.spark_mark, tint = Color.Unspecified, size = 150.dp)
        Column(
            Modifier.align(Alignment.BottomCenter).systemBarsPadding().padding(bottom = 72.dp).graphicsLayer { alpha = p.value },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("SPARK", style = MaterialTheme.typography.displaySmall, letterSpacing = 10.sp)
            Text("UNLOCK YOUR DEVICE'S REAL POTENTIAL.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium, color = Spark.Grey, letterSpacing = 1.2.sp)
        }
    }
}

private data class IntroPage(val icon: Int, val title: String, val body: String, val points: List<String>)

private val INTRO = listOf(
    IntroPage(
        R.drawable.ic_gauge, "Set your phone up for the game",
        "Pick a game and a profile. SPARK applies the settings you approve, opens the game, and puts everything back afterwards.",
        listOf("Works with any installed game", "Each game keeps its own profile", "Every change is checked after it is made"),
    ),
    IntroPage(
        R.drawable.ic_activity, "Only real readings",
        "Every number on the instruments comes from Android. When a device does not share a reading, SPARK shows it as unavailable.",
        listOf("No invented scores", "No promised FPS gains", "Android's heat protection always stays on"),
    ),
    IntroPage(
        R.drawable.ic_shield_check, "You approve every change",
        "Basic settings need normal Android permissions. Advanced ones use Shizuku, a separate app you start yourself. It is optional.",
        listOf("Fixed list of approved operations", "Nothing leaves your device", "Restore at any time"),
    ),
)

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val pager = rememberPagerState { INTRO.size }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().systemBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(pager, Modifier.weight(1f)) { n ->
            val page = INTRO[n]
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp)
                    .graphicsLayer {
                        val off = (pager.currentPage - n) + pager.currentPageOffsetFraction
                        alpha = 1f - kotlin.math.abs(off) * 0.6f
                        translationX = off * size.width * 0.18f
                    },
                Arrangement.Center,
            ) {
                Box(
                    Modifier.size(112.dp).drawBehind {
                        drawArc(Spark.Neon, -200f, 250f, false, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                        val g = 12.dp.toPx()
                        drawArc(Spark.Emerald.copy(alpha = 0.6f), 20f, 210f, false, Offset(g, g), Size(size.width - 2 * g, size.height - 2 * g), style = Stroke(1.dp.toPx(), cap = StrokeCap.Round))
                    },
                    Alignment.Center,
                ) { SparkIcon(page.icon, size = 38.dp) }
                Text(page.title, Modifier.padding(top = 32.dp).widthIn(max = 420.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                Text(page.body, Modifier.padding(top = 12.dp).widthIn(max = 480.dp), style = MaterialTheme.typography.bodyLarge, color = Spark.Grey)
                Spacer(Modifier.height(24.dp))
                page.points.forEach {
                    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        SparkIcon(R.drawable.ic_check, tint = Spark.Neon, size = 18.dp)
                        Text(it, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
        Row(Modifier.padding(20.dp), Arrangement.spacedBy(6.dp)) {
            INTRO.indices.forEach { i ->
                Box(Modifier.size(if (i == pager.currentPage) 28.dp else 10.dp, 3.dp).drawBehind {
                    drawRect(if (i == pager.currentPage) Spark.Neon else Color.White.copy(alpha = 0.2f))
                })
            }
        }
        val last = pager.currentPage == INTRO.lastIndex
        PrimaryButton(
            if (last) "Set up permissions" else "Next",
            { if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
            Modifier.padding(horizontal = 24.dp).widthIn(max = 480.dp).fillMaxWidth(),
        )
        // The space stays, so the main button does not move on the last page.
        Box(Modifier.height(72.dp), Alignment.Center) { if (!last) GhostButton("Skip", onDone, tint = Spark.Grey) }
    }
}

data class PermissionItem(
    val icon: Int, val title: String, val purpose: String, val granted: Boolean, val action: String, val onRequest: () -> Unit,
)

@Composable
fun PermissionScreen(items: List<PermissionItem>, onBack: (() -> Unit)?, onContinue: (() -> Unit)?) = Page(
    "Permissions", onBack,
) {
    item { Note("All of these are optional. Features that need a missing permission say so and stay off.") }
    items(items.size) { i ->
        val it = items[i]
        GlassPanel(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SparkIcon(it.icon, tint = if (it.granted) Spark.Neon else Spark.White)
                Text(it.title, Modifier.weight(1f).padding(horizontal = 14.dp), style = MaterialTheme.typography.titleMedium)
                if (it.granted) {
                    SparkIcon(R.drawable.ic_check, tint = Spark.Neon, size = 18.dp)
                    Text("Allowed", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium, color = Spark.Neon)
                }
            }
            Note(it.purpose, Modifier.padding(top = 8.dp))
            if (!it.granted) GhostButton(it.action, it.onRequest, Modifier.padding(top = 14.dp))
        }
    }
    if (onContinue != null) item {
        PrimaryButton("Open the cockpit", onContinue, Modifier.fillMaxWidth().padding(top = 8.dp))
        Text(
            "You can change these later in Settings.", Modifier.fillMaxWidth().padding(top = 12.dp),
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, color = Spark.Grey,
        )
    }
}

val Access.icon get() = when (this) {
    Access.NONE -> R.drawable.ic_check
    Access.WRITE_SETTINGS -> R.drawable.ic_sliders_horizontal
    Access.NOTIFICATION_POLICY -> R.drawable.ic_bell_off
    Access.SHIZUKU -> R.drawable.ic_shield_check
}
