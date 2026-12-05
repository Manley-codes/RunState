package com.runstate.mobile.location

import com.runstate.mobile.data.local.DistanceUnit
import com.runstate.mobile.data.local.MetricSource
import com.runstate.mobile.data.local.RunEntity
import com.runstate.mobile.data.local.RunLocationPointEntity
import com.runstate.mobile.data.local.RunTrackingMode
import com.runstate.mobile.data.local.RunTransitionEntity
import com.runstate.mobile.data.local.RunTransitionType
import com.runstate.mobile.data.local.StoredRunState
import com.runstate.mobile.data.local.TelemetryCoverage
import com.runstate.mobile.run.RunTimingMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsCoverageEvaluatorTest {
    @Test
    fun `field shaped acquisition and four recovered outliers no longer erase whole run pace`() {
        val points = recoveringRoute(6_102L..1_884_102L, mapOf(
            306_102L to GpsSampleStatus.REJECTED_IMPLAUSIBLE_JUMP,
            606_102L to GpsSampleStatus.REJECTED_INACCURATE,
            906_102L to GpsSampleStatus.REJECTED_INACCURATE,
            1_206_102L to GpsSampleStatus.REJECTED_IMPLAUSIBLE_JUMP
        ))
        assertEquals(TelemetryCoverage.COMPLETE, assess(
            run = paused(1_885_439L), transitions = listOf(pause(1_885_439L)),
            points = points, nowOffset = 1_926_644L
        ))
    }

    @Test
    fun `brief quality rejection requires a new unchanged distance anchor before recovery`() {
        val points = recoveringRoute(1_000L..199_000L,
            mapOf(100_000L to GpsSampleStatus.REJECTED_INACCURATE))
        assertEquals(TelemetryCoverage.PARTIAL, assess(run = running(), transitions = emptyList(),
            points = points.filter { offset(it) <= 100_000L }, nowOffset = 100_000L))
        assertEquals(TelemetryCoverage.COMPLETE, assess(run = running(), transitions = emptyList(),
            points = points.filter { offset(it) <= 101_000L }, nowOffset = 101_000L))
        assertEquals(TelemetryCoverage.PARTIAL, assess(run = running(), transitions = emptyList(),
            points = points.filter { offset(it) <= 101_000L }.map { if (offset(it) == 101_000L)
                it.copy(cumulativeDistanceMeters = it.cumulativeDistanceMeters!! + 30.0) else it },
            nowOffset = 101_000L))
    }

    @Test
    fun `duplicate rejected fix does not poison recovery but newer out of order evidence does`() {
        val points = recoveringRoute(1_000L..199_000L,
            mapOf(100_000L to GpsSampleStatus.REJECTED_INACCURATE))
        fun duplicate(offset: Long) = insertRejected(points, 100, offset,
            GpsSampleStatus.REJECTED_OUT_OF_ORDER.name)
        assertEquals(TelemetryCoverage.COMPLETE, assess(run = running(), transitions = emptyList(),
            points = duplicate(100_000L), nowOffset = 200_000L))
        assertEquals(TelemetryCoverage.PARTIAL, assess(run = running(), transitions = emptyList(),
            points = duplicate(100_001L), nowOffset = 200_000L))
    }

    @Test
    fun `brief recovery cannot conceal excessive or unbounded missing movement`() {
        fun burst(end: Long) = recoveringRoute(1_000L..399_000L,
            (100_000L..end step 1_000L).associateWith { GpsSampleStatus.REJECTED_INACCURATE })
        fun coverage(points: List<RunLocationPointEntity>) = assess(
            run = paused(400_000L), transitions = listOf(pause(400_000L)),
            points = points, nowOffset = 410_000L)
        assertEquals(TelemetryCoverage.COMPLETE, coverage(burst(113_000L)))
        assertEquals(TelemetryCoverage.PARTIAL, coverage(burst(114_000L)))
        val frequent = recoveringRoute(1_000L..399_000L,
            (20_000L..380_000L step 20_000L).associateWith { GpsSampleStatus.REJECTED_INACCURATE })
        assertEquals(TelemetryCoverage.PARTIAL, coverage(frequent))
        val unclosed = recoveringRoute(1_000L..399_000L,
            mapOf(399_000L to GpsSampleStatus.REJECTED_IMPLAUSIBLE_JUMP))
        assertEquals(TelemetryCoverage.PARTIAL, coverage(unclosed))
    }

    @Test
    fun `recovery never excuses invalid stale clock or unknown evidence`() {
        val points = recoveringRoute(1_000L..199_000L,
            mapOf(100_000L to GpsSampleStatus.REJECTED_INACCURATE))
        listOf(GpsSampleStatus.REJECTED_STALE.name, GpsSampleStatus.REJECTED_INVALID.name,
            "MOCK", "UNKNOWN_REASON").forEach { reason ->
            assertEquals(reason, TelemetryCoverage.PARTIAL, assess(run = running(), transitions = emptyList(),
                points = points.map { if (offset(it) == 100_000L) it.copy(rejectionReason = reason) else it },
                nowOffset = 200_000L))
        }
        assertEquals(TelemetryCoverage.PARTIAL, assess(run = running(), transitions = emptyList(),
            points = points.map { if (offset(it) == 100_000L)
                it.copy(observedAtEpochMillis = it.observedAtEpochMillis + 2_001L) else it },
            nowOffset = 200_000L))
    }

    @Test
    fun `continuous live and paused recordings certify the same coverage`() {
        val points = route(1_000L..59_000L)
        assertEquals(TelemetryCoverage.COMPLETE, assess(points = points))
        assertEquals(TelemetryCoverage.COMPLETE, assess(
            run = running(), transitions = emptyList(), points = points, nowOffset = 60_000L
        ))
    }

    @Test
    fun `stationary accurate observations preserve continuity without adding distance`() {
        val points = route(1_000L..59_000L, stationaryOffsets = (20_000L..40_000L step 1_000L).toSet())
        assertEquals(TelemetryCoverage.COMPLETE, assess(points = points))
        assertEquals(74.0, points.last().cumulativeDistanceMeters!!, 0.0)
        assertEquals(21, points.count { it.rejectionReason == GpsSampleStatus.IGNORED_WITHIN_ACCURACY.name })
    }

    @Test
    fun `no measured distance remains unavailable even with a good anchor`() {
        assertEquals(TelemetryCoverage.UNAVAILABLE, assess(points = emptyList()))
        assertEquals(TelemetryCoverage.UNAVAILABLE, assess(points = route(1_000L..1_000L)))
        val stationary = route(1_000L..59_000L, stationaryOffsets = (2_000L..59_000L step 1_000L).toSet())
        assertEquals(TelemetryCoverage.UNAVAILABLE, assess(points = stationary))
    }

    @Test
    fun `zero or inconsistent cumulative measurements cannot be certified`() {
        val points = route(1_000L..59_000L)
        val zero = points.take(2).mapIndexed { index, point ->
            if (index == 0) point else point.copy(segmentDistanceMeters = 0.0, cumulativeDistanceMeters = 0.0)
        }
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = zero))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = points.mapIndexed { index, point ->
            if (index == 20) point.copy(cumulativeDistanceMeters = point.cumulativeDistanceMeters!! + 10.0) else point
        }))
    }

    @Test
    fun `legacy timing incomplete lifecycle and missing current timing cannot certify coverage`() {
        assertEquals(TelemetryCoverage.PARTIAL, assess(run = paused().copy(
            startElapsedRealtimeMillis = null, timingSessionId = null)))
        assertEquals(TelemetryCoverage.PARTIAL, assess(run = paused().copy(transitionHistoryComplete = null)))
        assertEquals(TelemetryCoverage.PARTIAL, assess(transitions = listOf(pause().copy(
            elapsedRealtimeMillis = null, timingSessionId = null))))
        assertEquals(TelemetryCoverage.PARTIAL, GpsCoverageEvaluator.assess(
            paused(), listOf(pause()), route(1_000L..59_000L), EPOCH + 70_000L, null))
    }

    @Test
    fun `process change and explicit recovered running gap stay partial even when paused`() {
        assertEquals(TelemetryCoverage.PARTIAL, assess(currentSession = OTHER_SESSION))
        assertEquals(TelemetryCoverage.PARTIAL, assess(transitions = listOf(pause().copy(timingSessionId = OTHER_SESSION))))
        assertEquals(TelemetryCoverage.PARTIAL, GpsCoverageEvaluator.assess(
            paused(), listOf(pause()), route(1_000L..59_000L), EPOCH + 70_000L,
            mark(70_000L), recoveredRunningGap = true))
    }

    @Test
    fun `completed verdicts are frozen and never promoted from later evaluation`() {
        val completed = paused().copy(
            state = StoredRunState.COMPLETED,
            finishEpochMillis = EPOCH + 70_000L,
            finalDistanceMeters = 116.0,
            metricSource = MetricSource.GPS,
            telemetryCoverage = TelemetryCoverage.PARTIAL,
            displayDistanceUnit = DistanceUnit.MILES
        )
        assertEquals(TelemetryCoverage.PARTIAL, assess(run = completed))
        assertEquals(TelemetryCoverage.PARTIAL, assess(run = completed,
            points = route(1_000L..59_000L).map {
                it.copy(observedAtEpochMillis = it.observedAtEpochMillis + 1_033L)
            }))
        assertEquals(TelemetryCoverage.COMPLETE, assess(
            run = completed.copy(telemetryCoverage = TelemetryCoverage.COMPLETE),
            transitions = emptyList(), points = emptyList(), currentSession = OTHER_SESSION
        ))
    }

    @Test
    fun `acquisition and final tail must each fit fifteen seconds and the total budget`() {
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = route(6_000L..59_000L)))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = route(1_000L..54_000L)))
        val longPause = paused(500_000L)
        assertEquals(TelemetryCoverage.COMPLETE, assess(
            run = longPause, transitions = listOf(pause(500_000L)),
            points = route(15_000L..499_000L), nowOffset = 510_000L
        ))
        assertEquals(TelemetryCoverage.PARTIAL, assess(
            run = longPause, transitions = listOf(pause(500_000L)),
            points = route(15_001L..499_001L), nowOffset = 510_000L
        ))
        assertEquals(TelemetryCoverage.COMPLETE, assess(
            run = longPause, transitions = listOf(pause(500_000L)),
            points = route(1_000L..485_000L), nowOffset = 510_000L
        ))
        assertEquals(TelemetryCoverage.PARTIAL, assess(
            run = longPause, transitions = listOf(pause(500_000L)),
            points = route(999L..484_999L), nowOffset = 510_000L
        ))
    }

    @Test
    fun `small individual edges still cannot exceed five percent in total`() {
        assertEquals(TelemetryCoverage.COMPLETE, assess(points = route(1_000L..58_000L)))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = route(2_000L..58_000L)))
    }

    @Test
    fun `inaccurate acquisition before the first anchor uses the existing start edge allowance`() {
        listOf<Float?>(null, 0f, 26f).forEach { accuracy ->
            assertEquals("accuracy $accuracy", TelemetryCoverage.COMPLETE, assess(points =
                prependInaccurate(route(2_000L..59_000L), 1_000L, accuracy)))
        }
    }

    @Test
    fun `inaccurate acquisition cannot extend the fifteen second or total edge limits`() {
        assertEquals(TelemetryCoverage.COMPLETE, assess(
            run = paused(500_000L), transitions = listOf(pause(500_000L)),
            points = prependInaccurate(route(15_000L..499_000L), 4_000L), nowOffset = 510_000L
        ))
        assertEquals(TelemetryCoverage.PARTIAL, assess(
            run = paused(500_000L), transitions = listOf(pause(500_000L)),
            points = prependInaccurate(route(15_001L..499_001L), 4_000L), nowOffset = 510_000L
        ))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points =
            prependInaccurate(route(2_000L..58_000L), 1_000L)))
    }

    @Test
    fun `only actual inaccurate initial acquisition qualifies for the edge exception`() {
        val reasons = listOf(
            GpsSampleStatus.REJECTED_STALE.name, GpsSampleStatus.REJECTED_INVALID.name,
            GpsSampleStatus.REJECTED_IMPLAUSIBLE_JUMP.name, GpsSampleStatus.REJECTED_OUT_OF_ORDER.name,
            "CROSSES_CHECKPOINT", "BEFORE_CHECKPOINT", "NOT_RUNNING", "MOCK", "UNKNOWN_REASON"
        )
        reasons.forEach { reason ->
            val points = prependInaccurate(route(2_000L..59_000L), 1_000L).mapIndexed { index, point ->
                if (index == 0) point.copy(rejectionReason = reason) else point
            }
            assertEquals(reason, TelemetryCoverage.PARTIAL, assess(points = points))
        }
        assertEquals(TelemetryCoverage.PARTIAL, assess(points =
            prependInaccurate(route(2_000L..59_000L), 1_000L, accuracy = 5f)))
    }

    @Test
    fun `initial acquisition clock must agree with the eventual fixed anchor reference`() {
        fun points(inaccurateBias: Long, acceptedBias: Long) =
            prependInaccurate(route(2_000L..59_000L), 1_000L).mapIndexed { index, point ->
                point.copy(observedAtEpochMillis = point.observedAtEpochMillis +
                    if (index == 0) inaccurateBias else acceptedBias)
            }
        assertEquals(TelemetryCoverage.COMPLETE, assess(points = points(1_500L, 500L)))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = points(1_501L, 500L)))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = points(2_001L, 1_001L)))
        assertEquals(TelemetryCoverage.COMPLETE, assess(points = points(-1_500L, -500L)))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = points(-1_501L, -500L)))
    }

    @Test
    fun `initial inaccurate samples cannot reorder source time or replace missing distance`() {
        val points = prependInaccurate(route(2_000L..59_000L), 1_000L)
        val reversed = (listOf(points.first().copy(observationKey = "newer-inaccurate",
            elapsedRealtimeNanos = (MONO + 1_500L) * 1_000_000L,
            observedAtEpochMillis = EPOCH + 1_500L)) + points)
            .mapIndexed { index, point -> point.copy(sequenceNumber = index + 1) }
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = reversed))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points =
            prependInaccurate(route(2_000L..59_000L), 2_001L)))
        assertEquals(TelemetryCoverage.UNAVAILABLE, assess(points =
            prependInaccurate(route(2_000L..2_000L), 1_000L)))
    }

    @Test
    fun `recovery requires a fresh anchor and resumed acquisition counts against its edge`() {
        val interior = insertRejected(route(1_000L..59_000L), 2, 2_500L,
            GpsSampleStatus.REJECTED_INACCURATE.name).map {
            if (it.rejectionReason == GpsSampleStatus.REJECTED_INACCURATE.name)
                it.copy(horizontalAccuracyMeters = 26f) else it
        }
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = interior))
        val resumed = insertRejected(route(1_000L..59_000L, 92_000L..149_000L), 59,
            91_000L, GpsSampleStatus.REJECTED_INACCURATE.name).map {
            if (it.rejectionReason == GpsSampleStatus.REJECTED_INACCURATE.name)
                it.copy(horizontalAccuracyMeters = 26f) else it
        }
        assertEquals(TelemetryCoverage.COMPLETE, assess(
            run = paused(150_000L), transitions = listOf(pause(), resume(90_000L, 2), pause(150_000L, 3)),
            points = resumed, nowOffset = 160_000L
        ))
    }

    @Test
    fun `pause time is excluded and each resumed interval begins at its own anchor`() {
        val transitions = listOf(pause(), resume(90_000L, 2), pause(150_000L, 3))
        val points = route(1_000L..59_000L, 91_000L..149_000L)
        assertEquals(TelemetryCoverage.COMPLETE, assess(
            run = paused(150_000L), transitions = transitions, points = points,
            nowOffset = 3_600_000L
        ))
        // A late rejected callback from the intentionally paused gap contributes nothing.
        assertEquals(TelemetryCoverage.COMPLETE, assess(
            run = paused(150_000L), transitions = transitions,
            points = insertRejected(points, 59, 75_000L, "NOT_RUNNING"), nowOffset = 160_000L
        ))
    }

    @Test
    fun `fix observed eighty milliseconds before Pause but stored afterward stays unmeasured tail`() {
        // December 4 field shape: source clock is about one second ahead of the phone,
        // while monotonic evidence places the rejected callback just before final Pause.
        val points = insertRejected(route(1_000L..59_000L), 59, 60_000L, "NOT_RUNNING")
            .map { it.copy(observedAtEpochMillis = it.observedAtEpochMillis + 1_097L) }
        val run = paused(60_080L)
        val transitions = listOf(pause(60_080L))
        assertEquals(TelemetryCoverage.COMPLETE, assess(
            run = run, transitions = transitions, points = points, nowOffset = 70_000L))
        assertEquals(116.0, points[58].cumulativeDistanceMeters!!, 0.0)
        assertEquals(null, points.last().segmentDistanceMeters)
        assertEquals(null, points.last().cumulativeDistanceMeters)

        // The fix applies to future assessments, never to a previously frozen verdict.
        assertEquals(TelemetryCoverage.PARTIAL, assess(
            run = run.copy(state = StoredRunState.COMPLETED, finishEpochMillis = EPOCH + 70_000L,
                finalDistanceMeters = 116.0, metricSource = MetricSource.GPS,
                telemetryCoverage = TelemetryCoverage.PARTIAL, displayDistanceUnit = DistanceUnit.MILES),
            transitions = transitions, points = points))
    }

    @Test
    fun `late pause callback does not obstruct a separately anchored resumed interval`() {
        val points = insertRejected(route(1_000L..59_000L, 91_000L..149_000L),
            59, 59_920L, "NOT_RUNNING")
        assertEquals(TelemetryCoverage.COMPLETE, assess(
            run = paused(150_000L), transitions = listOf(pause(), resume(90_000L, 2), pause(150_000L, 3)),
            points = points, nowOffset = 160_000L))
        assertEquals(232.0, points.last().cumulativeDistanceMeters!!, 0.0)
    }

    @Test
    fun `pause callback exception requires saved boundary timing and ownership`() {
        val points = insertRejected(route(1_000L..59_000L), 59, 59_920L, "NOT_RUNNING")
        val rejected = points.last()
        val invalid = listOf(
            rejected.copy(observedAtEpochMillis = rejected.observedAtEpochMillis + 1_001L),
            rejected.copy(elapsedRealtimeNanos = null),
            rejected.copy(runId = OTHER_RUN),
            rejected.copy(sequenceNumber = rejected.sequenceNumber + 1)
        )
        invalid.forEach { point ->
            assertEquals(TelemetryCoverage.PARTIAL, assess(points = points.dropLast(1) + point))
        }
        assertEquals(TelemetryCoverage.PARTIAL, assess(
            run = running(), transitions = emptyList(), points = points, nowOffset = 60_000L))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = points,
            transitions = listOf(pause().copy(timingSessionId = OTHER_SESSION))))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = points,
            transitions = listOf(pause().copy(elapsedRealtimeMillis = null, timingSessionId = null))))
    }

    @Test
    fun `pause callback allowance is one source second and never excuses an interior rejection`() {
        val beforeBoundary = route(1_000L..58_000L)
        assertEquals(TelemetryCoverage.COMPLETE, assess(points = insertRejected(
            beforeBoundary, beforeBoundary.size, 59_000L, "NOT_RUNNING")))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = insertRejected(
            beforeBoundary, beforeBoundary.size, 58_999L, "NOT_RUNNING")))
        // Even inside the one-second window, a later accepted point makes this an interior hole.
        val earlier = route(1_000L..59_000L)
        val continued = earlier + earlier.last().copy(sequenceNumber = 60,
            observationKey = "continued-before-pause", observedAtEpochMillis = EPOCH + 59_950L,
            elapsedRealtimeNanos = (MONO + 59_950L) * 1_000_000L,
            segmentDistanceMeters = 2.0, cumulativeDistanceMeters = 118.0)
        assertEquals(TelemetryCoverage.COMPLETE, assess(points = continued))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = insertRejected(
            continued, 59, 59_920L, "NOT_RUNNING")))
        listOf("BEFORE_CHECKPOINT", "CROSSES_CHECKPOINT", GpsSampleStatus.REJECTED_NOT_RUNNING.name)
            .forEach { reason ->
                assertEquals(reason, TelemetryCoverage.PARTIAL, assess(points = insertRejected(
                    route(1_000L..59_000L), 59, 59_920L, reason)))
            }
    }

    @Test
    fun `rejected pause tail cannot supply missing coverage or close an unrecovered gap`() {
        // The rejected point cannot move the last usable fix forward to shrink the tail.
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = insertRejected(
            route(1_000L..57_000L), 57, 59_920L, "NOT_RUNNING")))
        assertEquals(TelemetryCoverage.PARTIAL, assess(
            run = paused(400_000L), transitions = listOf(pause(400_000L)),
            points = insertRejected(route(1_000L..384_000L), 384, 399_920L, "NOT_RUNNING"),
            nowOffset = 410_000L))
        val unrecovered = recoveringRoute(1_000L..59_000L,
            mapOf(59_000L to GpsSampleStatus.REJECTED_IMPLAUSIBLE_JUMP))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = insertRejected(
            unrecovered, unrecovered.size, 59_920L, "NOT_RUNNING")))
    }

    @Test
    fun `one uncovered resumed interval prevents full run certification`() {
        assertEquals(TelemetryCoverage.PARTIAL, assess(
            run = paused(150_000L),
            transitions = listOf(pause(), resume(90_000L, 2), pause(150_000L, 3)),
            points = route(1_000L..59_000L), nowOffset = 160_000L
        ))
    }

    @Test
    fun `interior source gap and unexpected anchor never become complete`() {
        val points = route(1_000L..59_000L)
        val gap = points.filterNot { offset(it) in 20_000L..40_000L }
            .mapIndexed { index, point -> point.copy(
                sequenceNumber = index + 1,
                cumulativeDistanceMeters = if (index == 0) null else index * 2.0
            ) }
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = gap))
        val newAnchor = points.mapIndexed { index, point ->
            if (index == 20) point.copy(segmentDistanceMeters = null) else point
        }
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = newAnchor))
    }

    @Test
    fun `the interior gap limit uses source time and includes exactly fifteen seconds`() {
        fun withGapThrough(end: Long) = route(1_000L..59_000L)
            .filterNot { offset(it) in 20_000L..end }
            .mapIndexed { index, point -> point.copy(
                sequenceNumber = index + 1,
                cumulativeDistanceMeters = if (index == 0) null else index * 2.0
            ) }
        assertEquals(TelemetryCoverage.COMPLETE, assess(points = withGapThrough(33_000L)))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = withGapThrough(34_000L)))
    }

    @Test
    fun `bad accuracy stale implausible and durable checkpoint rejection break coverage`() {
        val reasons = listOf(
            GpsSampleStatus.REJECTED_INACCURATE.name, GpsSampleStatus.REJECTED_STALE.name,
            GpsSampleStatus.REJECTED_IMPLAUSIBLE_JUMP.name, GpsSampleStatus.REJECTED_INVALID.name,
            "CROSSES_CHECKPOINT", "BEFORE_CHECKPOINT", "NOT_RUNNING", "UNKNOWN_REASON"
        )
        reasons.forEach { reason ->
            assertEquals(reason, TelemetryCoverage.PARTIAL, assess(points = insertRejected(
                route(1_000L..59_000L), 20, 20_500L, reason)))
        }
    }

    @Test
    fun `true delayed and duplicate callbacks neither damage coverage nor extend its tail`() {
        listOf(GpsSampleStatus.REJECTED_OUT_OF_ORDER.name, "OUT_OF_ORDER").forEach { reason ->
            assertEquals(TelemetryCoverage.COMPLETE, assess(points = insertRejected(
                route(1_000L..59_000L), 30, 15_000L, reason)))
            assertEquals(TelemetryCoverage.COMPLETE, assess(points = insertRejected(
                route(1_000L..59_000L), 30, 30_000L, reason)))
            assertEquals(TelemetryCoverage.PARTIAL, assess(points = insertRejected(
                route(1_000L..53_000L), 53, 15_000L, reason)))
        }
    }

    @Test
    fun `an epoch out of order rejection with newer monotonic time is not a harmless duplicate`() {
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = insertRejected(
            route(1_000L..59_000L), 30, 30_500L, "OUT_OF_ORDER")))
    }

    @Test
    fun `lifecycle clock disagreement beyond allowance prevents certification`() {
        val within = pause().copy(occurredAtEpochMillis = EPOCH + 60_250L)
        assertEquals(TelemetryCoverage.COMPLETE, assess(
            run = paused().copy(lastCheckpointEpochMillis = within.occurredAtEpochMillis),
            transitions = listOf(within)
        ))
        val beyond = pause().copy(occurredAtEpochMillis = EPOCH + 60_251L)
        assertEquals(TelemetryCoverage.PARTIAL, assess(
            run = paused().copy(lastCheckpointEpochMillis = beyond.occurredAtEpochMillis),
            transitions = listOf(beyond)
        ))
        assertEquals(TelemetryCoverage.PARTIAL, GpsCoverageEvaluator.assess(
            paused(), listOf(pause()), route(1_000L..59_000L), EPOCH + 70_251L, mark(70_000L)))
        assertEquals(TelemetryCoverage.PARTIAL, GpsCoverageEvaluator.assess(
            paused(), listOf(pause()), route(1_000L..59_000L), EPOCH + 69_749L, mark(70_000L)))
    }

    @Test
    fun `per boundary tolerances cannot accumulate into inaccurate active duration`() {
        val transitions = listOf(
            pause().copy(occurredAtEpochMillis = EPOCH + 60_250L),
            resume(90_000L, 2).copy(occurredAtEpochMillis = EPOCH + 89_750L),
            pause(150_000L, 3).copy(occurredAtEpochMillis = EPOCH + 150_250L)
        )
        assertEquals(TelemetryCoverage.PARTIAL, assess(
            run = paused(150_000L).copy(lastCheckpointEpochMillis = EPOCH + 150_250L),
            transitions = transitions, points = route(1_000L..59_000L, 91_000L..149_000L),
            nowOffset = 160_000L
        ))
    }

    @Test
    fun `source epoch clock tolerance is explicit and does not replace monotonic ordering`() {
        val points = route(1_000L..59_000L)
        assertEquals(TelemetryCoverage.COMPLETE, assess(points = points.mapIndexed { index, point ->
            if (index == 20) point.copy(observedAtEpochMillis = point.observedAtEpochMillis + 1_000L) else point
        }))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = points.mapIndexed { index, point ->
            if (index == 20) point.copy(observedAtEpochMillis = point.observedAtEpochMillis + 1_001L) else point
        }))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = points.mapIndexed { index, point ->
            if (index == 20) point.copy(elapsedRealtimeNanos = 0L) else point
        }))
    }

    @Test
    fun `stable measured source offset profile certifies by monotonic running boundaries`() {
        val pauseOffset = 1_082_839L
        val points = route(950L..1_081_950L,
            stationaryOffsets = (200_950L..400_950L step 1_000L).toSet())
            .mapIndexed { index, point ->
                val sourceOffset = if (index == 0 || index == 1_081) 1_033L else
                    1_022L + index % 13
                point.copy(observedAtEpochMillis = point.observedAtEpochMillis + sourceOffset)
            }
        assertEquals(1_082, points.size)
        // The source epoch appears after Pause, but the source monotonic time is still Running.
        assertTrue(points.last().observedAtEpochMillis > EPOCH + pauseOffset)
        assertTrue(points.last().elapsedRealtimeNanos!! / 1_000_000L < MONO + pauseOffset)
        assertEquals(TelemetryCoverage.COMPLETE, assess(
            run = paused(pauseOffset), transitions = listOf(pause(pauseOffset)),
            points = points, nowOffset = 1_097_154L
        ))
        assertEquals(TelemetryCoverage.COMPLETE, assess(
            run = running(), transitions = emptyList(), points = points, nowOffset = pauseOffset
        ))
    }

    @Test
    fun `bounded constant source offsets work in either direction including the absolute limit`() {
        listOf(-2_000L, -1_500L, -1_033L, 1_033L, 1_500L, 2_000L).forEach { sourceOffset ->
            assertEquals("offset $sourceOffset", TelemetryCoverage.COMPLETE, assess(
                run = paused(120_000L), transitions = listOf(pause(120_000L)),
                points = route(3_000L..119_000L).map {
                    it.copy(observedAtEpochMillis = it.observedAtEpochMillis + sourceOffset)
                }, nowOffset = 130_000L
            ))
        }
    }

    @Test
    fun `absolute source offset remains bounded at both the first anchor and later fixes`() {
        listOf(-1L, 1L).forEach { sign ->
            listOf(true, false).forEach { excessiveAtStart ->
                val points = route(3_000L..119_000L).mapIndexed { index, point ->
                    val offset = if (excessiveAtStart || index == 30) 2_001L else 1_500L
                    point.copy(observedAtEpochMillis = point.observedAtEpochMillis + sign * offset)
                }
                assertEquals("sign $sign, first $excessiveAtStart", TelemetryCoverage.PARTIAL, assess(
                    run = paused(120_000L), transitions = listOf(pause(120_000L)),
                    points = points, nowOffset = 130_000L
                ))
            }
        }
    }

    @Test
    fun `residual source clock jumps are checked against the fixed first anchor`() {
        listOf(-1L, 1L).forEach { sign ->
            listOf(1_000L, 1_001L).forEach { drift ->
                val points = route(1_000L..59_000L).mapIndexed { index, point ->
                    val offset = sign * (-500L + if (index >= 30) drift else 0L)
                    point.copy(observedAtEpochMillis = point.observedAtEpochMillis + offset)
                }
                assertEquals("sign $sign, drift $drift",
                    if (drift == 1_000L) TelemetryCoverage.COMPLETE else TelemetryCoverage.PARTIAL,
                    assess(points = points))
            }
        }
    }

    @Test
    fun `small successive source clock changes cannot gradually rebase the reference`() {
        val points = route(1_000L..59_000L).mapIndexed { index, point ->
            point.copy(observedAtEpochMillis = point.observedAtEpochMillis - 500L + index * 20L)
        }
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = points))
    }

    @Test
    fun `pause resume preserves the original source clock reference`() {
        val transitions = listOf(pause(), resume(90_000L, 2), pause(150_000L, 3))
        val route = route(1_000L..59_000L, 91_000L..149_000L)
        assertEquals(TelemetryCoverage.COMPLETE, assess(
            run = paused(150_000L), transitions = transitions,
            points = route.map { it.copy(observedAtEpochMillis = it.observedAtEpochMillis + 1_033L) },
            nowOffset = 160_000L
        ))
        assertEquals(TelemetryCoverage.PARTIAL, assess(
            run = paused(150_000L), transitions = transitions,
            points = route.map {
                val sourceOffset = if (offset(it) < 90_000L) -600L else 600L
                it.copy(observedAtEpochMillis = it.observedAtEpochMillis + sourceOffset)
            }, nowOffset = 160_000L
        ))
    }

    @Test
    fun `calibration preserves delayed callback guards and cannot repair missing running edges`() {
        val delayed = insertRejected(route(1_000L..59_000L), 30, 15_000L, "OUT_OF_ORDER")
            .map { it.copy(observedAtEpochMillis = it.observedAtEpochMillis + 1_033L) }
        assertEquals(TelemetryCoverage.COMPLETE, assess(points = delayed))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = route(6_000L..59_000L).map {
            it.copy(observedAtEpochMillis = it.observedAtEpochMillis + 1_033L)
        }))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = route(1_000L..54_000L).map {
            it.copy(observedAtEpochMillis = it.observedAtEpochMillis + 1_033L)
        }))
    }

    @Test
    fun `missing point timing wrong ownership and broken sequences fail closed`() {
        val points = route(1_000L..59_000L)
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = points.mapIndexed { index, point ->
            if (index == 20) point.copy(elapsedRealtimeNanos = null) else point
        }))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = points.mapIndexed { index, point ->
            if (index == 20) point.copy(runId = OTHER_RUN) else point
        }))
        assertEquals(TelemetryCoverage.PARTIAL, assess(points = points.filterIndexed { index, _ -> index != 20 }))
        assertEquals(TelemetryCoverage.PARTIAL, assess(transitions = listOf(pause().copy(runId = OTHER_RUN))))
        assertEquals(TelemetryCoverage.PARTIAL, assess(transitions = listOf(pause().copy(sequenceNumber = 2))))
        assertEquals(TelemetryCoverage.PARTIAL, assess(transitions = listOf(pause().copy(transitionType = RunTransitionType.RESUME))))
    }

    @Test
    fun `monotonic lifecycle reversal and checkpoint mismatch stay partial`() {
        assertEquals(TelemetryCoverage.PARTIAL, assess(transitions = listOf(pause().copy(elapsedRealtimeMillis = MONO - 1L))))
        assertEquals(TelemetryCoverage.PARTIAL, assess(run = paused().copy(lastCheckpointEpochMillis = EPOCH + 59_000L)))
        assertEquals(TelemetryCoverage.PARTIAL, assess(nowOffset = 59_000L))
    }

    private fun recoveringRoute(
        range: LongRange,
        rejected: Map<Long, GpsSampleStatus>
    ): List<RunLocationPointEntity> {
        var cumulative = 0.0
        var needsAnchor = true
        return route(range).map { point ->
            val reason = rejected[offset(point)]
            if (reason != null) {
                needsAnchor = true
                point.copy(acceptedForDistance = false, rejectionReason = reason.name,
                    horizontalAccuracyMeters = if (reason == GpsSampleStatus.REJECTED_INACCURATE) 40f else 0.5f,
                    segmentDistanceMeters = null, cumulativeDistanceMeters = null)
            } else {
                val segment = if (needsAnchor) null else 2.0
                needsAnchor = false
                cumulative += segment ?: 0.0
                point.copy(segmentDistanceMeters = segment,
                    cumulativeDistanceMeters = cumulative.takeIf { it > 0.0 })
            }
        }
    }

    private fun assess(
        run: RunEntity = paused(),
        transitions: List<RunTransitionEntity> = listOf(pause()),
        points: List<RunLocationPointEntity> = route(1_000L..59_000L),
        nowOffset: Long = 70_000L,
        currentSession: String = SESSION
    ) = GpsCoverageEvaluator.assess(run, transitions, points, EPOCH + nowOffset, mark(nowOffset, currentSession))

    private fun running() = RunEntity(
        runId = RUN,
        state = StoredRunState.RUNNING,
        officialStartEpochMillis = EPOCH,
        startTimezoneId = "America/Chicago",
        lastCheckpointEpochMillis = EPOCH,
        transitionHistoryComplete = true,
        trackingMode = RunTrackingMode.GPS,
        startElapsedRealtimeMillis = MONO,
        timingSessionId = SESSION
    )

    private fun paused(offset: Long = 60_000L) = running().copy(
        state = StoredRunState.PAUSED, lastCheckpointEpochMillis = EPOCH + offset)

    private fun pause(offset: Long = 60_000L, sequence: Int = 1) = RunTransitionEntity(
        RUN, sequence, RunTransitionType.PAUSE, EPOCH + offset, MONO + offset, SESSION)

    private fun resume(offset: Long, sequence: Int) = RunTransitionEntity(
        RUN, sequence, RunTransitionType.RESUME, EPOCH + offset, MONO + offset, SESSION)

    private fun mark(offset: Long, session: String = SESSION) = RunTimingMark(MONO + offset, session)

    private fun route(
        vararg ranges: LongRange,
        stationaryOffsets: Set<Long> = emptySet()
    ): List<RunLocationPointEntity> {
        var cumulative = 0.0
        val points = mutableListOf<RunLocationPointEntity>()
        ranges.forEach { range ->
            (range step 1_000L).forEachIndexed { index, offset ->
                val stationary = offset in stationaryOffsets
                val segment = if (index == 0 || stationary) null else 2.0
                if (segment != null) cumulative += segment
                points.add(RunLocationPointEntity(
                    runId = RUN,
                    sequenceNumber = points.size + 1,
                    observationKey = "fix-$offset",
                    observedAtEpochMillis = EPOCH + offset,
                    elapsedRealtimeNanos = (MONO + offset) * 1_000_000L,
                    latitude = 0.0,
                    longitude = cumulative / 111_195.0,
                    horizontalAccuracyMeters = 0.5f,
                    altitudeMeters = null,
                    speedMetersPerSecond = null,
                    bearingDegrees = null,
                    acceptedForDistance = !stationary,
                    rejectionReason = if (stationary) GpsSampleStatus.IGNORED_WITHIN_ACCURACY.name else null,
                    segmentDistanceMeters = segment,
                    cumulativeDistanceMeters = if (stationary || cumulative == 0.0) null else cumulative
                ))
            }
        }
        return points
    }

    private fun insertRejected(
        points: List<RunLocationPointEntity>, index: Int, offset: Long, reason: String
    ): List<RunLocationPointEntity> {
        val rejected = points.first().copy(
            observationKey = "rejected-$index-$offset-$reason",
            observedAtEpochMillis = EPOCH + offset,
            elapsedRealtimeNanos = (MONO + offset) * 1_000_000L,
            acceptedForDistance = false,
            rejectionReason = reason,
            segmentDistanceMeters = null,
            cumulativeDistanceMeters = null
        )
        return (points.take(index) + rejected + points.drop(index))
            .mapIndexed { position, point -> point.copy(sequenceNumber = position + 1) }
    }

    private fun prependInaccurate(
        points: List<RunLocationPointEntity>, offset: Long, accuracy: Float? = 26f
    ) = insertRejected(points, 0, offset, GpsSampleStatus.REJECTED_INACCURATE.name)
        .mapIndexed { index, point -> if (index == 0) point.copy(horizontalAccuracyMeters = accuracy) else point }

    private fun offset(point: RunLocationPointEntity) = point.observedAtEpochMillis - EPOCH

    companion object {
        private const val RUN = "0f6a2c1e-9d43-4b7a-9c21-7b5e8a4d1f30"
        private const val OTHER_RUN = "ef6a2c1e-9d43-4b7a-9c21-7b5e8a4d1f30"
        private const val SESSION = "120e2c1e-9d43-4b7a-9c21-7b5e8a4d1f30"
        private const val OTHER_SESSION = "220e2c1e-9d43-4b7a-9c21-7b5e8a4d1f30"
        private const val EPOCH = 1_800_000_000_000L
        private const val MONO = 100_000L
    }
}
