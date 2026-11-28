package com.runstate.mobile.data.local

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * An in-memory stand-in for the real Room DAO, for tests that run on the JVM.
 *
 * It exists so the save-before-RUNNING boundary can be checked without a phone, an
 * emulator or a database: tests can watch exactly when the insert happens, force it to
 * fail, and hold it open while another caller tries to start.
 *
 * It moved out of `RunSessionStarterTest` when [RunDao] became an abstract class with
 * transactional lifecycle methods. Implementing that class is now enough work that
 * repeating it in every test file would be its own maintenance problem.
 *
 * **It provides no transaction semantics.** The inherited `pauseRun`, `resumeRun` and
 * `completeRun` run their checks and writes against these lists with nothing wrapping
 * them, so a failure part-way through leaves whatever it had already changed. Rollback
 * is a property of the database, not of the DAO, and it is proved on a real database in
 * the instrumented tests rather than pretended at here.
 */
open class FakeRunDao : RunDao() {

    /** Every run row this DAO holds, in the order it first received them. */
    val inserted = mutableListOf<RunEntity>()

    /** Every pause or resume event recorded, in the order it received them. */
    val transitions = mutableListOf<RunTransitionEntity>()

    /** How many times metric/history code has asked for one run's transitions. */
    var transitionQueryCalls = 0

    /** When set, [insert] throws this instead of storing anything. */
    var failWith: Exception? = null

    /** Runs at the start of [insert], before success or failure is decided. */
    var duringInsert: (suspend () -> Unit)? = null

    /**
     * Runs at the start of [applyStateChange], before the stored row is touched.
     *
     * The pause and resume equivalent of [duringInsert]: it lets a test observe what
     * the rest of the app believes while a durable write is underway, or park the write
     * open while another caller tries the same operation. All four hooks below default
     * to null, so a fake that sets none behaves exactly as it always has.
     */
    var duringStateChange: (suspend () -> Unit)? = null

    /** When set, [applyStateChange] throws this instead of changing anything. */
    var failStateChangeWith: Exception? = null

    /** Runs at the start of [applyCompletion], before the stored row is touched. */
    var duringCompletion: (suspend () -> Unit)? = null

    /** When set, [applyCompletion] throws this instead of changing anything. */
    var failCompletionWith: Exception? = null

    var duringDiscard: (suspend () -> Unit)? = null
    var failDiscardWith: Exception? = null

    var duringFinalization: (suspend () -> Unit)? = null
    var failFinalizationWith: Exception? = null
    var failPendingCompletionReadWith: Exception? = null
    var duringSavedRunDelete: (suspend () -> Unit)? = null
    var failSavedRunDeleteWith: Throwable? = null

    /**
     * How many times the discovery query has actually been reached.
     *
     * Recovery's contract includes when it does *not* query — a machine that already
     * owns a session must be refused before storage is touched. A count is the only way
     * to tell "asked and got nothing back" apart from "never asked", because both leave
     * the fake looking identical afterwards.
     */
    var discoveryQueryCalls = 0

    /** When set, the discovery query throws this instead of returning rows. */
    var failDiscoveryWith: Exception? = null

    /**
     * Runs when the discovery query is reached, before it returns rows or throws.
     *
     * The discovery equivalent of [duringInsert], and it exists for one job the others
     * cannot do: parking recovery mid-query so a test can check whether a competing
     * countdown or start managed to cross the coordinator's lock while recovery was still
     * in flight. Suspending here holds the coordinator lock open for as long as the test
     * wants, which is what makes the ordering observable rather than merely inferred from
     * whatever the final state happens to be.
     */
    var duringDiscovery: (suspend () -> Unit)? = null

    override suspend fun insert(run: RunEntity) {
        duringInsert?.invoke()
        failWith?.let { throw it }
        inserted += run
    }

    override suspend fun findById(runId: String): RunEntity? =
        inserted.lastOrNull { it.runId == runId }

    override fun observeRunById(runId: String): Flow<RunEntity?> =
        flowOf(inserted.lastOrNull { it.runId == runId })

    override fun observeRunsInStates(
        runningState: StoredRunState,
        pausedState: StoredRunState
    ): Flow<List<RunEntity>> = flowOf(
        inserted.filter { it.state == runningState || it.state == pausedState }
            .sortedWith(compareBy(RunEntity::officialStartEpochMillis, RunEntity::runId))
    )

    override fun observeRunsInState(state: StoredRunState): Flow<List<RunEntity>> =
        flowOf(inserted.filter { it.state == state }
            .sortedWith(compareByDescending<RunEntity> { it.officialStartEpochMillis }
                .thenBy { it.runId }))

    override suspend fun selectLatestUnfinalizedActivity(completedState: StoredRunState): RunEntity? {
        failPendingCompletionReadWith?.let { throw it }
        return inserted.filter { it.state == completedState && !it.activityFinalized && it.finishEpochMillis != null }
            .sortedWith(compareByDescending<RunEntity> { it.finishEpochMillis }
                .thenByDescending { it.officialStartEpochMillis }.thenBy { it.runId }).firstOrNull()
    }

    override suspend fun finalizeCompletedActivity(runId: String, completedState: StoredRunState): Int {
        duringFinalization?.invoke()
        failFinalizationWith?.let { throw it }
        val index = inserted.indexOfFirst { it.runId == runId && it.state == completedState }
        if (index < 0) return 0
        inserted[index] = inserted[index].copy(activityFinalized = true)
        return 1
    }

    override suspend fun updateCompletedRunNote(runId: String, completedState: StoredRunState, note: String?): Int {
        val index = inserted.indexOfFirst { it.runId == runId && it.state == completedState }
        if (index < 0) return 0
        inserted[index] = inserted[index].copy(postRunNote = note)
        return 1
    }

    override suspend fun updateCompletedRunCompany(runId: String, completedState: StoredRunState, company: RunCompany?): Int {
        val index = inserted.indexOfFirst { it.runId == runId && it.state == completedState }
        if (index < 0) return 0
        inserted[index] = inserted[index].copy(runCompany = company)
        return 1
    }

    override suspend fun deleteFinalizedCompletedRun(runId: String, completedState: StoredRunState): Int {
        duringSavedRunDelete?.invoke()
        failSavedRunDeleteWith?.let { throw it }
        val index = inserted.indexOfFirst {
            it.runId == runId && it.state == completedState && it.activityFinalized &&
                it.finishEpochMillis != null
        }
        if (index < 0) return 0
        inserted.removeAt(index)
        transitions.removeAll { it.runId == runId }
        return 1
    }

    override suspend fun transitionsFor(runId: String): List<RunTransitionEntity> {
        transitionQueryCalls++
        return transitions.filter { it.runId == runId }.sortedBy { it.sequenceNumber }
    }

    override suspend fun countRuns(): Int = inserted.size

    override suspend fun deletePausedRunAtCheckpoint(
        runId: String,
        pausedState: StoredRunState,
        checkpointEpochMillis: Long
    ): Int {
        duringDiscard?.invoke()
        failDiscardWith?.let { throw it }
        val index = inserted.indexOfFirst {
            it.runId == runId && it.state == pausedState && it.finishEpochMillis == null &&
                it.transitionHistoryComplete == true && it.lastCheckpointEpochMillis == checkpointEpochMillis
        }
        if (index < 0) return 0
        inserted.removeAt(index)
        transitions.removeAll { it.runId == runId }
        return 1
    }

    override suspend fun updatePostRunEffortIfCompleted(
        runId: String,
        completedState: StoredRunState,
        effort: PostRunEffort?
    ): Int {
        val index = inserted.indexOfFirst { it.runId == runId && it.state == completedState }
        if (index < 0) return 0
        inserted[index] = inserted[index].copy(postRunEffort = effort)
        return 1
    }

    override suspend fun updateEffortRatingIfCompleted(
        runId: String, completedState: StoredRunState, rating: Int?, now: Long, questionVersion: Int?
    ): Int {
        val index = inserted.indexOfFirst { it.runId == runId && it.state == completedState }
        if (index < 0) return 0
        val old = inserted[index]
        inserted[index] = old.copy(
            postRunEffortRating = rating,
            firstPostRunEffortRating = old.firstPostRunEffortRating ?: old.postRunEffortRating ?: rating,
            postRunEffortRecordedAtEpochMillis = old.postRunEffortRecordedAtEpochMillis
                ?: now.takeIf { rating != null && old.postRunEffortRating == null &&
                    old.firstPostRunEffortRating == null && old.postRunEffortUpdatedAtEpochMillis == null },
            postRunEffortUpdatedAtEpochMillis = now,
            postRunEffortQuestionVersion = questionVersion
        )
        return 1
    }

    /**
     * Mirrors the real discovery query: filter to the two supplied states, then order
     * by official start with the UUID breaking ties.
     *
     * Only the protected query is overridden. The public `findActiveRuns` wrapper is
     * inherited unchanged, so JVM tests exercise the same "which states count as
     * active" decision production uses rather than a second copy of it that could drift.
     *
     * `filter` and `sortedWith` both build a new list, so [inserted] is neither
     * reordered nor otherwise touched. A discovery that rearranged the fake's own
     * storage would be a write, and this operation performs none.
     *
     * The counter and the injectable failure both live here, inside the one protected
     * override, so they see exactly what production sees: the count rises only when the
     * query is genuinely reached through the inherited `findActiveRuns` wrapper, and the
     * injected exception is thrown unchanged rather than wrapped or translated.
     *
     * There is deliberately no hook for making this return a COMPLETED row. The real
     * query cannot match one, so a fake that could would be teaching tests behavior the
     * phone does not have.
     */
    override suspend fun selectRunsInStates(
        runningState: StoredRunState,
        pausedState: StoredRunState
    ): List<RunEntity> {

        // Counted before the failure check, because a query that was asked and then
        // failed was still asked. Counting after would make a failing discovery look
        // like one that never happened.
        discoveryQueryCalls++

        // Before the rows and before the failure, so a parked test observes a query that
        // has genuinely begun and a forced failure still happens with the hook honored.
        duringDiscovery?.invoke()

        failDiscoveryWith?.let { throw it }

        return inserted
            .filter { it.state == runningState || it.state == pausedState }
            .sortedWith(
                compareBy({ it.officialStartEpochMillis }, { it.runId })
            )
    }

    override suspend fun applyStateChange(
        runId: String,
        expectedState: StoredRunState,
        newState: StoredRunState,
        occurredAtEpochMillis: Long
    ): Int {

        // Both hooks run before the row is changed, so a forced failure leaves storage
        // exactly as the inherited orchestration found it. The inherited `pauseRun` and
        // `resumeRun` still do their own reading, checking and event insertion around
        // this call; only the write itself is instrumented.
        duringStateChange?.invoke()
        failStateChangeWith?.let { throw it }

        return updateMatchingRun(runId, expectedState, occurredAtEpochMillis) { stored ->
            stored.copy(
                state = newState,
                lastCheckpointEpochMillis = occurredAtEpochMillis
            )
        }
    }

    override suspend fun applyCompletion(
        runId: String,
        expectedState: StoredRunState,
        completedState: StoredRunState,
        finishEpochMillis: Long,
        finalDistanceMeters: Double?,
        metricSource: MetricSource,
        telemetryCoverage: TelemetryCoverage,
        displayDistanceUnit: DistanceUnit
    ): Int {
        duringCompletion?.invoke()
        failCompletionWith?.let { throw it }

        return updateMatchingRun(runId, expectedState, finishEpochMillis) { stored ->
            stored.copy(
                state = completedState,
                lastCheckpointEpochMillis = finishEpochMillis,
                finishEpochMillis = finishEpochMillis,
                finalDistanceMeters = finalDistanceMeters,
                metricSource = metricSource,
                telemetryCoverage = telemetryCoverage,
                displayDistanceUnit = displayDistanceUnit,
                activityFinalized = false
            )
        }
    }

    override suspend fun insertPendingSplitSnapshot(
        runId: String, pendingStatus: RunSplitStatus, derivationVersion: Int,
        displayUnit: DistanceUnit, completedState: StoredRunState,
        gpsMode: RunTrackingMode, gpsSource: MetricSource
    ): Long = -1L // Split persistence is exercised against actual Room in its own tests.

    override suspend fun highestSequenceNumber(runId: String): Int? =
        transitions.filter { it.runId == runId }.maxOfOrNull { it.sequenceNumber }

    override suspend fun insertTransition(transition: RunTransitionEntity) {

        // Mirrors the real table's composite primary key. Without it the fake would
        // accept a duplicate sequence number that the database would refuse.
        val alreadyUsed = transitions.any {
            it.runId == transition.runId && it.sequenceNumber == transition.sequenceNumber
        }
        check(!alreadyUsed) {
            "Sequence ${transition.sequenceNumber} is already used by run ${transition.runId}."
        }

        transitions += transition
    }

    /**
     * Applies [change] to the one stored run that still matches the conditions the real
     * conditional UPDATE puts in its WHERE clause, and reports how many rows changed.
     */
    private fun updateMatchingRun(
        runId: String,
        expectedState: StoredRunState,
        occurredAtEpochMillis: Long,
        change: (RunEntity) -> RunEntity
    ): Int {
        val index = inserted.indexOfFirst {
            it.runId == runId &&
                it.state == expectedState &&
                it.lastCheckpointEpochMillis <= occurredAtEpochMillis
        }

        if (index < 0) {
            return 0
        }

        inserted[index] = change(inserted[index])
        return 1
    }
}
