package com.spark.optimizer.ui.design

import android.provider.Settings
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.spark.optimizer.R

object Spark {
    val Black = Color(0xFF000000)
    val Graphite = Color(0xFF101310)
    val Neon = Color(0xFF39FF75)
    val Emerald = Color(0xFF00C853)
    val White = Color(0xFFF2F5F2)
    val Grey = Color(0xFF858B86)
    /** Reserved for heat and failures, so colour keeps its meaning. */
    val Amber = Color(0xFFFFB84D)
    val Red = Color(0xFFFF6257)

    val Saira = FontFamily(
        Font(R.font.saira_light, FontWeight.Light),
        Font(R.font.saira_regular, FontWeight.Normal),
        Font(R.font.saira_medium, FontWeight.Medium),
        Font(R.font.saira_semibold, FontWeight.SemiBold),
    )
}

private fun style(size: Int, line: Int, weight: FontWeight, spacing: Float = 0f) = TextStyle(
    fontFamily = Spark.Saira, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp,
    letterSpacing = spacing.sp, fontFeatureSettings = "tnum",
)

private val SparkType = Typography(
    displayLarge = style(64, 64, FontWeight.Light, -1f),
    displayMedium = style(44, 48, FontWeight.Light, -0.5f),
    displaySmall = style(32, 36, FontWeight.Light),
    headlineMedium = style(28, 34, FontWeight.Normal),
    headlineSmall = style(22, 28, FontWeight.Medium),
    titleMedium = style(17, 23, FontWeight.Medium),
    titleSmall = style(15, 20, FontWeight.Medium),
    bodyLarge = style(16, 24, FontWeight.Normal),
    bodyMedium = style(14, 21, FontWeight.Normal, 0.1f),
    bodySmall = style(13, 18, FontWeight.Normal, 0.1f),
    labelLarge = style(16, 20, FontWeight.SemiBold, 0.2f),
    labelMedium = style(13, 16, FontWeight.Medium, 0.2f),
    labelSmall = style(12, 16, FontWeight.Medium, 0.2f),
)

private val SparkColors: ColorScheme = darkColorScheme(
    primary = Spark.Neon, onPrimary = Spark.Black, secondary = Spark.Emerald, onSecondary = Spark.Black,
    background = Spark.Black, onBackground = Spark.White, surface = Spark.Black, onSurface = Spark.White,
    surfaceVariant = Spark.Graphite, onSurfaceVariant = Spark.Grey, error = Spark.Red, outline = Color(0xFF2A302B),
    surfaceContainer = Spark.Graphite, surfaceContainerHigh = Spark.Graphite, surfaceContainerLow = Spark.Graphite,
)

data class Motion(val reduced: Boolean, val blur: Boolean)

val LocalMotion = staticCompositionLocalOf { Motion(reduced = false, blur = true) }

@Composable
fun SparkTheme(reducedMotion: Boolean = false, blur: Boolean = true, content: @Composable () -> Unit) {
    val context = LocalContext.current
    // "Remove animations" in the system's accessibility settings also counts.
    val systemReduced = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    CompositionLocalProvider(LocalMotion provides Motion(reducedMotion || systemReduced, blur)) {
        MaterialTheme(colorScheme = SparkColors, typography = SparkType) {
            CompositionLocalProvider(LocalContentColor provides Spark.White, content = content)
        }
    }
}
