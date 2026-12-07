package com.runstate.mobile.runstyle

import com.runstate.mobile.data.local.EffortRatingScale
import com.runstate.mobile.data.local.PreRunEnergy
import com.runstate.mobile.data.local.ReflectionBranch
import com.runstate.mobile.data.local.RunIntention
import com.runstate.mobile.data.local.TelemetryCoverage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunStyleEngineTest {
    @Test
    fun `energy lift excludes a high start instead of treating the ceiling as failure`() {
        val run = input(1, pre = PreRunEnergy.HIGH, post = ReflectionBranch.POWERED_UP)
        val evidence = RunStyleEngine.analyze(listOf(run)).evaluations.getValue(run.runId)
            .evidence.getValue(RunStyleFamily.ENERGY_LIFT)

        assertFalse(evidence.opportunity)
        assertTrue(evidence.explanation.contains("no higher lift"))
    }

    @Test
    fun `missing energy is not an unsupported opportunity`() {
        val run = input(1, post = null)
        val report = RunStyleEngine.analyze(listOf(run))

        assertFalse(report.evaluations.getValue(run.runId).evidence
            .getValue(RunStyleFamily.ENERGY_LIFT).opportunity)
        assertEquals(0, report.summaries.getValue(RunStyleFamily.ENERGY_LIFT).opportunityCount)
    }

    @Test
    fun `three of four energy lifts creates an early pattern on the fourth opportunity`() {
        val runs = listOf(
            input(1), input(2), input(3),
            input(4, post = ReflectionBranch.SPENT)
        )
        val report = RunStyleEngine.analyze(runs)

        assertEquals(RunStyleStage.EARLY,
            report.summaries.getValue(RunStyleFamily.ENERGY_LIFT).stage)
        assertEquals(RunStyleStage.EARLY,
            report.evaluations.getValue(runs.last().runId).stageAdvances[RunStyleFamily.ENERGY_LIFT])
    }

    @Test
    fun `efficiency waits for two prior runs on the same route and intention`() {
        val current = input(3, effort = 2, pace = 0.18)
        val report = RunStyleEngine.analyze(listOf(input(1), input(2, route = "Other"), current))
        val evidence = report.evaluations.getValue(current.runId).evidence
            .getValue(RunStyleFamily.EFFICIENCY_GAIN)

        assertFalse(evidence.opportunity)
        assertTrue(evidence.explanation.startsWith("1 of 2"))
    }

    @Test
    fun `efficiency supports a meaningful effort drop while pace holds`() {
        val current = input(3, effort = 2, pace = 0.205)
        val report = RunStyleEngine.analyze(listOf(
            input(1, effort = 5, pace = 0.20),
            input(2, effort = 4, pace = 0.20),
            current
        ))
        val evidence = report.evaluations.getValue(current.runId).evidence
            .getValue(RunStyleFamily.EFFICIENCY_GAIN)

        assertTrue(evidence.opportunity)
        assertTrue(evidence.supported)
        assertEquals(2, evidence.comparisonRunIds.size)
    }

    @Test
    fun `tiny pace change at the same effort does not manufacture efficiency`() {
        val current = input(3, effort = 4, pace = 0.198)
        val evidence = RunStyleEngine.analyze(listOf(
            input(1, effort = 4, pace = 0.20), input(2, effort = 4, pace = 0.20), current
        )).evaluations.getValue(current.runId).evidence.getValue(RunStyleFamily.EFFICIENCY_GAIN)

        assertTrue(evidence.opportunity)
        assertFalse(evidence.supported)
    }

    @Test
    fun `intent match uses explicit trial ranges and remains separate from efficiency`() {
        val easy = input(1, intention = RunIntention.KEEP_EASY, effort = 3, route = null)
        val evidence = RunStyleEngine.analyze(listOf(easy)).evaluations.getValue(easy.runId).evidence

        assertTrue(evidence.getValue(RunStyleFamily.INTENT_MATCH).supported)
        assertFalse(evidence.getValue(RunStyleFamily.EFFICIENCY_GAIN).opportunity)
    }

    @Test
    fun `latest supporting evidence breaks an otherwise equal primary tie`() {
        val runs = listOf(
            input(1, effort = 3, route = null),
            input(2, effort = 3, route = null),
            input(3, effort = 4, route = null),
            input(4, post = ReflectionBranch.SPENT, effort = 3, route = null)
        )
        val report = RunStyleEngine.analyze(runs)

        assertEquals(RunStyleStage.EARLY,
            report.summaries.getValue(RunStyleFamily.ENERGY_LIFT).stage)
        assertEquals(RunStyleStage.EARLY,
            report.summaries.getValue(RunStyleFamily.INTENT_MATCH).stage)
        assertEquals(RunStyleFamily.INTENT_MATCH, report.primaryFamily)
    }

    @Test
    fun `a stage is not announced again after dropping and re-entering its threshold`() {
        val runs = listOf(
            input(1), input(2), input(3),
            input(4, post = ReflectionBranch.SPENT),
            input(5, post = ReflectionBranch.SPENT),
            input(6), input(7), input(8)
        )
        val report = RunStyleEngine.analyze(runs)

        assertEquals(RunStyleStage.EARLY,
            report.evaluations.getValue(runs[3].runId).stageAdvances[RunStyleFamily.ENERGY_LIFT])
        assertFalse(report.evaluations.getValue(runs.last().runId).stageAdvances
            .containsKey(RunStyleFamily.ENERGY_LIFT))
    }

    @Test
    fun `duplicate identities and non genuine runs cannot enter the report`() {
        val first = input(1)
        val duplicate = first.copy(runId = first.runId.uppercase())
        val sample = input(2).copy(genuineGpsRun = false)
        val report = RunStyleEngine.analyze(listOf(first, duplicate, sample))

        assertEquals(0, report.eligibleRunCount)
        assertTrue(report.evaluations.isEmpty())
        assertNull(report.primaryFamily)
    }

    private fun input(
        number: Int,
        pre: PreRunEnergy = PreRunEnergy.LOW,
        post: ReflectionBranch? = ReflectionBranch.FEELING_GOOD,
        effort: Int = 4,
        pace: Double = 0.20,
        intention: RunIntention = RunIntention.KEEP_EASY,
        route: String? = "Park Loop"
    ) = RunStyleInput(
        runId = "123e4567-e89b-12d3-a456-${number.toString().padStart(12, '0')}",
        officialStartEpochMillis = 1_700_000_000_000L + number * 86_400_000L,
        genuineGpsRun = true,
        telemetryCoverage = TelemetryCoverage.COMPLETE,
        distanceMeters = 5_000.0,
        paceSecondsPerMeter = pace,
        preRunEnergy = pre,
        postRunEnergy = post,
        energyQuestionVersion = 2,
        postRunEnergyQuestionVersion = 2,
        effortRating = effort,
        effortQuestionVersion = EffortRatingScale.FOSTER.version,
        intention = intention,
        routeLabel = route
    )
}
