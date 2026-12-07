package com.runstate.mobile.runstyle

import com.runstate.mobile.data.local.EffortRatingScale
import com.runstate.mobile.data.local.PreRunEnergy
import com.runstate.mobile.data.local.ReflectionBranch
import com.runstate.mobile.data.local.RunIntention
import com.runstate.mobile.data.local.TelemetryCoverage
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max

/**
 * One immutable input to the owner-only RunStyle trial engine.
 *
 * The engine knows nothing about Compose, Room or provider-generated reflections. Keeping this
 * boundary small makes every comparison deterministic and lets later trial characteristics be
 * added without turning the runner's saved activity into an AI prompt.
 */
internal data class RunStyleInput(
    val runId: String,
    val officialStartEpochMillis: Long?,
    val genuineGpsRun: Boolean,
    val telemetryCoverage: TelemetryCoverage?,
    val distanceMeters: Double?,
    val paceSecondsPerMeter: Double?,
    val preRunEnergy: PreRunEnergy?,
    val postRunEnergy: ReflectionBranch?,
    val energyQuestionVersion: Int?,
    val postRunEnergyQuestionVersion: Int?,
    val effortRating: Int?,
    val effortQuestionVersion: Int?,
    val intention: RunIntention?,
    val routeLabel: String?
)

internal enum class RunStyleFamily(
    val displayName: String,
    val description: String,
    internal val primaryPriority: Int
) {
    ENERGY_LIFT(
        "Energy Lift",
        "Starting below High and finishing with more reported Energy.",
        2
    ),
    EFFICIENCY_GAIN(
        "Efficiency Gain",
        "Comparable route and intention, with lower Effort or meaningfully faster pace.",
        3
    ),
    INTENT_MATCH(
        "Intent Match · experimental",
        "The run's reported Effort repeatedly lands near its stated intention.",
        1
    )
}

internal enum class RunStyleStage(val displayName: String) {
    NONE("Collecting"),
    EARLY("Early"),
    FORMING("Forming"),
    ESTABLISHED("Established")
}

internal data class RunStyleFamilyEvidence(
    val family: RunStyleFamily,
    val opportunity: Boolean,
    val supported: Boolean,
    val explanation: String,
    val comparisonRunIds: List<String> = emptyList()
)

internal data class RunStyleRunEvaluation(
    val runId: String,
    val evidence: Map<RunStyleFamily, RunStyleFamilyEvidence>,
    val stageAdvances: Map<RunStyleFamily, RunStyleStage>
)

internal data class RunStylePatternSummary(
    val family: RunStyleFamily,
    val stage: RunStyleStage,
    val supportedCount: Int,
    val opportunityCount: Int,
    val latestWindowSupported: Int,
    val latestWindowSize: Int,
    internal val latestSupportOrdinal: Int?
) {
    val supportRate: Double get() =
        if (opportunityCount == 0) 0.0 else supportedCount.toDouble() / opportunityCount
}

internal data class RunStyleReport(
    val engineVersion: Int,
    val eligibleRunCount: Int,
    val summaries: Map<RunStyleFamily, RunStylePatternSummary>,
    val evaluations: Map<String, RunStyleRunEvaluation>,
    val primaryFamily: RunStyleFamily?
)

/** Deterministic, local trial engine. Nothing here is sent to a provider. */
internal object RunStyleEngine {
    const val ENGINE_VERSION = 1
    private const val CURRENT_ENERGY_VERSION = 2
    private const val MAX_COMPARABLES = 10
    private const val MIN_PRIOR_COMPARABLES = 2
    private const val COMPARISON_DAYS = 180L
    private const val DAY_MILLIS = 86_400_000L
    private const val METERS_PER_HALF_MILE = 804.672

    private const val EFFORT_DROP = 2.0
    private const val SAME_EFFORT_TOLERANCE = 1.0
    private const val PACE_HOLD_TOLERANCE = 1.05
    private const val MEANINGFUL_PACE_GAIN = 0.97

    fun analyze(inputs: List<RunStyleInput>): RunStyleReport {
        val identified = inputs.mapNotNull { input -> canonicalId(input.runId)?.let { it to input } }
        val identityCounts = identified.groupingBy { it.first }.eachCount()
        val ordered = identified.asSequence()
            .filter { (id, input) ->
                identityCounts[id] == 1 && input.genuineGpsRun && input.officialStartEpochMillis != null
            }
            .map { it.second }
            .sortedWith(compareBy<RunStyleInput> { requireNotNull(it.officialStartEpochMillis) }
                .thenBy { it.runId.lowercase(Locale.ROOT) })
            .toList()

        val opportunities = RunStyleFamily.entries.associateWith {
            mutableListOf<RunStyleFamilyEvidence>()
        }
        val highestReached = RunStyleFamily.entries.associateWith { RunStyleStage.NONE }.toMutableMap()
        val evaluations = linkedMapOf<String, RunStyleRunEvaluation>()

        ordered.forEachIndexed { index, run ->
            val prior = ordered.subList(0, index)
            val evidence = listOf(
                energyLiftEvidence(run),
                efficiencyEvidence(run, prior),
                intentMatchEvidence(run)
            ).associateBy { it.family }
            evidence.values.filter { it.opportunity }.forEach { item ->
                opportunities.getValue(item.family).add(item)
            }
            val advances = RunStyleFamily.entries.mapNotNull { family ->
                val after = stageOf(opportunities.getValue(family))
                after.takeIf { it.ordinal > highestReached.getValue(family).ordinal }?.let {
                    highestReached[family] = it
                    family to it
                }
            }.toMap()
            evaluations[run.runId] = RunStyleRunEvaluation(run.runId, evidence, advances)
        }

        val summaries = RunStyleFamily.entries.associateWith { family ->
            val familyOpportunities = opportunities.getValue(family)
            val latest = familyOpportunities.takeLast(7)
            RunStylePatternSummary(
                family = family,
                stage = stageOf(familyOpportunities),
                supportedCount = familyOpportunities.count { it.supported },
                opportunityCount = familyOpportunities.size,
                latestWindowSupported = latest.count { it.supported },
                latestWindowSize = latest.size,
                latestSupportOrdinal = evaluations.values.withIndex().lastOrNull { (_, evaluation) ->
                    evaluation.evidence.getValue(family).let { it.opportunity && it.supported }
                }?.index
            )
        }
        val primary = summaries.values.filter { it.stage != RunStyleStage.NONE }
            .sortedWith(compareByDescending<RunStylePatternSummary> { it.stage.ordinal }
                .thenByDescending { it.supportRate }
                .thenByDescending { it.supportedCount }
                .thenByDescending { it.latestSupportOrdinal ?: -1 }
                .thenByDescending { it.family.primaryPriority })
            .firstOrNull()?.family

        return RunStyleReport(ENGINE_VERSION, ordered.size, summaries, evaluations, primary)
    }

    private fun energyLiftEvidence(run: RunStyleInput): RunStyleFamilyEvidence {
        if (run.energyQuestionVersion != CURRENT_ENERGY_VERSION ||
            run.postRunEnergyQuestionVersion != CURRENT_ENERGY_VERSION
        ) return noOpportunity(RunStyleFamily.ENERGY_LIFT,
            "The before and after Energy questions must use the current wording.")
        val before = run.preRunEnergy ?: return noOpportunity(RunStyleFamily.ENERGY_LIFT,
            "Starting Energy was not recorded and cannot be added honestly after the run.")
        val after = run.postRunEnergy.energyValue() ?: return noOpportunity(RunStyleFamily.ENERGY_LIFT,
            "Finish Energy is missing; add it from this run's details.")
        if (before == PreRunEnergy.HIGH) return noOpportunity(RunStyleFamily.ENERGY_LIFT,
            "A High start is excluded because the three-level scale has no higher lift available.")
        val supported = after > before.energyValue()
        return RunStyleFamilyEvidence(RunStyleFamily.ENERGY_LIFT, true, supported,
            if (supported) "Finish Energy was higher than starting Energy."
            else "Finish Energy did not rise above starting Energy.")
    }

    private fun intentMatchEvidence(run: RunStyleInput): RunStyleFamilyEvidence {
        val intention = run.intention ?: return noOpportunity(RunStyleFamily.INTENT_MATCH,
            "Run intention was not recorded before the run.")
        val effort = currentEffort(run) ?: return noOpportunity(RunStyleFamily.INTENT_MATCH,
            "Current 0–10 Effort is missing; add it from this run's details.")
        val supported = when (intention) {
            RunIntention.KEEP_EASY -> effort in 0..3
            RunIntention.STEADY -> effort in 3..5
            RunIntention.HARD_EFFORT -> effort in 5..10
        }
        val expected = when (intention) {
            RunIntention.KEEP_EASY -> "0–3"
            RunIntention.STEADY -> "3–5"
            RunIntention.HARD_EFFORT -> "5–10"
        }
        return RunStyleFamilyEvidence(RunStyleFamily.INTENT_MATCH, true, supported,
            if (supported) "Reported Effort $effort/10 was inside the trial range $expected."
            else "Reported Effort $effort/10 was outside the trial range $expected.")
    }

    private fun efficiencyEvidence(
        run: RunStyleInput,
        prior: List<RunStyleInput>
    ): RunStyleFamilyEvidence {
        if (!run.hasCompleteMetrics()) return noOpportunity(RunStyleFamily.EFFICIENCY_GAIN,
            "Efficiency needs complete GPS distance and pace.")
        val intention = run.intention ?: return noOpportunity(RunStyleFamily.EFFICIENCY_GAIN,
            "Efficiency needs a run intention so unlike runs are not compared.")
        val route = normalizeRoute(run.routeLabel) ?: return noOpportunity(RunStyleFamily.EFFICIENCY_GAIN,
            "Efficiency needs a route name so unrelated routes are not compared.")
        val effort = currentEffort(run) ?: return noOpportunity(RunStyleFamily.EFFICIENCY_GAIN,
            "Current 0–10 Effort is missing; add it from this run's details.")
        val start = requireNotNull(run.officialStartEpochMillis)
        val candidates = prior.asReversed().asSequence().filter { candidate ->
            candidate.hasCompleteMetrics() && candidate.intention == intention &&
                normalizeRoute(candidate.routeLabel) == route && currentEffort(candidate) != null &&
                similarDistance(run, candidate) && withinComparisonWindow(start, candidate)
        }.take(MAX_COMPARABLES).toList()
        if (candidates.size < MIN_PRIOR_COMPARABLES) {
            return noOpportunity(RunStyleFamily.EFFICIENCY_GAIN,
                "${candidates.size} of $MIN_PRIOR_COMPARABLES prior comparable runs are available.",
                candidates.map { it.runId })
        }

        val medianPace = median(candidates.map { requireNotNull(it.paceSecondsPerMeter) })
        val medianEffort = median(candidates.map { requireNotNull(currentEffort(it)).toDouble() })
        val pace = requireNotNull(run.paceSecondsPerMeter)
        val lowerEffort = effort <= medianEffort - EFFORT_DROP
        val paceHeld = pace <= medianPace * PACE_HOLD_TOLERANCE
        val sameEffort = abs(effort - medianEffort) <= SAME_EFFORT_TOLERANCE
        val faster = pace <= medianPace * MEANINGFUL_PACE_GAIN
        val supported = lowerEffort && paceHeld || sameEffort && faster
        val explanation = when {
            lowerEffort && paceHeld -> "Effort was at least 2 points lower while pace stayed within 5%."
            sameEffort && faster -> "Pace was at least 3% faster at approximately the same Effort."
            else -> "The run was comparable, but neither trial efficiency threshold was met."
        }
        return RunStyleFamilyEvidence(RunStyleFamily.EFFICIENCY_GAIN, true, supported,
            explanation, candidates.map { it.runId })
    }

    private fun noOpportunity(
        family: RunStyleFamily,
        explanation: String,
        comparisonRunIds: List<String> = emptyList()
    ) = RunStyleFamilyEvidence(family, false, false, explanation, comparisonRunIds)

    private fun stageOf(opportunities: List<RunStyleFamilyEvidence>): RunStyleStage = when {
        opportunities.size >= 7 && opportunities.takeLast(7).count { it.supported } >= 6 ->
            RunStyleStage.ESTABLISHED
        opportunities.size >= 5 && opportunities.takeLast(5).count { it.supported } >= 4 ->
            RunStyleStage.FORMING
        opportunities.size >= 4 && opportunities.takeLast(4).count { it.supported } >= 3 ->
            RunStyleStage.EARLY
        else -> RunStyleStage.NONE
    }

    private fun currentEffort(run: RunStyleInput): Int? = run.effortRating?.takeIf { rating ->
        run.effortQuestionVersion == EffortRatingScale.FOSTER.version &&
            rating in EffortRatingScale.FOSTER.ratings
    }

    private fun RunStyleInput.hasCompleteMetrics(): Boolean =
        telemetryCoverage == TelemetryCoverage.COMPLETE &&
            distanceMeters?.let { it.isFinite() && it > 0.0 } == true &&
            paceSecondsPerMeter?.let { it.isFinite() && it > 0.0 } == true

    private fun similarDistance(a: RunStyleInput, b: RunStyleInput): Boolean {
        val first = requireNotNull(a.distanceMeters)
        val second = requireNotNull(b.distanceMeters)
        return abs(first - second) <= max(METERS_PER_HALF_MILE, first * 0.20)
    }

    private fun withinComparisonWindow(currentStart: Long, candidate: RunStyleInput): Boolean {
        val candidateStart = candidate.officialStartEpochMillis ?: return false
        val age = currentStart - candidateStart
        return age in 0..(COMPARISON_DAYS * DAY_MILLIS)
    }

    private fun median(values: List<Double>): Double {
        val ordered = values.sorted()
        val middle = ordered.size / 2
        return if (ordered.size % 2 == 1) ordered[middle]
        else (ordered[middle - 1] + ordered[middle]) / 2.0
    }

    private fun normalizeRoute(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }
        ?.replace(Regex("\\s+"), " ")?.lowercase(Locale.ROOT)

    private fun PreRunEnergy.energyValue(): Int = when (this) {
        PreRunEnergy.LOW -> 1
        PreRunEnergy.MODERATE -> 2
        PreRunEnergy.HIGH -> 3
    }

    private fun ReflectionBranch?.energyValue(): Int? = when (this) {
        ReflectionBranch.SPENT -> 1
        ReflectionBranch.FEELING_GOOD -> 2
        ReflectionBranch.POWERED_UP -> 3
        ReflectionBranch.NO_SELECTION, null -> null
    }

    private fun canonicalId(raw: String): String? = try {
        UUID.fromString(raw).toString().takeIf { it.equals(raw, ignoreCase = true) }
    } catch (_: IllegalArgumentException) {
        null
    }
}
