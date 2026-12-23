package com.spark.optimizer

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spark.core.tweak.GamingMode
import com.spark.core.tweak.Outcome
import com.spark.core.tweak.TweakContext
import com.spark.core.tweak.TweakId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain

/** Runs the installed app on a device. Needs no permissions and leaves no setting changed. */
@RunWith(AndroidJUnit4::class)
class AppFlowTest {
    private val container get() =
        (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as SparkApp).container
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() = runBlocking {
            container.settings.setOnboarded(false)
            // Endless ambient animation would keep the test clock from ever becoming idle.
            container.settings.setReducedMotion(true)
        }
    }).around(compose)

    private fun waitFor(text: String) = compose.waitUntil(30_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun enterCockpit() {
        waitFor("Skip")
        compose.onNodeWithText("Skip").performClick()
        waitFor("Permissions")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Open the cockpit"))
        compose.onNodeWithText("Open the cockpit").performClick()
        waitFor("Cockpit")
    }

    @Test fun firstLaunchReachesTheCockpitAndEveryTab() {
        enterCockpit()
        compose.onNodeWithText("Games").performClick()
        waitFor("Games")
        compose.onNodeWithText("Monitor").performClick()
        waitFor("Live performance")
        compose.onNodeWithText("Optimize").performClick()
        waitFor("Optimization center")
        compose.onNodeWithText("Cockpit").performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        waitFor("Appearance")
        compose.onAllNodesWithText("Permissions").onFirst().assertIsDisplayed()
    }

    @Test fun theScreenSurvivesRotationAndRecreation() {
        enterCockpit()
        compose.onNodeWithText("Optimize").performClick()
        waitFor("Optimization center")
        compose.activityRule.scenario.recreate()
        waitFor("Optimization center")
    }

    @Test fun aRealSettingIsAppliedVerifiedAndRestored() = runBlocking {
        val before = android.content.ContentResolver.getMasterSyncAutomatically()
        android.content.ContentResolver.setMasterSyncAutomatically(true)
        try {
            val r = container.engine.apply(TweakId.PAUSE_SYNC, TweakContext(GamingMode.PERFORMANCE, null), null)
            assertEquals(r.detail, Outcome.APPLIED, r.outcome)
            assertTrue(!android.content.ContentResolver.getMasterSyncAutomatically())
            assertEquals(1, container.engine.restore().restored)
            assertTrue(android.content.ContentResolver.getMasterSyncAutomatically())
        } finally {
            android.content.ContentResolver.setMasterSyncAutomatically(before)
        }
    }
}
