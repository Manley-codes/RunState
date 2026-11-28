package com.runstate.mobile.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.runstate.mobile.run.RunTimingMark
import java.time.DateTimeException
import java.time.ZoneId
import java.util.UUID

/**
 * The only run stages that may ever be written to storage.
 *
 * The lifecycle enum `RunSessionState` also contains NO_SESSION and COUNTDOWN.
 * Neither of those has a saved run behind it: preparation records nothing, and the
 * countdown is a visual transition before the run becomes official. Reusing the
 * lifecycle enum here would make "a stored run that never officially started" a
 * representable row. Keeping storage to its own three-value list makes that
 * impossible rather than merely discouraged.
 *
 * When lifecycle-to-storage mapping is written later, it must translate through an
 * exhaustive Kotlin `when` expression with no `else` branch. An `else` would silently
 * absorb any stage added to the lifecycle in the future; an exhaustive `when` turns
 * that same addition into a compile error at the one place the decision belongs.
 */
enum class StoredRunState {
    RUNNING,   // The run is official and its session is live.
    PAUSED,    // The same run is saved, but active running time is not increasing.
    COMPLETED  // The run ended and must remain durably saved.
}

/** The system that supplied a completed run's distance evidence. */
enum class MetricSource {
    FIXTURE,
    GPS
}

/** The distance source fixed when a new run becomes official. Null marks older runs. */
enum class RunTrackingMode {
    FIXTURE,
    GPS
}

/** How much of the intended distance evidence was available at completion. */
enum class TelemetryCoverage {
    COMPLETE,
    PARTIAL,
    UNAVAILABLE
}

/** The unit the runner saw when this completed run was finalized. */
enum class DistanceUnit {
    MILES,
    KILOMETERS
}

/** Energy the runner explicitly chose before starting; null means they skipped it. */
enum class PreRunEnergy {
    LOW,
    MODERATE,
    HIGH
}

/** What the completed run cost the runner; null means they did not report it. */
enum class PostRunEffort {
    SMOOTH,
    WORKING,
    HEAVY,
    EMPTY_TANK
}

/** The runner's optional intention, not a plan inferred from the resulting pace. */
enum class RunIntention {
    KEEP_EASY,
    STEADY,
    HARD_EFFORT
}

/** Optional company reported by the runner, never inferred from location or pace. */
enum class RunCompany { SOLO, PARTNER, GROUP }

/** Versioned whole-session Effort wording. Numbers from different versions are not equivalent. */
enum class EffortRatingScale(val version: Int, val ratings: IntRange, val title: String) {
    ORIGINAL(1, 1..10, "Earlier 1–10 scale"),
    FOSTER(2, 0..10, "Session effort · 0–10");

    fun anchor(rating: Int): String? = when (this) {
        ORIGINAL -> when (rating) {
            in 1..3 -> "Easy"
            in 4..6 -> "Moderate"
            in 7..8 -> "Hard"
            in 9..10 -> "Very hard"
            else -> null
        }
        FOSTER -> when (rating) {
            0 -> "Rest"
            1 -> "Very, very easy"
            2 -> "Easy"
            3 -> "Moderate"
            4 -> "Somewhat hard"
            5 -> "Hard"
            7 -> "Very hard"
            10 -> "Maximal"
            else -> null // 6, 8 and 9 are intermediate numbers, not invented anchors.
        }
    }

    companion object {
        fun fromVersion(version: Int?): EffortRatingScale? = entries.firstOrNull { it.version == version }
    }
}

/** A run keeps the scale of its first numeric report, including an unknown original scale. */
fun effortScaleForEditing(version: Int?, rating: Int?, firstRating: Int?,
    recordedAt: Long?, updatedAt: Long?): EffortRatingScale? = when {
    version != null -> EffortRatingScale.fromVersion(version)
    rating != null || firstRating != null || recordedAt != null || updatedAt != null -> null
    else -> EffortRatingScale.FOSTER
}

/**
 * Metric values that become durable in the same write that completes a run.
 *
 * Distance may be absent when the selected source could not produce trustworthy
 * evidence. The other fields still describe that attempted finalization, so an
 * unavailable measurement differs from a row created before metrics existed.
 */
data class FinalRunMetrics(
    val distanceMeters: Double?,
    val source: MetricSource,
    val coverage: TelemetryCoverage,
    val displayUnit: DistanceUnit
) {
    init {
        require(distanceMeters == null || (distanceMeters.isFinite() && distanceMeters >= 0.0)) {
            "Final distance must be null or a finite, non-negative value: $distanceMeters."
        }

        when (coverage) {
            TelemetryCoverage.UNAVAILABLE -> require(distanceMeters == null) {
                "Unavailable telemetry cannot claim a final distance."
            }

            TelemetryCoverage.COMPLETE,
            TelemetryCoverage.PARTIAL -> require(distanceMeters != null) {
                "$coverage telemetry must carry its measured distance."
            }
        }
    }
}

/**
 * One saved run.
 *
 * PAUSED, COMPLETED and the checkpoint are states of this same row, not separate
 * records: a pause, a resume, a completion and every durable checkpoint update the row
 * the initial insert creates. One run is one run row for its whole life.
 *
 * Both text fields are validated at construction and both report the same way, with
 * [IllegalArgumentException] and a message naming the bad value. Storing an identity
 * or a zone that cannot be read back is a defect worth failing on immediately, not
 * one worth discovering when History tries to render the run months later.
 */
@Entity(
    tableName = "runs",
    foreignKeys = [ForeignKey(
        entity = ShoePairEntity::class,
        parentColumns = ["shoe_pair_id"], childColumns = ["shoe_pair_id"],
        onDelete = ForeignKey.NO_ACTION
    )],
    indices = [Index("shoe_pair_id")]
)
data class RunEntity(

    /**
     * The permanent UUID the phone generates when a run becomes official.
     *
     * This is the primary key on purpose. A separate auto-generated numeric id would
     * give one run two names and reopen the duplication problems the UUID prevents.
     * Because it is the key, its text has to be exact: `run_id` is compared as TEXT by
     * SQLite, so two spellings of the same UUID would be two different runs.
     */
    @PrimaryKey
    @ColumnInfo(name = "run_id")
    val runId: String,

    @ColumnInfo(name = "state")
    val state: StoredRunState,

    /** When the run officially began, as epoch milliseconds. */
    @ColumnInfo(name = "official_start_epoch_millis")
    val officialStartEpochMillis: Long,

    /**
     * The IANA zone the run started in, such as `America/Chicago`.
     *
     * Stored per run so a morning run in Houston still reads as a morning run after
     * the phone travels or changes its zone setting.
     */
    @ColumnInfo(name = "start_timezone_id")
    val startTimezoneId: String,

    /**
     * The last point in the run confirmed durable, as epoch milliseconds.
     *
     * Recovery restores only through this value and never invents distance or active
     * time for a gap beyond it. At the initial insert it equals the official start,
     * because nothing past the start has been confirmed yet.
     */
    @ColumnInfo(name = "last_checkpoint_epoch_millis")
    val lastCheckpointEpochMillis: Long,

    /**
     * When the run ended, as epoch milliseconds, or null while it has not ended.
     *
     * Nullable and defaulted, so every version-1 call site keeps compiling unchanged.
     *
     * The nullability is a compatibility requirement, not convenience. Version 1 had no
     * finish column at all, so a row inserted directly as COMPLETED under version 1 has
     * no finish time anywhere to recover, and the migration is forbidden to invent one.
     * A constructor rule demanding a finish on every COMPLETED row would therefore make
     * that real, already-stored row unreadable: the app would crash reading its own
     * history rather than admit that one old value is unknown.
     *
     * The requirement belongs to the write path instead. Every new completion in
     * [RunDao] writes a non-null finish inside its transaction, so null marks an
     * inherited unknown rather than a shape today's code is allowed to produce.
     *
     * Declared immediately before the version-3 additions so the column the first
     * migration appended remains in the same position in every later schema.
     */
    @ColumnInfo(name = "finish_epoch_millis")
    val finishEpochMillis: Long? = null,

    /** Distance frozen when this run completed, or null when it was unavailable. */
    @ColumnInfo(name = "final_distance_meters")
    val finalDistanceMeters: Double? = null,

    /** Which system supplied [finalDistanceMeters], or null on a pre-version-3 row. */
    @ColumnInfo(name = "metric_source")
    val metricSource: MetricSource? = null,

    /** Completeness of the metric evidence, or null on a pre-version-3 row. */
    @ColumnInfo(name = "telemetry_coverage")
    val telemetryCoverage: TelemetryCoverage? = null,

    /** The runner's display unit at finalization, or null on a pre-version-3 row. */
    @ColumnInfo(name = "display_distance_unit")
    val displayDistanceUnit: DistanceUnit? = null,

    /**
     * Whether pause/resume history is known complete from the official start.
     *
     * Version-1 and version-2 rows migrate with null because their shape cannot prove
     * that fact. Every run newly created by version 3 writes true. Keeping unknown
     * distinct prevents recovery from deriving believable distance from missing time.
     */
    @ColumnInfo(name = "transition_history_complete")
    val transitionHistoryComplete: Boolean? = null,

    /** The optional Start-screen choice, fixed with the first durable RUNNING row. */
    @ColumnInfo(name = "pre_run_energy")
    val preRunEnergy: PreRunEnergy? = null,

    /** Immutable at official start; migrated runs remain unknown rather than relabeled. */
    @ColumnInfo(name = "tracking_mode")
    val trackingMode: RunTrackingMode? = null,

    /** Per-run opt-in. Old runs and new runs without a choice have no music capture. */
    @ColumnInfo(name = "music_observation_requested", defaultValue = "0")
    val musicObservationRequested: Boolean = false,

    /** Optional runner report after save. Old runs remain unknown, never Working by default. */
    @ColumnInfo(name = "post_run_effort")
    val postRunEffort: PostRunEffort? = null,

    /** Separate, explicit consent for this run's observed music to inform its reflection. */
    @ColumnInfo(name = "music_reflection_sharing_allowed", defaultValue = "0")
    val musicReflectionSharingAllowed: Boolean = false,

    /** Monotonic official-start evidence; null on runs created before version 11. */
    @ColumnInfo(name = "start_elapsed_realtime_millis")
    val startElapsedRealtimeMillis: Long? = null,

    /** Process identity for [startElapsedRealtimeMillis], never inferred for old runs. */
    @ColumnInfo(name = "timing_session_id")
    val timingSessionId: String? = null,

    /** Frozen permission for external song-passage lookup; never granted to older runs. */
    @ColumnInfo(name = "song_snippet_lookup_allowed", defaultValue = "0")
    val songSnippetLookupAllowed: Boolean = false,

    /** Old activities stay saved. New completions are protected until Save Activity. */
    @ColumnInfo(name = "activity_finalized", defaultValue = "1")
    val activityFinalized: Boolean = true,

    /** Optional local-only feeling description, separate from comparable Energy/Effort. */
    @ColumnInfo(name = "post_run_note")
    val postRunNote: String? = null,

    /** Physical pair chosen at official start. Older runs remain unassigned forever. */
    @ColumnInfo(name = "shoe_pair_id")
    val shoePairId: String? = null,

    @ColumnInfo(name = "run_intention")
    val runIntention: RunIntention? = null,

    /** Runner-supplied label only. Equal labels are not proof of identical GPS routes. */
    @ColumnInfo(name = "route_label")
    val routeLabel: String? = null,

    @ColumnInfo(name = "pre_run_energy_recorded_at_epoch_millis")
    val preRunEnergyRecordedAtEpochMillis: Long? = null,

    /** Version of the physical-energy question shown before this run; legacy rows stay null. */
    @ColumnInfo(name = "energy_question_version")
    val energyQuestionVersion: Int? = null,

    /** A separate numeric answer; legacy categorical Effort is never converted or overwritten. */
    @ColumnInfo(name = "post_run_effort_rating")
    val postRunEffortRating: Int? = null,

    @ColumnInfo(name = "post_run_effort_recorded_at_epoch_millis")
    val postRunEffortRecordedAtEpochMillis: Long? = null,

    @ColumnInfo(name = "post_run_effort_updated_at_epoch_millis")
    val postRunEffortUpdatedAtEpochMillis: Long? = null,

    @ColumnInfo(name = "post_run_effort_question_version")
    val postRunEffortQuestionVersion: Int? = null,

    @ColumnInfo(name = "first_post_run_effort_rating")
    val firstPostRunEffortRating: Int? = null,

    /** First Energy answer time, never invented for an existing legacy answer. */
    @ColumnInfo(name = "post_run_energy_recorded_at_epoch_millis")
    val postRunEnergyRecordedAtEpochMillis: Long? = null,

    @ColumnInfo(name = "post_run_energy_updated_at_epoch_millis")
    val postRunEnergyUpdatedAtEpochMillis: Long? = null,

    @ColumnInfo(name = "post_run_energy_question_version")
    val postRunEnergyQuestionVersion: Int? = null,

    /** Original raw answer survives later corrections, including a legacy answer of unknown age. */
    @ColumnInfo(name = "first_post_run_energy")
    val firstPostRunEnergy: ReflectionBranch? = null,

    @ColumnInfo(name = "first_post_run_energy_question_version")
    val firstPostRunEnergyQuestionVersion: Int? = null,

    /** Optional goal frozen at official start. Old runs keep no invented target. */
    @ColumnInfo(name = "goal_distance_meters")
    val goalDistanceMeters: Double? = null,

    /** Active running time only; mutually exclusive with the distance goal. */
    @ColumnInfo(name = "goal_active_millis")
    val goalActiveMillis: Long? = null,

    /** Optional runner-reported company. Unknown is never interpreted as running solo. */
    @ColumnInfo(name = "run_company")
    val runCompany: RunCompany? = null
) {
    companion object {
        const val POST_RUN_NOTE_MAX_LENGTH = 280
        const val ROUTE_LABEL_MAX_LENGTH = 80
        const val CURRENT_ENERGY_QUESTION_VERSION = 2
        const val CURRENT_EFFORT_QUESTION_VERSION = 2
    }

    init {

        require(goalDistanceMeters == null || goalActiveMillis == null) {
            "A run can have either a distance or a time goal, not both."
        }
        require(goalDistanceMeters == null || goalDistanceMeters.isFinite() && goalDistanceMeters > 0.0) {
            "A distance goal must be finite and positive."
        }
        require(goalActiveMillis == null || goalActiveMillis > 0L) {
            "An active-time goal must be positive."
        }

        require(routeLabel == null || (routeLabel.isNotBlank() && routeLabel == routeLabel.trim() &&
            routeLabel.length <= ROUTE_LABEL_MAX_LENGTH)) {
            "A route label must contain 1–80 trimmed characters."
        }
        require(preRunEnergyRecordedAtEpochMillis == null || preRunEnergy != null) {
            "A pre-run Energy timestamp requires an actual answer."
        }
        require(listOf(energyQuestionVersion, postRunEnergyQuestionVersion,
            firstPostRunEnergyQuestionVersion, postRunEffortQuestionVersion).all { it == null || it > 0 }) {
            "Question versions must be positive when known."
        }
        val effortRange = EffortRatingScale.fromVersion(postRunEffortQuestionVersion)?.ratings ?: 1..10
        require(listOf(postRunEffortRating, firstPostRunEffortRating).all { it == null || it in effortRange }) {
            "Numeric Effort must be within its recorded question's scale."
        }
        require(state == StoredRunState.COMPLETED || listOf(postRunEffortRating,
            firstPostRunEffortRating, postRunEffortRecordedAtEpochMillis,
            postRunEffortUpdatedAtEpochMillis, postRunEffortQuestionVersion,
            postRunEnergyRecordedAtEpochMillis, postRunEnergyUpdatedAtEpochMillis,
            postRunEnergyQuestionVersion, firstPostRunEnergy, firstPostRunEnergyQuestionVersion).all { it == null }) {
            "Post-run feedback provenance belongs only to a completed run."
        }

        require(shoePairId == null || isCanonicalUuidText(shoePairId)) {
            "A run's shoe pair id must be canonical lowercase UUID text, or absent."
        }

        require(postRunNote == null || (state == StoredRunState.COMPLETED &&
            postRunNote.isNotBlank() && postRunNote.length <= POST_RUN_NOTE_MAX_LENGTH)) {
            "A feeling note belongs to a completed run and must contain 1–280 characters."
        }

        require((startElapsedRealtimeMillis == null) == (timingSessionId == null)) {
            "Start elapsed realtime and timing session must be present together."
        }
        if (startElapsedRealtimeMillis != null && timingSessionId != null) {
            RunTimingMark(startElapsedRealtimeMillis, timingSessionId)
        }

        // Canonical-identity guard.
        require(isCanonicalUuidText(runId)) {
            "A run id must be canonical lowercase UUID text: $runId"
        }

        // Malformed-zone guard. This only rejects an id java.time cannot resolve; it
        // cannot tell whether a resolvable one is the right zone. The eventual
        // production creator must supply the phone's actual zone id.
        require(isResolvableZoneId(startTimezoneId)) {
            "A run's start timezone must be a resolvable zone id: $startTimezoneId"
        }

        require(postRunEffort == null || state == StoredRunState.COMPLETED) {
            "Only a COMPLETED run may have post-run effort, but this run is $state."
        }
        require(!musicReflectionSharingAllowed || musicObservationRequested) {
            "Music reflection sharing requires this run's music observation opt-in."
        }
        require(!songSnippetLookupAllowed || musicReflectionSharingAllowed) {
            "Song snippet lookup requires this run's music reflection sharing opt-in."
        }

        require(
            finalDistanceMeters == null ||
                (finalDistanceMeters.isFinite() && finalDistanceMeters >= 0.0)
        ) {
            "A run's final distance must be null or a finite, non-negative value: " +
                "$finalDistanceMeters."
        }

        val hasAnyFinalMetric =
            finalDistanceMeters != null ||
            metricSource != null ||
            telemetryCoverage != null ||
            displayDistanceUnit != null

        if (hasAnyFinalMetric) {
            require(state == StoredRunState.COMPLETED) {
                "Only a COMPLETED run may have finalized metrics, but this run is $state."
            }

            require(finishEpochMillis != null) {
                "Finalized metrics require the run's durable finish time."
            }

            require(
                metricSource != null &&
                    telemetryCoverage != null &&
                    displayDistanceUnit != null
            ) {
                "Finalized metrics require source, coverage and display unit together."
            }

            when (telemetryCoverage) {
                TelemetryCoverage.UNAVAILABLE -> require(finalDistanceMeters == null) {
                    "Unavailable telemetry cannot claim a final distance."
                }

                TelemetryCoverage.COMPLETE,
                TelemetryCoverage.PARTIAL -> require(finalDistanceMeters != null) {
                    "$telemetryCoverage telemetry must carry its measured distance."
                }
            }
        }

        if (finishEpochMillis != null) {

            // A finish on a run that has not ended is not missing information, it is
            // contradictory information: the row would claim the run is still going and
            // that it already ended. Null is tolerated because it is honest about a gap
            // version 1 could not record; a finish on a live run is refused because
            // nothing legitimate can produce one.
            require(state == StoredRunState.COMPLETED) {
                "Only a COMPLETED run may have a finish time, but this run is $state."
            }

            // A run that ended before it began is not a recoverable record. No migrated
            // row can trip this: the new column is created empty and only new
            // completions ever fill it.
            require(finishEpochMillis >= officialStartEpochMillis) {
                "A run's finish cannot precede its official start: " +
                    "$finishEpochMillis is before $officialStartEpochMillis"
            }
        }
    }
}

/**
 * Reports whether [candidate] is UUID text that survives a round trip unchanged.
 *
 * The round trip is the whole rule, and it is stricter than parsing alone. `UUID`
 * accepts input this project must not store — uppercase hex, and short groups such as
 * `1-1-1-1-1` — then normalizes it on the way back out. Requiring the parsed value to
 * print back identically therefore accepts only canonical lowercase 36-character text,
 * while rejecting missing dashes, shortened groups, non-hex characters and empty text.
 *
 * It deliberately does not restrict the UUID version. Which generator the phone uses
 * is a separate decision; this only fixes how the identity is spelled.
 */
private fun isCanonicalUuidText(candidate: String): Boolean =
    try {
        UUID.fromString(candidate).toString() == candidate
    } catch (unparseable: IllegalArgumentException) {
        false
    }

/**
 * Reports whether [candidate] is a zone id `java.time` can resolve.
 *
 * The `DateTimeException` is converted to a boolean here so the caller can raise the
 * same `IllegalArgumentException` it raises for a bad UUID. A raw `DateTimeException`
 * escaping the constructor would make one kind of bad argument look like a different
 * kind of failure to every caller and test.
 */
private fun isResolvableZoneId(candidate: String): Boolean =
    try {
        ZoneId.of(candidate)
        true
    } catch (invalidZone: DateTimeException) {
        false
    }
