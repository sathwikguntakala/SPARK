package com.spark.optimizer

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spark.optimizer.data.SparkSettings
import com.spark.optimizer.ui.SparkRoot
import com.spark.optimizer.ui.design.SparkTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val container get() = (application as SparkApp).container
    private val settings = MutableStateFlow<SparkSettings?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        lifecycleScope.launch { container.settings.flow.collect { settings.value = it } }
        // Hold the system splash only until the preferences are read.
        splash.setKeepOnScreenCondition { settings.value == null }

        setContent {
            val s by settings.collectAsStateWithLifecycle()
            val current = s ?: return@setContent
            LaunchedEffect(current.highRefresh) { preferRefreshRate(current.highRefresh) }
            SparkTheme(current.reducedMotion, current.glassBlur) {
                SparkRoot(container, onboarded = current.onboarded)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Shizuku access can be granted or taken away while SPARK is in the background.
        container.shizuku.refresh()
    }

    /** Asks for the fastest mode the display itself lists at the current resolution. Android has the last word. */
    @Suppress("DEPRECATION")
    private fun preferRefreshRate(high: Boolean) {
        val d = if (Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay
        val now = d?.mode ?: return
        val best = d.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
            .maxByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = if (high) best.modeId else 0 }
    }
}
