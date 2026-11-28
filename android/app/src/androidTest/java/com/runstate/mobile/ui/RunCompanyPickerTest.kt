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
import com.runstate.mobile.data.local.MetricSource
import com.runstate.mobile.data.local.PreRunEnergy
import com.runstate.mobile.data.local.ReflectionBranch
import com.runstate.mobile.data.local.RunCompany
import com.runstate.mobile.ui.theme.RunStateTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic local UI: no saved phone data, audio or provider work. */
@RunWith(AndroidJUnit4::class)
class RunCompanyPickerTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun optionalCompanyRequiresATapAndCanBeCleared() {
        var selected by mutableStateOf<RunCompany?>(null)
        val changes = mutableListOf<RunCompany?>()
        rule.setContent {
            RunStateTheme(darkTheme = false, dynamicColor = false) {
                RunCompanySelectionDialog(selected, {}, { selected = it; changes += it })
            }
        }
        rule.runOnIdle { assertNull(selected); assertTrue(changes.isEmpty()) }
        rule.onNodeWithTag("runCompanyClear").assertIsSelected()
        rule.onNodeWithTag("runCompanyChoice:PARTNER").performScrollTo().performClick()
        rule.onNodeWithTag("runCompanyChoice:PARTNER").assertIsSelected()
        rule.onNodeWithTag("runCompanyClear").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(listOf(RunCompany.PARTNER, null), changes); assertNull(selected) }
    }

    @Test
    fun historyCorrectionAndClearKeepTheSameReflectionWithoutAudioOrGeneration() {
        var row by mutableStateOf(historyRow(1))
        val changes = mutableListOf<RunCompany?>()
        rule.setContent {
            RunStateTheme(darkTheme = false, dynamicColor = false) {
                RunHistoryScreen(listOf(row), {}, { error("No generation") },
                    modifier = Modifier.systemBarsPadding(), autoPlayOnExpand = false,
                    speakerFactory = { error("No speech") },
                    onSelectCompany = { id, company ->
                        assertEquals(row.runId, id); changes += company; row = row.copy(runCompany = company)
                    })
            }
        }
        rule.onNodeWithTag(RUN_HISTORY_ROW_TAG_PREFIX + row.runId).performScrollTo().performClick()
        rule.onNodeWithTag("runHistoryCompany:" + row.runId).performScrollTo().performClick()
        rule.onNodeWithTag("runCompanyChoice:GROUP").performScrollTo().performClick()
        rule.onNodeWithTag("runHistoryCompany:" + row.runId).performScrollTo().assertTextEquals("COMPANY · With a group")
        rule.onNodeWithTag("runHistoryCompany:" + row.runId).performClick()
        rule.onNodeWithTag("runCompanyClear").performScrollTo().performClick()
        rule.onNodeWithTag("runHistoryCompany:" + row.runId).assertTextEquals("COMPANY +")
        rule.onNodeWithTag(RUN_HISTORY_REFLECTION_TAG_PREFIX + row.runId).assertTextEquals("Keep the exact saved reflection.")
        rule.runOnIdle { assertEquals(listOf(RunCompany.GROUP, null), changes) }
    }

    @Test
    fun pendingCompanySaveDisablesOtherRowsUntilTheWriteFinishes() {
        val first = historyRow(1)
        val second = historyRow(2)
        var savingRunId by mutableStateOf<String?>(null)
        val changes = mutableListOf<Pair<String, RunCompany?>>()
        rule.setContent {
            RunStateTheme(darkTheme = false, dynamicColor = false) {
                RunHistoryScreen(listOf(first, second), {}, { error("No generation") },
                    modifier = Modifier.systemBarsPadding(), autoPlayOnExpand = false,
                    speakerFactory = { error("No speech") }, companySavingRunId = savingRunId,
                    onSelectCompany = { id, company -> changes += id to company; savingRunId = id })
            }
        }
        rule.onNodeWithTag(RUN_HISTORY_LIST_TAG).performScrollToNode(hasTestTag(RUN_HISTORY_ROW_TAG_PREFIX + first.runId))
        rule.onNodeWithTag(RUN_HISTORY_ROW_TAG_PREFIX + first.runId).performClick()
        rule.onNodeWithTag("runHistoryCompany:" + first.runId).performScrollTo().performClick()
        rule.onNodeWithTag("runCompanyChoice:PARTNER").performScrollTo().performClick()
        rule.onNodeWithTag("runHistoryCompany:" + first.runId).assertIsNotEnabled()
        rule.onNodeWithText("Saving company…").assertExists()

        // The root admits only one company write at a time. A second row must not offer
        // a choice that would close its picker and then be silently rejected by that guard.
        rule.onNodeWithTag(RUN_HISTORY_LIST_TAG).performScrollToNode(hasTestTag(RUN_HISTORY_ROW_TAG_PREFIX + second.runId))
        rule.onNodeWithTag(RUN_HISTORY_ROW_TAG_PREFIX + second.runId).performClick()
        rule.onNodeWithTag("runHistoryCompany:" + second.runId).performScrollTo()
            .assertIsNotEnabled().performTouchInput { click() }
        rule.onNodeWithTag("runCompanyDialog").assertDoesNotExist()
        rule.onNodeWithText("Saving company…").assertDoesNotExist()
        rule.runOnIdle { assertEquals(listOf(first.runId to RunCompany.PARTNER), changes) }

        rule.runOnIdle { savingRunId = null }
        rule.onNodeWithTag("runHistoryCompany:" + second.runId).assertIsEnabled().performClick()
        // An already open picker must also honor a write that becomes pending elsewhere.
        rule.runOnIdle { savingRunId = first.runId }
        rule.onNodeWithTag("runCompanyChoice:GROUP").performScrollTo()
            .assertIsNotEnabled().performTouchInput { click() }
        rule.onNodeWithTag("runCompanyClear").assertIsNotEnabled()
        rule.runOnIdle { assertEquals(listOf(first.runId to RunCompany.PARTNER), changes) }
        rule.runOnIdle { savingRunId = null }
        rule.onNodeWithTag("runCompanyChoice:GROUP").assertIsEnabled().performClick()
        rule.runOnIdle {
            assertEquals(listOf(first.runId to RunCompany.PARTNER, second.runId to RunCompany.GROUP), changes)
        }
    }

    @Test
    fun companyEnergyEvidenceShowsCountsAndMissingCoverage() {
        val rows = (1..3).map { historyRow(it).copy(runCompany = RunCompany.SOLO) } + historyRow(4)
        rule.setContent {
            RunStateTheme(darkTheme = false, dynamicColor = false) {
                RunnerEnergyEvidenceSheet(runnerEnergyFoundationFor(rows), {})
            }
        }
        rule.onNodeWithText("Company & Energy").performScrollTo().assertExists()
        rule.onNodeWithText("3 of 4 recent runs have company recorded.")
            .assertExists()
        rule.onNodeWithTag("runnerEnergyCompany:SOLO").performScrollTo().assertExists()
        rule.onNodeWithText("Reported finishes: Spent 0 · Feeling Good 3 · Powered Up 0.").assertExists()
    }

    private fun historyRow(number: Int) = RunHistoryItem(
        runId = "123e4567-e89b-12d3-a456-${number.toString().padStart(12, '0')}",
        dateLabel = "Saved run $number", metrics = null, reflectionStatus = "READY",
        reflectionText = "Keep the exact saved reflection.", energyLabel = "Feeling Good",
        isTestData = false, isGpsRun = true, metricSource = MetricSource.GPS,
        preRunEnergy = PreRunEnergy.LOW, energy = ReflectionBranch.FEELING_GOOD,
        energyQuestionVersion = 2, postRunEnergyQuestionVersion = 2)
}
