package com.runstate.mobile.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.runstate.mobile.data.local.EffortRatingScale
import com.runstate.mobile.data.local.MetricSource
import com.runstate.mobile.data.local.PreRunEnergy
import com.runstate.mobile.data.local.ReflectionBranch
import com.runstate.mobile.data.local.RunIntention
import com.runstate.mobile.data.local.TelemetryCoverage
import com.runstate.mobile.ui.theme.RunStateTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Owner-only synthetic UI. It reads no phone database and starts no provider or audio work. */
@RunWith(AndroidJUnit4::class)
class RunStyleLabTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun labIsExplicitlyGatedAndShowsTransparentLatestEvidence() {
        val rows = (1..4).map(::historyRow)
        var showLab by mutableStateOf(false)
        rule.setContent {
            RunStateTheme(darkTheme = false, dynamicColor = false) {
                RunHistoryScreen(rows, {}, { error("No generation") },
                    modifier = Modifier.systemBarsPadding(), autoPlayOnExpand = false,
                    speakerFactory = { error("No speech") }, showRunStyleLab = showLab)
            }
        }
        rule.onNodeWithTag(RUNSTYLE_LAB_TAG).assertDoesNotExist()
        rule.runOnIdle { showLab = true }
        rule.onNodeWithTag(RUNSTYLE_LAB_TAG).assertExists()
        rule.onNodeWithText("Current lead · Energy Lift").assertExists()
        rule.onNodeWithText("View latest evaluation").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Hide latest evaluation").assertExists()
        rule.onNodeWithText("Finish Energy was higher than starting Energy.", substring = true,
            useUnmergedTree = true).performScrollTo().assertExists()
        rule.onNodeWithText("Stage change · Energy Lift reached Early.", substring = true,
            useUnmergedTree = true).performScrollTo().assertExists()
    }

    @Test
    fun expandedOwnerRunShowsComparisonChecklistWithoutChangingSavedFacts() {
        val row = historyRow(1).copy(routeLabel = null, postRunEffortRating = null)
        rule.setContent {
            RunStateTheme(darkTheme = false, dynamicColor = false) {
                RunHistoryScreen(listOf(row), {}, { error("No generation") },
                    modifier = Modifier.systemBarsPadding(), autoPlayOnExpand = false,
                    speakerFactory = { error("No speech") }, showRunStyleLab = true)
            }
        }
        rule.onNodeWithTag(RUN_HISTORY_LIST_TAG)
            .performScrollToNode(hasTestTag(RUN_HISTORY_ROW_TAG_PREFIX + row.runId))
        rule.onNodeWithTag(RUN_HISTORY_ROW_TAG_PREFIX + row.runId).performClick()
        rule.onNodeWithTag(RUNSTYLE_CHECKLIST_TAG_PREFIX + row.runId).performScrollTo().assertExists()
        rule.onNodeWithText("Missing · choose before the next run").assertExists()
        rule.onNodeWithText("Current 0–10 Effort is missing", substring = true).assertExists()
        rule.onNodeWithText("Keep the exact saved reflection.").assertExists()
    }

    @Test
    fun ownerStartCanSaveRunStyleIntentionAndRouteBeforeTheRun() {
        var savedIntention: RunIntention? = null
        var savedRoute: String? = null
        rule.setContent {
            RunStateTheme(darkTheme = false, dynamicColor = false) {
                StartRunScreen(
                    selectedPreRunEnergy = PreRunEnergy.MODERATE,
                    onSelectPreRunEnergy = {},
                    onStart = {},
                    actionsEnabled = true,
                    onViewHistory = {},
                    showHistory = true,
                    showRunStyleContext = true,
                    onRunContextChanged = { intention, route ->
                        savedIntention = intention
                        savedRoute = route
                    },
                    modifier = Modifier.systemBarsPadding()
                )
            }
        }

        rule.onNodeWithTag(START_RUN_PLAN_TAG).performClick()
        rule.onNodeWithTag(START_RUN_PLAN_SHEET_TAG).assertExists()
        rule.onNodeWithTag(START_RUN_INTENTION_TAG_PREFIX + RunIntention.STEADY.name).performClick()
        rule.onNodeWithTag(START_RUN_ROUTE_LABEL_TAG).performTextReplacement("River loop")
        rule.onNodeWithTag(START_RUN_PLAN_SAVE_TAG).performClick()
        rule.runOnIdle {
            assertEquals(RunIntention.STEADY, savedIntention)
            assertEquals("River loop", savedRoute)
        }
    }

    private fun historyRow(number: Int) = RunHistoryItem(
        runId = "123e4567-e89b-12d3-a456-${number.toString().padStart(12, '0')}",
        dateLabel = "Saved run $number", metrics = null, reflectionStatus = "READY",
        reflectionText = "Keep the exact saved reflection.", energyLabel = "Feeling Good",
        isTestData = false, isGpsRun = true, metricSource = MetricSource.GPS,
        telemetryCoverage = TelemetryCoverage.COMPLETE, distanceMeters = 5_000.0,
        paceSecondsPerMeter = 0.20, officialStartEpochMillis = 1_700_000_000_000L + number * 86_400_000L,
        preRunEnergy = PreRunEnergy.LOW, energy = ReflectionBranch.FEELING_GOOD,
        energyQuestionVersion = 2, postRunEnergyQuestionVersion = 2,
        postRunEffortRating = 3, postRunEffortQuestionVersion = EffortRatingScale.FOSTER.version,
        runIntention = RunIntention.KEEP_EASY, routeLabel = "Park Loop"
    )
}
