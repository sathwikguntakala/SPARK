package com.spark.optimizer.ui.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

/**
 * Seconds of visible time, driven by the display's own frame callbacks so it follows 60, 90 or 120 Hz.
 * Read it only while drawing: then each tick redraws a canvas and recomposes nothing.
 * It stops when the screen is not resumed, and stays still with reduced motion.
 *
 * [maxRate] caps slow ambient movement, where extra frames cost battery and show nothing new.
 */
@Composable
fun rememberSparkClock(maxRate: Int = 60): FloatState {
    val time = remember { mutableFloatStateOf(START) }
    val reduced = LocalMotion.current.reduced
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(reduced, owner) {
        if (reduced) return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Half a millisecond of slack, or a 60 Hz display would skip every other frame.
            val minGap = 1_000_000_000L / maxRate - 500_000L
            var last = withFrameNanos { it }
            while (true) {
                withFrameNanos { now ->
                    if (now - last >= minGap) {
                        // A long pause must not make the picture jump.
                        time.floatValue += ((now - last) / 1e9f).coerceAtMost(0.1f)
                        last = now
                    }
                }
            }
        }
    }
    return time
}

/** A settled pose, so the still version with reduced motion looks composed. */
private const val START = 7.3f
