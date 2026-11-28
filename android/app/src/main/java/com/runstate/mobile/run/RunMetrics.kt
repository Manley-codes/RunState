package com.runstate.mobile.run

import com.runstate.mobile.data.local.DistanceUnit
import com.runstate.mobile.data.local.MetricSource
import com.runstate.mobile.data.local.TelemetryCoverage
import com.runstate.mobile.settings.DistanceAnnouncementCadence
import kotlin.math.floor
import kotlin.math.roundToLong

/**
 * One read-only metric answer for the run this process currently owns.
 *
 * This is deliberately smaller than a stored run. No UUID, Room entity, session owner or
 * exception crosses the coordinator boundary. Live values are derived from the durable
 * timeline; completed distance is the value frozen by the completion transaction.
 *
 * [activeMillis], [distanceMeters] and [paceSecondsPerMeter] are nullable because a
 * migrated run can have an honest gap in its transition history. Null means unavailable,
 * never zero.
 */
internal data class RunMetrics(
    val elapsedMillis: Long,
    val activeMillis: Long?,
    val distanceMeters: Double?,
    val paceSecondsPerMeter: Double?,
    val displayUnit: DistanceUnit,
    val source: MetricSource?,
    val coverage: TelemetryCoverage,
    /** Live average since the latest mile boundary, unavailable while evidence is insufficient. */
    val currentMilePaceSecondsPerMeter: Double? = null
) {
    init {
        require(elapsedMillis >= 0L) {
            "Elapsed duration cannot be negative: $elapsedMillis."
        }
        require(activeMillis == null || activeMillis in 0L..elapsedMillis) {
            "Active duration must be null or between zero and elapsed duration: " +
                "$activeMillis of $elapsedMillis."
        }
        require(distanceMeters == null || (distanceMeters.isFinite() && distanceMeters >= 0.0)) {
            "Distance must be null or a finite, non-negative value: $distanceMeters."
        }
        require(
            paceSecondsPerMeter == null ||
                (paceSecondsPerMeter.isFinite() && paceSecondsPerMeter > 0.0)
        ) {
            "Average pace must be null or a finite, positive value: $paceSecondsPerMeter."
        }
        require(paceSecondsPerMeter == null || (activeMillis != null && distanceMeters != null)) {
            "Average pace requires both active duration and distance."
        }
        require(currentMilePaceSecondsPerMeter == null ||
            (currentMilePaceSecondsPerMeter.isFinite() && currentMilePaceSecondsPerMeter > 0.0 &&
                activeMillis != null && distanceMeters != null && source == MetricSource.GPS &&
                coverage == TelemetryCoverage.COMPLETE)) {
            "Current-mile pace requires complete GPS evidence and a finite, positive pace."
        }

        when (coverage) {
            TelemetryCoverage.UNAVAILABLE -> require(
                distanceMeters == null && paceSecondsPerMeter == null
            ) {
                "Unavailable telemetry cannot claim distance or pace."
            }

            TelemetryCoverage.COMPLETE,
            TelemetryCoverage.PARTIAL -> {
                require(source != null) {
                    "$coverage telemetry must identify its source."
                }
                require(distanceMeters != null) {
                    "$coverage telemetry must carry a distance."
                }
            }
        }
    }
}

/** A brief GPS recovery may finish a fresh crossing; old or deliberately skipped updates stay silent. */
internal class RunMilestoneAnnouncements(initialDistanceMeters: Double = 0.0) {
    // A shared high-water mark prevents changing cadence from replaying a passed distance.
    private var passedQuarter = quarterAt(initialDistanceMeters)
    private var lastDistanceMeters = initialDistanceMeters
    private var lastCadence: DistanceAnnouncementCadence? = null
    private var pendingMilestone: PendingMilestone? = null

    /** A pause, disabled setting or interrupted observation must never become a delayed cue. */
    fun clearPending() {
        pendingMilestone = null
    }

    fun update(
        metrics: RunMetrics?,
        running: Boolean,
        enabled: Boolean,
        nowElapsedMillis: Long = metrics?.elapsedMillis ?: 0L,
        cadence: DistanceAnnouncementCadence = DistanceAnnouncementCadence.EVERY_MILE
    ): String? {
        val cadenceChanged = lastCadence != null && lastCadence != cadence
        lastCadence = cadence
        if (cadenceChanged) clearPending()
        if (metrics == null) {
            clearPending()
            return null
        }
        val distance = metrics.distanceMeters
        if (distance == null) {
            clearPending()
            return null
        }
        val quarter = quarterAt(distance)
        val stride = cadence.quarterMiles
        val boundary = quarter / stride * stride
        val previousBoundary = passedQuarter / stride * stride
        val movedBackward = distance < lastDistanceMeters
        lastDistanceMeters = distance
        passedQuarter = maxOf(passedQuarter, quarter)
        if (!running || !enabled || metrics.source != MetricSource.GPS || movedBackward || cadenceChanged) {
            clearPending()
            return null
        }
        val overshoot = distance - boundary * METERS_PER_QUARTER_MILE
        val maxOvershoot = stride * METERS_PER_QUARTER_MILE * MAX_OVERSHOOT_FRACTION
        if (boundary > previousBoundary) {
            // Recovery/large jumps cannot queue earlier milestones. Shorter intervals retain
            // the same ten-percent freshness allowance as the original whole-mile update.
            pendingMilestone = if (boundary == previousBoundary + stride && overshoot <= maxOvershoot)
                PendingMilestone(boundary, nowElapsedMillis) else null
        }
        val pending = pendingMilestone ?: return null
        if (boundary != pending.quarter || nowElapsedMillis - pending.observedAtElapsedMillis !in 0L..GPS_GRACE_MILLIS ||
            overshoot > maxOvershoot) {
            clearPending()
            return null
        }
        if (metrics.coverage != TelemetryCoverage.COMPLETE) return null
        clearPending() // Once offered to speech it cannot become a duplicate after interruption.
        // Whole miles use one full update; a fractional cue must not also fire here.
        if (boundary % 4 != 0L) return fractionalDistanceText(boundary)
        val mile = boundary / 4
        val paceSeconds = metrics.paceSecondsPerMeter?.times(METERS_PER_MILE)
            ?.takeIf { it.isFinite() && it > 0 && it < Long.MAX_VALUE.toDouble() }?.roundToLong()
        val activeSeconds = metrics.activeMillis?.div(1_000)
        return listOfNotNull(
            "$mile ${if (mile == 1L) "mile" else "miles"} completed.",
            paceSeconds?.let { "Average pace, ${spokenDuration(it)} per mile." },
            activeSeconds?.let { "Active time, ${spokenDuration(it)}." }
        ).joinToString(" ")
    }

    private fun quarterAt(distance: Double): Long {
        if (!distance.isFinite() || distance < 0) return 0
        val maximum = Int.MAX_VALUE.toLong() * 4
        val candidate = floor(distance / METERS_PER_QUARTER_MILE)
            .coerceAtMost(maximum.toDouble()).toLong()
        // Division can round a true boundary (for example 1.75 miles) just below its
        // integer. Compare the measured distance directly so that boundary fires once.
        return if (candidate < maximum && distance >= (candidate + 1) * METERS_PER_QUARTER_MILE)
            candidate + 1 else candidate
    }

    private fun fractionalDistanceText(quarter: Long): String {
        val whole = quarter / 4
        val fraction = when (quarter % 4) {
            1L -> if (whole == 0L) "A quarter mile" else "$whole and a quarter miles"
            2L -> if (whole == 0L) "Half a mile" else "$whole and a half miles"
            else -> if (whole == 0L) "Three quarters of a mile" else "$whole and three quarters miles"
        }
        return "$fraction completed."
    }

    private fun spokenDuration(seconds: Long): String {
        val parts = listOf(seconds / 3_600 to "hour", seconds / 60 % 60 to "minute", seconds % 60 to "second")
            .filter { it.first > 0 }.map { (n, unit) -> "$n $unit${if (n == 1L) "" else "s"}" }
        return parts.ifEmpty { listOf("0 seconds") }.joinToString(", ")
    }

    private data class PendingMilestone(val quarter: Long, val observedAtElapsedMillis: Long)

    private companion object {
        const val METERS_PER_MILE = 1_609.344
        const val METERS_PER_QUARTER_MILE = METERS_PER_MILE / 4
        const val MAX_OVERSHOOT_FRACTION = 0.1
        const val GPS_GRACE_MILLIS = 15_000L
    }
}
