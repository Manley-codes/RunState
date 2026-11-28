package com.runstate.mobile.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.runstate.mobile.data.local.PreRunEnergy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Synthetic viewports only; no device settings, stored runs, GPS or cloud calls. */
@RunWith(AndroidJUnit4::class)
class StartRunResponsiveLayoutTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun smallPortraitShowsEnergyStartAndNavigationWithoutScrolling() {
        showStart(width = 360.dp, height = 640.dp, name = "Avery")
        savePreview("start-responsive-360x640.png")
        assertNormalControlsFit()
    }

    @Test
    fun narrowPortraitShowsEnergyStartAndNavigationWithoutScrolling() {
        showStart(width = 320.dp, height = 600.dp)
        savePreview("start-responsive-320x600.png")
        assertNormalControlsFit()
    }

    @Test
    fun artworkRespondsToRemainingHeightAfterInsetsAndNavigation() {
        var height by mutableStateOf(900.dp)
        rule.setContent {
            // A fixed logical density makes these viewport checks independent of the test device.
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Box(Modifier.size(360.dp, height).padding(top = 24.dp, bottom = 48.dp)) {
                    StartRunScreen(
                        selectedPreRunEnergy = null, onSelectPreRunEnergy = {}, onStart = {},
                        actionsEnabled = true, onViewHistory = {}, showHistory = true,
                        runnerName = "", gpsStatusText = "GPS ready", modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        settleEntrance()
        assertNormalControlsFit()
        val tallerRing = rule.onNodeWithTag(START_AGENT_VISUALIZER_TAG).getUnclippedBoundsInRoot()
        rule.runOnIdle { height = 712.dp }
        assertNormalControlsFit()
        val shorterRing = rule.onNodeWithTag(START_AGENT_VISUALIZER_TAG).getUnclippedBoundsInRoot()
        assertTrue("The illustration yields space when the usable body shrinks", shorterRing.height < tallerRing.height)
        assertEquals(640.dp, rule.onNodeWithTag(START_RUN_SCREEN_TAG).getUnclippedBoundsInRoot().height)
    }

    @Test
    fun largeTextKeepsItsSizeAndAllActionsRemainReachableByScrolling() {
        var selected by mutableStateOf<PreRunEnergy?>(null)
        var startedWith: PreRunEnergy? = null
        var starts = 0
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                StartRunScreen(
                    selectedPreRunEnergy = selected, onSelectPreRunEnergy = { selected = it },
                    onStart = { starts++; startedWith = selected }, actionsEnabled = true,
                    onViewHistory = {}, showHistory = true, runnerName = "Avery",
                    gpsStatusText = "GPS ready", modifier = Modifier.size(320.dp, 480.dp)
                )
            }
        }
        settleEntrance()
        savePreview("start-responsive-large-text-top.png")
        val scroll = rule.onNodeWithTag(START_RUN_FALLBACK_SCROLL_TAG).fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue("Large text retains a scrollable body", scroll.maxValue() > 0f)
        val navigationBefore = rule.onNodeWithTag(START_UTILITY_ACTIONS_TAG).getUnclippedBoundsInRoot()
        listOf(START_TRAILS_BROWSE_TAG, START_OPEN_SPOTIFY_TAG, START_ENERGY_LOW_TAG,
            START_ENERGY_MODERATE_TAG, START_ENERGY_HIGH_TAG, START_RUN_BUTTON_TAG,
            START_RUN_LABEL_TAG).forEach { tag ->
            rule.onNodeWithTag(tag).performScrollTo()
            assertInsideBody(tag)
        }
        rule.onNodeWithTag(START_ENERGY_MODERATE_TAG).performScrollTo()
        savePreview("start-responsive-large-text-energy.png")
        listOf("Low", "Moderate", "High", "Running low", "Steady", "Energized").forEach { text ->
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNodeWithText(text, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertTrue("The $text label has a measured layout", layouts.isNotEmpty())
            layouts.forEach { layout ->
                assertFalse("The enlarged $text label remains readable: size=${layout.size}, " +
                    "paragraph=${layout.multiParagraph.width}x${layout.multiParagraph.height}, " +
                    "lines=${layout.lineCount}, widthOverflow=${layout.didOverflowWidth}, " +
                    "heightOverflow=${layout.didOverflowHeight}", layout.hasVisualOverflow)
                assertEquals("The user's text scale is preserved", 2f, layout.layoutInput.density.fontScale, 0f)
            }
        }
        assertEquals("Navigation stays fixed while the body scrolls", navigationBefore,
            rule.onNodeWithTag(START_UTILITY_ACTIONS_TAG).getUnclippedBoundsInRoot())
        assertTouchTargets()
        rule.onNodeWithTag(START_ENERGY_MODERATE_TAG).performClick()
        rule.onNodeWithTag(START_RUN_BUTTON_TAG).performScrollTo().performClick()
        rule.runOnIdle { assertEquals(1, starts); assertEquals(PreRunEnergy.MODERATE, startedWith) }
    }

    private fun showStart(width: Dp, height: Dp, name: String = "") {
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                StartRunScreen(
                    selectedPreRunEnergy = null, onSelectPreRunEnergy = {}, onStart = {},
                    actionsEnabled = true, onViewHistory = {}, showHistory = true,
                    runnerName = name, gpsStatusText = "GPS ready", modifier = Modifier.size(width, height)
                )
            }
        }
        settleEntrance()
    }

    private fun settleEntrance() {
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(START_ENERGY_ENTRY_DURATION_MS.toLong() + 32L)
        rule.waitForIdle()
    }

    private fun savePreview(name: String) {
        val bitmap = rule.onNodeWithTag(START_RUN_SCREEN_TAG).captureToImage().asAndroidBitmap()
        File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, name)
            .outputStream().use { output ->
                assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output))
            }
    }

    private fun assertNormalControlsFit() {
        listOf(START_TRAILS_BROWSE_TAG, START_OPEN_SPOTIFY_TAG, START_GREETING_TAG,
            START_ENERGY_LOW_TAG, START_ENERGY_MODERATE_TAG, START_ENERGY_HIGH_TAG,
            START_RUN_BUTTON_TAG, START_RUN_LABEL_TAG).forEach(::assertInsideBody)
        val scroll = rule.onNodeWithTag(START_RUN_FALLBACK_SCROLL_TAG).fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
        assertEquals("A normal short phone needs no body scrolling", 0f, scroll.maxValue(), 1f)
        val energy = rule.onNodeWithTag(START_ENERGY_CHOICES_TAG).getUnclippedBoundsInRoot()
        val start = rule.onNodeWithTag(START_RUN_BUTTON_TAG).getUnclippedBoundsInRoot()
        val label = rule.onNodeWithTag(START_RUN_LABEL_TAG).getUnclippedBoundsInRoot()
        val navigation = rule.onNodeWithTag(START_UTILITY_ACTIONS_TAG).getUnclippedBoundsInRoot()
        assertTrue("Start clears the Energy choices", start.top >= energy.bottom)
        assertTrue("The complete Start label clears navigation", label.bottom <= navigation.top)
        assertTouchTargets()
    }

    private fun assertInsideBody(tag: String) {
        val bounds = rule.onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
        val body = rule.onNodeWithTag(START_RUN_FALLBACK_SCROLL_TAG).getUnclippedBoundsInRoot()
        assertTrue("$tag must be completely visible in the body: $bounds within $body",
            bounds.left >= body.left - 1.dp && bounds.right <= body.right + 1.dp &&
                bounds.top >= body.top - 1.dp && bounds.bottom <= body.bottom + 1.dp)
    }

    private fun assertTouchTargets() {
        listOf(START_OPEN_SPOTIFY_TAG, START_RUN_BUTTON_TAG, START_OPEN_SHOES_TAG,
            START_RUN_GOAL_TAG, START_RUN_TAB_TAG, START_RUN_SETTINGS_TAG, START_HISTORY_TAG).forEach { tag ->
            val bounds = rule.onNodeWithTag(tag).assertIsEnabled().getUnclippedBoundsInRoot()
            assertTrue("$tag retains at least a 48 dp touch target", bounds.width >= 48.dp && bounds.height >= 48.dp)
        }
    }
}
