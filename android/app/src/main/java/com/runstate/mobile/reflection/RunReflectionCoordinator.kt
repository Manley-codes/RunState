package com.runstate.mobile.reflection

import com.google.gson.GsonBuilder
import com.runstate.mobile.data.local.*
import com.runstate.mobile.weather.RunWeatherSnapshot
import com.runstate.mobile.music.SongPassageRequest
import com.runstate.mobile.music.SongPassageSnapshot
import com.runstate.mobile.music.SongReflectionPlan
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal sealed interface RunReflectionState {
    data object Idle : RunReflectionState
    data class Preparing(val runId: String, val energy: ReflectionBranch? = null) : RunReflectionState
    data class Ready(val runId: String, val text: String, val energy: ReflectionBranch? = null,
        val isTestData: Boolean = true, val passage: SongPassageRequest? = null) : RunReflectionState
    data class Failed(val runId: String, val energy: ReflectionBranch? = null) : RunReflectionState
}

/** Preparation is silent and process-only; it never authorizes reveal or audible playback. */
internal data class ReflectionVoicePreparation(val runId: String, val requestId: String, val text: String) {
    override fun toString() = "ReflectionVoicePreparation[text=redacted]"
}

/** Storage seam for deterministic coordinator tests; Room implements the durable rules. */
internal interface ReflectionStore {
    suspend fun find(runId: String): RunReflectionEntity?
    suspend fun all(): List<RunReflectionEntity>
    suspend fun ensure(record: RunReflectionEntity): RunReflectionEntity
    suspend fun energy(runId: String, branch: ReflectionBranch, now: Long, selectionHeld: Boolean): RunReflectionEntity
    suspend fun defaultSelection(runId: String, now: Long): RunReflectionEntity
    suspend fun waitForEnergyWithoutDeadline(runId: String): RunReflectionEntity
    suspend fun selectForSavedActivity(runId: String): RunReflectionEntity
    suspend fun beginSelectionWindow(runId: String, deadline: Long): RunReflectionEntity
    suspend fun candidates(runId: String, requestId: String, json: String, isTestData: Boolean): Boolean
    suspend fun ready(runId: String, requestId: String, branch: ReflectionBranch, text: String, now: Long): Boolean
    suspend fun fail(runId: String, requestId: String): Boolean
    suspend fun retry(runId: String, requestId: String): RunReflectionEntity?
    suspend fun musicObservations(runId: String): List<RunMusicObservationEntity> = emptyList()
    suspend fun weatherSnapshot(runId: String): RunWeatherSnapshot? = null
    suspend fun songPreparation(runId: String): SongPreparationClaimEntity? = null
    suspend fun songPreparations(runId: String): List<SongPreparationClaimEntity> = listOfNotNull(songPreparation(runId))
    suspend fun selectedCandidates(runId: String, requestId: String, json: String, isTestData: Boolean,
        selectedEvidenceJson: String?): Boolean = candidates(runId, requestId, json, isTestData)
}

internal class RoomReflectionStore(
    private val dao: ReflectionDao,
    private val musicDao: MusicObservationDao? = null,
    private val weatherDao: WeatherDao? = null
) : ReflectionStore {
    override suspend fun find(runId: String) = dao.findByRunId(runId)
    override suspend fun all() = dao.all()
    override suspend fun ensure(record: RunReflectionEntity) = dao.ensurePending(record)
    override suspend fun energy(runId: String, branch: ReflectionBranch, now: Long, selectionHeld: Boolean) =
        if (branch == ReflectionBranch.NO_SELECTION) dao.recordNotSure(runId, now, selectionHeld,
            questionVersion = RunEntity.CURRENT_ENERGY_QUESTION_VERSION)
        else dao.recordEnergy(runId, branch, now, selectionHeld,
            questionVersion = RunEntity.CURRENT_ENERGY_QUESTION_VERSION)
    override suspend fun defaultSelection(runId: String, now: Long) = dao.selectNoSelectionIfDue(runId, now)
    override suspend fun waitForEnergyWithoutDeadline(runId: String) = dao.waitForEnergyWithoutDeadline(runId)
    override suspend fun selectForSavedActivity(runId: String) = dao.selectForSavedActivity(runId)
    override suspend fun beginSelectionWindow(runId: String, deadline: Long) = dao.beginSelectionWindow(runId, deadline)
    override suspend fun candidates(runId: String, requestId: String, json: String, isTestData: Boolean) = dao.saveCandidates(runId, requestId, json, isTestData)
    override suspend fun ready(runId: String, requestId: String, branch: ReflectionBranch, text: String, now: Long) = dao.finalizeReady(runId, requestId, branch, text, now)
    override suspend fun fail(runId: String, requestId: String) = dao.markFailed(runId, requestId)
    override suspend fun retry(runId: String, requestId: String) = dao.retry(runId, requestId)
    override suspend fun musicObservations(runId: String) = musicDao?.observationsFor(runId).orEmpty()
    override suspend fun weatherSnapshot(runId: String) = weatherDao?.find(runId)?.readySnapshot()
    override suspend fun songPreparation(runId: String) = musicDao?.preparationFor(runId)
    override suspend fun songPreparations(runId: String) = musicDao?.preparationsFor(runId).orEmpty()
    override suspend fun selectedCandidates(runId: String, requestId: String, json: String, isTestData: Boolean,
        selectedEvidenceJson: String?) = dao.saveCandidates(runId, requestId, json, isTestData, selectedEvidenceJson)
}

/**
 * Room owns selection and exact final text. The process owns only running work.
 * Network waits never hold the mutation mutex, so Energy can save during generation.
 */
internal class RunReflectionCoordinator(
    private val runDao: RunDao,
    private val store: ReflectionStore,
    private val gateway: ReflectionGateway,
    private val applicationScope: CoroutineScope,
    private val requestIdSupplier: () -> UUID = UUID::randomUUID,
    // Finite values remain a seam for legacy-policy tests, never the production default.
    private val quietWindowMillis: Long = ReflectionDao.UNTIMED_SELECTION_DEADLINE,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    /** The song loaded in Spotify right now: when a saved run first appears, the one its completion pauses. */
    private val songLoadedAtFinish: () -> SongPassageSnapshot? = { null },
    // Kept last: a trailing lambda must keep meaning the quiet delay.
    private val quietDelay: suspend (Long) -> Unit = { delay(it) }
) {
    private val gson = GsonBuilder().serializeNulls().create()
    private val mutex = Mutex()
    private val initialization = Mutex()
    private var initialized = false
    private val requests = mutableSetOf<String>()
    private val timers = mutableSetOf<String>()
    private val effortSheetHolds = mutableSetOf<String>()
    // A very fast or unavailable voice engine can finish before Saved creates its row.
    private val finishedReceipts = mutableMapOf<String, Long>()
    // Keep the first receipt gate if creating its durable reflection row fails. An explicit
    // retry must not reveal a response while that same saved-facts announcement is still playing.
    private val pendingReceiptGates = mutableMapOf<String, Boolean>()
    // Completed Room rows intentionally discard the four unused candidates. Keep the server's
    // pairing acknowledgement only for this process's one automatic arrival playback attempt.
    private val completedSongCues = mutableMapOf<String, Pair<String, String>>()
    private var activeRunId: String? = null
    private val mutableState = MutableStateFlow<RunReflectionState>(RunReflectionState.Idle)
    val state: StateFlow<RunReflectionState> = mutableState.asStateFlow()
    private val mutableVoicePreparation = MutableStateFlow<ReflectionVoicePreparation?>(null)
    val voicePreparation: StateFlow<ReflectionVoicePreparation?> = mutableVoicePreparation.asStateFlow()

    /**
     * Forget presentation-only state after the run and its children were deleted in Room.
     * Admitted provider work may still finish; its conditional storage writes cannot recreate
     * the removed row. Keep request/timer ownership until their existing finally blocks run.
     */
    suspend fun onRunDeleted(runId: String) = mutex.withLock {
        finishedReceipts.remove(runId)
        pendingReceiptGates.remove(runId)
        completedSongCues.remove(runId)
        effortSheetHolds.remove(runId)
        if (activeRunId == runId) {
            activeRunId = null
            mutableVoicePreparation.value = null
            mutableState.value = RunReflectionState.Idle
        }
    }

    /** Recover local replies without silently starting another potentially paid request. */
    suspend fun initialize() = initialization.withLock {
        if (!initialized) {
            store.all().forEach { record ->
                mutex.withLock {
                    // A process restart consumes any interrupted receipt. Recover selection
                    // locally without another audible receipt or provider request.
                    val policy = reconcileActivitySelection(record)
                    val recovered = if (!policy.selectionWindowStarted) {
                        store.beginSelectionWindow(policy.runId, selectionDeadline(nowMillis(), policy))
                    } else policy
                    if (recovered.status == ReflectionStatus.PENDING) {
                        if (recovered.candidatesJson == null) store.fail(recovered.runId, recovered.requestId)
                        else finalizeIfPossible(recovered.runId)
                    }
                }
            }
            initialized = true
        }
    }

    fun onSavedVisible(
        runId: String,
        bridgeReady: Boolean = true,
        awaitingReceipt: Boolean = false,
        bridgeUnavailable: Boolean = false
    ): Job {
        require(!bridgeReady || !bridgeUnavailable) {
            "A reflection connection cannot be both ready and unavailable."
        }
        activeRunId = runId
        pendingReceiptGates.putIfAbsent(runId, awaitingReceipt)
        return applicationScope.launch {
            try {
                initialize()
                mutex.withLock {
                    requireNotNull(ensureSavedRecord(runId))
                    finalizeIfPossible(runId)
                    var record = requireNotNull(store.find(runId))
                    // No configured connection is different from waiting for permission.
                    // Settle it in the same operation that creates the row: a separate
                    // unavailable callback can arrive before the row exists and be lost.
                    // Already prepared replies still work without a connection.
                    if (bridgeUnavailable && record.status == ReflectionStatus.PENDING &&
                        record.candidatesJson == null) {
                        store.fail(runId, record.requestId)
                        record = requireNotNull(store.find(runId))
                    }
                    publish(record)
                    if (record.status == ReflectionStatus.PENDING) {
                        if (record.selectionWindowStarted) {
                            scheduleSelection(runId, record.selectionDeadlineEpochMillis)
                        }
                        if (bridgeReady && record.candidatesJson == null) startRequest(runId)
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { publishFailure(runId) }
        }
    }

    /** Called under mutex. A missing row is recoverable only while its completed parent exists. */
    private suspend fun ensureSavedRecord(runId: String): RunReflectionEntity? {
        store.find(runId)?.let {
            pendingReceiptGates.remove(runId)
            return it
        }
        val run = runDao.findById(runId)?.takeIf { it.state == StoredRunState.COMPLETED } ?: return null
        // Read opted-in metadata only for this first durable evidence snapshot.
        // Later observations, retry and History cannot rewrite what was shared.
        val music = if (run.musicObservationRequested && run.musicReflectionSharingAllowed) {
            try { store.musicObservations(runId) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { emptyList() }
        } else emptyList()
        val weather = try { store.weatherSnapshot(runId)?.takeIf {
            it.targetEpochMillis == run.officialStartEpochMillis
        } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
        // Only the live completion owns a finish-time player snapshot. A missing historical
        // row can use its saved observations, never whatever happens to be playing on Retry.
        val loadedAtFinish = if (pendingReceiptGates.containsKey(runId) &&
            run.musicObservationRequested && run.musicReflectionSharingAllowed) {
            try { songLoadedAtFinish() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
        } else null
        val request = reflectionRequestFromSavedRun(
            requestIdSupplier().toString(), run, runDao.transitionsFor(runId), music, weather,
            store.songPreparation(runId), store.songPreparations(runId), loadedAtFinish)
        val receiptFinishedAt = finishedReceipts[runId]
        return store.ensure(RunReflectionEntity(
            runId = runId, requestId = request.requestId,
            evidenceJson = gson.toJson(request.evidence),
            selectionDeadlineEpochMillis = selectionDeadline(receiptFinishedAt ?: nowMillis()),
            selectionWindowStarted = pendingReceiptGates[runId] != true || receiptFinishedAt != null
        )).also { pendingReceiptGates.remove(runId) }
    }

    fun startWhenBridgeReady(runId: String) = applicationScope.launch {
        try {
            initialize()
            mutex.withLock {
                val record = store.find(runId) ?: return@withLock
                if (record.status == ReflectionStatus.FAILED) store.retry(runId, requestIdSupplier().toString())
                startRequest(runId)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { publishFailure(runId) }
    }

    fun onBridgeUnavailable(runId: String) = applicationScope.launch {
        try {
            initialize()
            mutex.withLock {
                store.find(runId)?.let { store.fail(runId, it.requestId) }
                store.find(runId)?.let(::publish)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { publishFailure(runId) }
    }

    /** Callers that show feedback-save failures can await the real durable write. */
    suspend fun saveEnergy(runId: String, branch: ReflectionBranch) {
        initialize()
        mutex.withLock {
            store.energy(runId, branch, nowMillis(), selectionHeld = runId in effortSheetHolds)
            finalizeIfPossible(runId)
            publish(requireNotNull(store.find(runId)))
        }
    }

    fun selectEnergy(runId: String, branch: ReflectionBranch) = applicationScope.launch {
        try {
            saveEnergy(runId, branch)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { publishFailure(runId) }
    }

    /** Call after Save Activity succeeds. Local selection never delays the durable activity save. */
    fun onActivitySaved(runId: String): Job = applicationScope.launch {
        try {
            initialize()
            mutex.withLock {
                // If the row is not created yet, onSavedVisible reconciles the saved parent later.
                if (store.find(runId) == null) return@withLock
                finalizeIfPossible(runId)
                store.find(runId)?.let(::publish)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { publishFailure(runId) }
    }

    /** Release delivery after facts finish; new completions still wait indefinitely for Energy. */
    fun finishReceipt(runId: String): Job {
        val finishedAt = nowMillis()
        return applicationScope.launch {
            try {
                initialize()
                mutex.withLock {
                    // Keep the actual receipt completion time even if Room is delayed or
                    // a transient write fails. A later local retry uses this same deadline.
                    val originalFinishedAt = finishedReceipts.getOrPut(runId) { finishedAt }
                    val record = store.find(runId) ?: return@withLock
                    val started = store.beginSelectionWindow(runId, selectionDeadline(originalFinishedAt, record))
                    finalizeIfPossible(runId)
                    store.find(runId)?.let(::publish)
                    if (started.status == ReflectionStatus.PENDING) {
                        scheduleSelection(runId, started.selectionDeadlineEpochMillis)
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { publishFailure(runId) }
        }
    }

    /** Keep the quiet no-Energy path pending only while the optional Effort sheet is open. */
    fun setEffortSheetOpen(runId: String, open: Boolean) = applicationScope.launch {
        try {
            initialize()
            mutex.withLock {
                if (open) {
                    // The sheet can open before onSavedVisible has created the pending row.
                    effortSheetHolds.add(runId)
                } else {
                    effortSheetHolds.remove(runId)
                    finalizeIfPossible(runId)
                    store.find(runId)?.let(::publish)
                }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { publishFailure(runId) }
    }

    fun retry(runId: String) = applicationScope.launch {
        try {
            initialize()
            mutex.withLock {
                val record = ensureSavedRecord(runId) ?: return@withLock
                if (!record.selectionWindowStarted) {
                    finishedReceipts[runId]?.let { finishedAt ->
                        store.beginSelectionWindow(runId, selectionDeadline(finishedAt, record))
                    }
                }
                // A failed receipt-window write may leave a PENDING cached family.
                // Repair that local transition before considering another provider call.
                finalizeIfPossible(runId)
                val repaired = store.find(runId) ?: return@withLock
                publish(repaired)
                if (repaired.status == ReflectionStatus.READY || repaired.candidatesJson != null) {
                    return@withLock
                }
                if (runId in requests) return@withLock
                if (repaired.status == ReflectionStatus.FAILED) {
                    store.retry(runId, requestIdSupplier().toString()) ?: return@withLock
                }
                startRequest(runId)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { publishFailure(runId) }
    }

    private fun scheduleSelection(runId: String, deadline: Long) {
        if (deadline == ReflectionDao.UNTIMED_SELECTION_DEADLINE) return
        if (!timers.add(runId)) return
        applicationScope.launch {
            try {
                quietDelay((deadline - nowMillis()).coerceAtLeast(0))
                mutex.withLock {
                    finalizeIfPossible(runId)
                    store.find(runId)?.let(::publish)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { publishFailure(runId) }
            finally { timers.remove(runId) }
        }
    }

    /** Called under mutex; request ownership is reserved before launching network work. */
    private suspend fun startRequest(runId: String) {
        val record = store.find(runId) ?: return
        if (record.status != ReflectionStatus.PENDING || record.candidatesJson != null || !requests.add(runId)) return
        publish(record)
        if (record.selectionWindowStarted) {
            scheduleSelection(runId, record.selectionDeadlineEpochMillis)
        }
        applicationScope.launch {
            try {
                val evidence = gson.fromJson(record.evidenceJson, CompletedRunEvidence::class.java)
                val candidates = gateway.request(ReflectionApiRequest(record.requestId, runId, evidence))
                val selected = if (candidates.selectedSongId != null || evidence.selectedSongId != null ||
                    evidence.songSelectionMethod != null) evidence.withSongSelection(candidates) else evidence
                val curatedAck = candidates.songCueId?.takeIf { id ->
                    selected.songPlaybackReceipt == null && selected.songPassage?.cueId == id &&
                        selected.musicContext.songCue?.source == "RUNSTATE_CURATED" &&
                        selected.musicContext.songCue.cueId == id
                }
                val frozen = if (selected.acknowledgedCuratedCueId == curatedAck) selected
                    else selected.copy(acknowledgedCuratedCueId = curatedAck)
                val selectedEvidence = if (frozen === evidence) null else gson.toJson(frozen)
                mutex.withLock {
                    store.selectedCandidates(runId, record.requestId, gson.toJson(candidates), candidates.isTestData,
                        selectedEvidence)
                    finalizeIfPossible(runId)
                    store.find(runId)?.let(::publish)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                mutex.withLock {
                    store.fail(runId, record.requestId)
                    store.find(runId)?.let(::publish)
                }
            } finally { requests.remove(runId) }
        }
    }

    private suspend fun finalizeIfPossible(runId: String) {
        val beforeSelection = reconcileActivitySelection(store.find(runId) ?: return)
        if (!beforeSelection.selectionWindowStarted) return
        val record = if (runId in effortSheetHolds && beforeSelection.selectedBranch == null) {
            beforeSelection
        } else {
            store.defaultSelection(runId, nowMillis())
        }
        if (record.status != ReflectionStatus.PENDING) return
        val branch = record.selectedBranch
        if (branch == null) {
            scheduleSelection(runId, record.selectionDeadlineEpochMillis)
            return
        }
        val json = record.candidatesJson ?: return
        val candidates = gson.fromJson(json, ReflectionCandidates::class.java)
        val text = when (branch) {
            ReflectionBranch.SPENT -> candidates.spent
            ReflectionBranch.FEELING_GOOD -> candidates.feelingGood
            ReflectionBranch.POWERED_UP -> candidates.poweredUp
            ReflectionBranch.NO_SELECTION -> candidates.noSelection
        }
        if (store.ready(runId, record.requestId, branch, text, nowMillis())) {
            (candidates.songSnippet?.takeIf { it.version == 2 }?.cueId ?: candidates.songCueId)
                ?.let { completedSongCues[runId] = record.requestId to it }
        }
    }

    private fun selectionDeadline(startedAt: Long, existing: RunReflectionEntity? = null): Long {
        if (existing?.selectionDeadlineEpochMillis == ReflectionDao.UNTIMED_SELECTION_DEADLINE ||
            (existing == null && quietWindowMillis == ReflectionDao.UNTIMED_SELECTION_DEADLINE)) {
            return ReflectionDao.UNTIMED_SELECTION_DEADLINE
        }
        // Old finite-policy rows that already chose a branch retain their receipt behavior.
        val duration = quietWindowMillis.takeUnless { it == ReflectionDao.UNTIMED_SELECTION_DEADLINE } ?: 6_000L
        return startedAt + duration
    }

    /** Repair a crash between Save and its callback, or promote only an unanswered legacy draft. */
    private suspend fun reconcileActivitySelection(record: RunReflectionEntity): RunReflectionEntity {
        if (record.status == ReflectionStatus.READY) return record
        val untimed = record.selectionDeadlineEpochMillis == ReflectionDao.UNTIMED_SELECTION_DEADLINE
        val canPromote = !untimed && quietWindowMillis == ReflectionDao.UNTIMED_SELECTION_DEADLINE &&
            record.status == ReflectionStatus.PENDING && record.selectedBranch == null && record.postRunEnergy == null
        val canFinishSaved = untimed && (record.selectedBranch == null || !record.selectionWindowStarted)
        if (!canPromote && !canFinishSaved) return record
        val run = runDao.findById(record.runId)?.takeIf { it.state == StoredRunState.COMPLETED } ?: return record
        return when {
            canPromote && !run.activityFinalized -> store.waitForEnergyWithoutDeadline(record.runId)
            canFinishSaved && run.activityFinalized -> store.selectForSavedActivity(record.runId)
            else -> record
        }
    }

    private fun publish(record: RunReflectionEntity) {
        if (activeRunId != record.runId) return
        // An explicit first Energy choice is immutable even while the receipt holds READY.
        // Do not guess a branch or synthesize the whole family while Energy is unanswered.
        val selectedText = when {
            record.status == ReflectionStatus.READY -> record.text
            record.status == ReflectionStatus.PENDING && record.selectedBranch != null &&
                record.candidatesJson != null -> {
                val candidates = gson.fromJson(record.candidatesJson, ReflectionCandidates::class.java)
                when (record.selectedBranch) {
                    ReflectionBranch.SPENT -> candidates.spent
                    ReflectionBranch.FEELING_GOOD -> candidates.feelingGood
                    ReflectionBranch.POWERED_UP -> candidates.poweredUp
                    ReflectionBranch.NO_SELECTION -> candidates.noSelection
                    null -> null
                }
            }
            else -> null
        }
        mutableVoicePreparation.value = selectedText?.let {
            ReflectionVoicePreparation(record.runId, record.requestId, it)
        }
        mutableState.value = when (record.status) {
            ReflectionStatus.PENDING -> RunReflectionState.Preparing(record.runId, record.postRunEnergy)
            ReflectionStatus.READY -> RunReflectionState.Ready(record.runId, requireNotNull(record.text),
                record.postRunEnergy, record.isTestData, pairedPassageFor(record,
                    completedSongCues[record.runId]?.takeIf { it.first == record.requestId }?.second))
            ReflectionStatus.FAILED -> RunReflectionState.Failed(record.runId, record.postRunEnergy)
        }
    }

    private fun publishFailure(runId: String) {
        if (activeRunId == runId) {
            mutableVoicePreparation.value = null
            mutableState.value = RunReflectionState.Failed(runId)
        }
    }
}

/** Only a server-acknowledged cue paired with this frozen evidence can launch recorded music. */
internal fun pairedPassageFor(record: RunReflectionEntity, acknowledgedCueId: String? = null,
                             savedEvidence: CompletedRunEvidence? = null): SongPassageRequest? {
    if (record.status != ReflectionStatus.READY || record.isTestData) return null
    return try {
        val evidence = savedEvidence ?: GsonBuilder().create().fromJson(record.evidenceJson, CompletedRunEvidence::class.java)
        val plan = evidence.songPassage ?: return null
        // Explicit no-clip for the song paused at the finish, on every path, including saved backup plans.
        if (evidence.songCandidates.orEmpty().any { it.loadedAtFinish && it.isSongOf(plan) }) return null
        val receipt = evidence.songPlaybackReceipt
        if (receipt != null) {
            if (receipt.version != 2 || acknowledgedCueId != receipt.cueId ||
                plan.playbackReceiptId != receipt.cueId || !evidence.songSnippetLookupAllowed) return null
            val candidate = evidence.songCandidates.orEmpty().singleOrNull { it.candidateId == evidence.selectedSongId }
                ?: return null
            validateSongSnippet(receipt, candidate, true, allowFallbacks = true)
            val recording = candidate.recording ?: return null
            if (evidence.musicContext.state != "MUSIC" || evidence.musicContext.provenance != "MEDIA_SESSION_PARTIAL" ||
                plan.spotifyTrackUri != recording.spotifyTrackUri || plan.observedDurationMillis != recording.durationMillis ||
                !plan.allowTrackSwitch || plan.trackTitle != candidate.musicContext.trackTitle ||
                plan.artistName != candidate.musicContext.artistName || evidence.musicContext.trackTitle != plan.trackTitle ||
                evidence.musicContext.artistName != plan.artistName) return null
            val curated = candidate.songPassage?.takeIf { it.allowTrackSwitch }
            if (curated != null) {
                if (plan != curated.copy(playbackReceiptId = receipt.cueId)) return null
            } else if (plan.cueId != receipt.cueId || plan.timingSource != receipt.source ||
                plan.timingSourceId != receipt.sourceId || plan.timingVersion != 2 ||
                plan.startPositionMillis != receipt.startPositionMillis || plan.durationMillis != receipt.durationMillis) return null
            return plan.passage()
        }
        val music = evidence.musicContext
        val cue = music.songCue ?: return null
        if (acknowledgedCueId != cue.cueId || cue.cueId != plan.cueId ||
            music.state != "MUSIC" || music.provenance != "MEDIA_SESSION_PARTIAL" ||
            music.trackTitle != plan.trackTitle || music.artistName != plan.artistName ||
            cue.source !in setOf("RUNSTATE_CURATED", "LRCLIB")) return null
        if (cue.source == "LRCLIB") {
            val candidate = evidence.songCandidates.orEmpty().singleOrNull { it.candidateId == evidence.selectedSongId }
                ?: return null
            val recording = candidate.recording ?: return null
            if (!evidence.songSnippetLookupAllowed || plan.timingSource != "LRCLIB" || plan.timingVersion != 1 ||
                plan.songStudyVersion < 1 || !plan.allowTrackSwitch ||
                plan.spotifyTrackUri != recording.spotifyTrackUri || plan.observedDurationMillis != recording.durationMillis ||
                music.trackTitle != candidate.musicContext.trackTitle || music.artistName != candidate.musicContext.artistName ||
                plan.timingSourceId?.matches(Regex("[1-9][0-9]{0,18}")) != true ||
                plan.startPositionMillis < 0 || plan.durationMillis !in 2_000..10_000 ||
                plan.startPositionMillis > recording.durationMillis - plan.durationMillis ||
                plan.cueId != "lrclib_v1_${plan.timingSourceId}_${plan.startPositionMillis}_${plan.startPositionMillis + plan.durationMillis}") return null
        }
        plan.passage()
    } catch (_: Exception) {
        // Old or damaged optional metadata never prevents reading the exact saved reflection.
        null
    }
}

private fun ReflectionSongCandidate.isSongOf(plan: SongReflectionPlan): Boolean {
    fun key(value: String?) = value?.trim()?.lowercase()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() }
    return recording?.spotifyTrackUri?.let { it == plan.spotifyTrackUri } == true ||
        key(musicContext.trackTitle) != null && key(musicContext.trackTitle) == key(plan.trackTitle) &&
        key(musicContext.artistName) == key(plan.artistName)
}
