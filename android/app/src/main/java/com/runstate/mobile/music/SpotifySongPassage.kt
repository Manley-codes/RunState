package com.runstate.mobile.music

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

private const val MAX_TRACK_MILLIS = 24 * 60 * 60 * 1_000L

/**
 * Native and App Remote reports can represent the same canonical recording at different
 * precision. A subsecond difference cannot identify a different recording when its exact
 * Spotify URI is unchanged. Legacy/title-only identities retain the original 1 ms allowance.
 * Always compare with the admitted duration, so successive small changes cannot accumulate.
 */
internal fun sameSpotifyRecordingDuration(first: Long, next: Long, mediaId: String? = null): Boolean =
    first in 1_000..MAX_TRACK_MILLIS && next in 1_000..MAX_TRACK_MILLIS &&
        abs(first - next) <= if (canonicalSpotifyTrackUri(mediaId) != null) 999L else 1L

/** Only canonical track identities actually observed on the device may select another recording. */
internal fun canonicalSpotifyTrackUri(value: String?): String? = value?.takeIf {
    it.matches(Regex("spotify:track:[A-Za-z0-9]{22}"))
}

/** Match the listener's canonical ID/URI fallback, retaining old IDs only for current-song use. */
internal fun spotifySessionMediaId(mediaId: String?, mediaUri: String?): String? =
    canonicalSpotifyTrackUri(mediaId) ?: canonicalSpotifyTrackUri(mediaUri) ?: mediaId

/** A short passage, with optional explicit permission to load its observed exact recording. */
internal data class SongPassageRequest(
    val trackTitle: String,
    val artistName: String,
    val startPositionMillis: Long,
    val durationMillis: Long = 10_000,
    val spotifyMediaId: String? = null,
    val allowTrackSwitch: Boolean = false,
    val observedDurationMillis: Long? = null,
    /**
     * The runner's music was playing until RunState paused it for the spoken reflection. A
     * paused original then resumes after the passage, as it would have without the pause.
     */
    val resumePausedOriginal: Boolean = false,
    /** Run completion restores the original song paused until the runner saves the activity. */
    val keepOriginalPaused: Boolean = false,
    /** A switched song remains paused until Save can restore the originally playing recording. */
    val deferOriginalRestore: Boolean = false
) {
    init {
        require(trackTitle.isNotBlank() && artistName.isNotBlank())
        require(startPositionMillis >= 0 && durationMillis in 1_000..10_000)
        require(spotifyMediaId == null || spotifyMediaId.isNotBlank())
        require(observedDurationMillis == null || observedDurationMillis in 1_000..MAX_TRACK_MILLIS)
        require(!allowTrackSwitch || canonicalSpotifyTrackUri(spotifyMediaId) != null && observedDurationMillis != null)
        require(!deferOriginalRestore || keepOriginalPaused)
    }
}

internal enum class SongPassageStatus { FINISHED, UNAVAILABLE, INTERRUPTED, FAILED }
internal data class DeferredSongPassageRestore(
    val original: SongPassageSnapshot,
    val pausedSelection: SongPassageSnapshot
)
internal data class SongPassageResult(
    val status: SongPassageStatus,
    val playbackRestored: Boolean = false,
    val deferredRestore: DeferredSongPassageRestore? = null
)
internal enum class PassagePlayback { PLAYING, PAUSED, OTHER }

/** Optional test diagnostics contain enums and bounded timing differences only, never media identity. */
internal enum class SongPassageStage {
    ADMISSION, INITIAL_PAUSE, TRACK_LOAD, ENTRANCE_SEEK, ENTRANCE_PLAY, PLAYING, ENDING_PAUSE,
    RESTORE_DELAY, RESTORE_TRACK, RESTORE_SEEK, RESTORE_PLAY, CLEANUP
}
internal enum class SongPassageReason {
    ENTERED, FINISHED, OWNER_BUSY, SESSION_MISSING, REQUEST_MISMATCH, INVALID_DURATION,
    INVALID_POSITION, PLAYBACK_CHANGED, POSITION_DRIFT, CAPABILITY_CHANGED, CONFIRM_TIMEOUT,
    STOPPED, CANCELLED, TRANSPORT_ERROR, SOURCE_CHANGED, SESSION_CHANGED, MEDIA_ID_CHANGED,
    TITLE_CHANGED, ARTIST_CHANGED, DURATION_CHANGED, CLEANUP_PAUSE_SENT, CLEANUP_NOT_REQUIRED,
    TRACK_LOAD_UNSUPPORTED, TRACK_LOAD_TIMEOUT
}
internal data class SongPassageDiagnostic(
    val stage: SongPassageStage,
    val reason: SongPassageReason,
    val playback: PassagePlayback? = null,
    val stageElapsedMillis: Long = 0L,
    val positionErrorMillis: Long? = null,
    val positionUpdateAgeMillis: Long? = null,
    /** Bounded change from the admitted duration; no song identity is included. */
    val durationDeltaMillis: Long? = null,
    /** Retained across ending/restoration; these are timing deltas, never track positions. */
    val entrancePositionErrorMillis: Long? = null,
    val playingElapsedMillis: Long? = null,
    val endingPositionErrorMillis: Long? = null,
    val pausedEndingPositionErrorMillis: Long? = null
)

/** Position is the player's reported position, extrapolated only while it reports playing. */
internal data class SongPassageSnapshot(
    val sessionKey: Any,
    val sourcePackage: String,
    val mediaId: String?,
    val title: String?,
    val artist: String?,
    val durationMillis: Long,
    val positionMillis: Long,
    val playback: PassagePlayback,
    val canPause: Boolean,
    val canPlay: Boolean,
    val canSeek: Boolean,
    /** Relative age of the player's position report; null means it supplied no usable clock. */
    val positionUpdateAgeMillis: Long? = null,
    val canPrepareTrack: Boolean = false,
    val canPlayTrack: Boolean = false
)

internal interface SongPassageSession {
    /** The observed exact URI can stabilize provider-specific title/artist presentation. */
    fun expectTrack(request: SongPassageRequest) = Unit
    /** Refresh optional asynchronous transports before the controller takes its baseline. */
    suspend fun prepareForPlayback() = Unit
    /** Null means missing/ambiguous/unreadable access, never a fabricated current song. */
    fun snapshot(): SongPassageSnapshot?
    fun pause()
    fun seekTo(positionMillis: Long)
    fun play()
    /** True means a supported command was dispatched, not that the requested song is loaded. */
    fun prepareFromTrackUri(uri: String): Boolean = false
    fun playFromTrackUri(uri: String): Boolean = false
    /** Start a different recording at a deliberate position without a load-pause-play cycle. */
    fun playFromTrackUriAtPosition(uri: String, positionMillis: Long): Boolean = false
    /** Best-effort cancellation of our pending selection; a foreign player can ignore this request. */
    fun cancelPendingTrackLoad() { pause() }
    /** Release a transport lease only after bounded containment of an outstanding load. */
    suspend fun release() = Unit
}

internal interface PassageClock {
    fun nowMillis(): Long
    suspend fun waitMillis(millis: Long)
}

internal const val SONG_PASSAGE_RETURN_GAP_MILLIS = 1_200L

private object RealPassageClock : PassageClock {
    override fun nowMillis() = System.nanoTime() / 1_000_000
    override suspend fun waitMillis(millis: Long) = delay(millis)
}

/**
 * One foreground owner, called from the UI's coroutine. Stop/cancellation never resumes music.
 * A completed passage restores the prior recording, position and playing/paused state. A failed
 * entrance seek can recover that state only while the selected recording is still owned/paused.
 * No position, title, URI, or provider exception is logged. Timings are software bounds, not a
 * guarantee of sample-accurate audible playback from another app.
 */
internal class SpotifySongPassageController(
    private val session: SongPassageSession,
    private val clock: PassageClock = RealPassageClock,
    /** Releases the retained pause only after the chosen player's play command is dispatched. */
    private val onEntranceReady: () -> Unit = {},
    /** Arms the completion for the chosen player's focus request while retaining its pause. */
    private val onEntranceStarting: () -> Unit = {},
    private val quiescePausedBeforeEntry: Boolean = false,
    /** Called just before the chosen song is started audibly to load it; its player then takes focus. */
    private val onAudibleTrackLoad: () -> Unit = {},
    /** Called once an audibly loaded song is paused again at its start, before the entrance seek. */
    private val onAudibleTrackContained: () -> Unit = {},
    private val pauseBeforeMusicReturns: Boolean = false,
    /** Starts the optional local closing cue after a confirmed ending pause. Zero means silence. */
    private val onPassageEnded: () -> Long = { 0L },
    // Kept last: existing callers pass the diagnostic observer as a trailing lambda.
    private val diagnosticObserver: (SongPassageDiagnostic) -> Unit = {}
) {
    private class Owner(var initial: SongPassageSnapshot) {
        @Volatile var stopped = false
        var changedPlayback = false
        var expectedPosition = initial.positionMillis
        var expectedAt = 0L
        var expectsPlaying = false
        var pendingPlay = false
        var stage = SongPassageStage.ADMISSION
        var stageStartedAt = 0L
        var diagnosticTarget: Long? = null
        var lastPlayback: PassagePlayback? = null
        var lastPositionError: Long? = null
        var lastPositionAge: Long? = null
        var lastDurationDelta: Long? = null
        var entrancePositionError: Long? = null
        var playingStartedAt: Long? = null
        var playingElapsed: Long? = null
        var endingPositionError: Long? = null
        var pausedEndingPositionError: Long? = null
        var failureReason: SongPassageReason? = null
        var switchedTrack = false
        var restoreAttempted = false
        var ownedPausedPosition = initial.positionMillis
        var loadingFrom: SongPassageSnapshot? = null
    }
    private var owner: Owner? = null

    fun stop() { owner?.stopped = true }

    suspend fun play(request: SongPassageRequest): SongPassageResult {
        if (owner != null) {
            report(null, SongPassageReason.OWNER_BUSY)
            return SongPassageResult(SongPassageStatus.UNAVAILABLE)
        }
        val initial = try { session.snapshot() } catch (_: RuntimeException) {
            report(null, SongPassageReason.TRANSPORT_ERROR)
            return SongPassageResult(SongPassageStatus.UNAVAILABLE)
        } ?: run {
            report(null, SongPassageReason.SESSION_MISSING)
            return SongPassageResult(SongPassageStatus.UNAVAILABLE)
        }
        val sameRequestedTrack = matches(request, initial)
        val maySwitch = !sameRequestedTrack && request.allowTrackSwitch &&
            canonicalSpotifyTrackUri(request.spotifyMediaId) != null &&
            canonicalSpotifyTrackUri(initial.mediaId) != null && request.spotifyMediaId != initial.mediaId &&
            initial.sourcePackage == SPOTIFY_PACKAGE && (initial.canPrepareTrack || initial.canPlayTrack)
        val targetDuration = if (sameRequestedTrack) initial.durationMillis else request.observedDurationMillis ?: 0L
        if ((!sameRequestedTrack && !maySwitch) || initial.durationMillis !in 1_000..MAX_TRACK_MILLIS ||
            targetDuration !in 1_000..MAX_TRACK_MILLIS ||
            (sameRequestedTrack && request.observedDurationMillis?.let {
                !sameSpotifyRecordingDuration(it, initial.durationMillis, request.spotifyMediaId)
            } == true) ||
            initial.positionMillis !in 0..initial.durationMillis ||
            initial.playback == PassagePlayback.OTHER || !initial.canSeek ||
            (initial.playback == PassagePlayback.PLAYING && !initial.canPause) ||
            request.startPositionMillis > targetDuration - request.durationMillis - 2_000) {
            val reason = when {
                !sameRequestedTrack && !maySwitch -> if (request.allowTrackSwitch &&
                    !initial.canPrepareTrack && !initial.canPlayTrack) SongPassageReason.TRACK_LOAD_UNSUPPORTED
                    else SongPassageReason.REQUEST_MISMATCH
                initial.durationMillis !in 1_000..MAX_TRACK_MILLIS -> SongPassageReason.INVALID_DURATION
                initial.positionMillis !in 0..initial.durationMillis -> SongPassageReason.INVALID_POSITION
                initial.playback == PassagePlayback.OTHER -> SongPassageReason.PLAYBACK_CHANGED
                !initial.canSeek || (initial.playback == PassagePlayback.PLAYING && !initial.canPause) ->
                    SongPassageReason.CAPABILITY_CHANGED
                else -> SongPassageReason.INVALID_DURATION
            }
            report(null, reason)
            return SongPassageResult(SongPassageStatus.UNAVAILABLE)
        }
        // Completion keeps its pause even if the player's admission report arrives before focus pauses it.
        val restoreTarget = when {
            request.keepOriginalPaused -> initial.copy(playback = PassagePlayback.PAUSED)
            request.resumePausedOriginal && initial.playback == PassagePlayback.PAUSED ->
                initial.copy(playback = PassagePlayback.PLAYING)
            else -> initial
        }
        val current = Owner(initial).also { it.stageStartedAt = clock.nowMillis() }
        owner = current
        var completed = false
        try {
            if (initial.playback == PassagePlayback.PLAYING || quiescePausedBeforeEntry) {
                enter(current, SongPassageStage.INITIAL_PAUSE)
                if (!checked(current).canPause && initial.playback == PassagePlayback.PLAYING)
                    throw PassageInterrupted(SongPassageReason.CAPABILITY_CHANGED)
                current.changedPlayback = true
                session.pause()
                await(current) { it.playback == PassagePlayback.PAUSED }
            }
            var directPlaying: SongPassageSnapshot? = null
            if (maySwitch) {
                val beforeLoad = checked(current)
                if (beforeLoad.playback != PassagePlayback.PAUSED ||
                    abs(beforeLoad.positionMillis - initial.positionMillis) > POSITION_TOLERANCE)
                    throw PassageInterrupted(SongPassageReason.POSITION_DRIFT)
                val expected = beforeLoad.copy(mediaId = request.spotifyMediaId, title = request.trackTitle,
                    artist = request.artistName, durationMillis = targetDuration, positionMillis = 0L)
                current.switchedTrack = true
                if (request.deferOriginalRestore && !beforeLoad.canPrepareTrack) {
                    directPlaying = startSwitchedPassage(current, beforeLoad, expected,
                        request.startPositionMillis)
                } else {
                    loadTrack(current, beforeLoad, expected, SongPassageStage.TRACK_LOAD)
                    // An audible load is paused again at the song's start. The shared speech pause may take
                    // its hold back until the entrance; if that ends the completion, the next check stops us.
                    if (!beforeLoad.canPrepareTrack) onAudibleTrackContained()
                }
            }
            val endPositionMillis = request.startPositionMillis + request.durationMillis
            val playing = if (directPlaying != null) directPlaying else {
                var paused = checked(current)
                if (paused.playback != PassagePlayback.PAUSED || !paused.canSeek || !paused.canPlay) {
                    throw PassageInterrupted(if (paused.playback != PassagePlayback.PAUSED)
                        SongPassageReason.PLAYBACK_CHANGED else SongPassageReason.CAPABILITY_CHANGED)
                }
                enter(current, SongPassageStage.ENTRANCE_SEEK, request.startPositionMillis)
                current.changedPlayback = true
                session.seekTo(request.startPositionMillis)
                paused = await(current) { it.playback == PassagePlayback.PAUSED &&
                    abs(it.positionMillis - request.startPositionMillis) <= POSITION_TOLERANCE }
                // A tolerated early seek must not consume the last words of the requested window.
                // At the maximum clip length there is no room to start early: correct once while
                // still silent, then refuse an entrance that cannot reach the end within our budget.
                if (endPositionMillis - paused.positionMillis > MAX_PLAYING_MILLIS) {
                    session.seekTo(request.startPositionMillis)
                    paused = await(current) { it.playback == PassagePlayback.PAUSED &&
                        abs(it.positionMillis - request.startPositionMillis) <= POSITION_TOLERANCE &&
                        endPositionMillis - it.positionMillis <= MAX_PLAYING_MILLIS }
                }
                current.entrancePositionError = paused.positionMillis - request.startPositionMillis
                if (!paused.canPlay) throw PassageInterrupted(SongPassageReason.CAPABILITY_CHANGED)
                checked(current)
                // Retain focus through the command itself. Abandoning it first can let Spotify resume
                // a paused recording for a frame before RunState dispatches the deliberate entrance.
                onEntranceStarting()
                coroutineContext.ensureActive()
                if (current.stopped || owner !== current) throw PassageInterrupted(SongPassageReason.STOPPED)
                current.expectedPosition = request.startPositionMillis
                current.expectedAt = clock.nowMillis()
                current.expectsPlaying = true
                current.pendingPlay = true
                enter(current, SongPassageStage.ENTRANCE_PLAY)
                session.play()
                onEntranceReady()
                await(current) { it.playback == PassagePlayback.PLAYING &&
                    hasFreshPlaybackReport(current, it) }.also {
                    if (!isConfirmedPlay(current, it)) throw PassageInterrupted(playbackFailure(it))
                }
            }
            current.pendingPlay = false
            current.expectedPosition = playing.positionMillis
            current.expectedAt = clock.nowMillis()
            current.expectsPlaying = true
            current.playingStartedAt = current.expectedAt
            enter(current, SongPassageStage.PLAYING)
            // Admission already bounds start + duration below the validated (at most 24 h)
            // track length, so this addition cannot overflow. A late seek/PLAYING report must
            // consume the selected passage, not move its editorial ending further into the song.
            val remainingMillis = (endPositionMillis - playing.positionMillis).coerceAtLeast(0L)
            if (remainingMillis > MAX_PLAYING_MILLIS)
                throw PassageInterrupted(SongPassageReason.POSITION_DRIFT)
            // Position is decisive. The existing report tolerance gives a delayed position a
            // bounded chance to catch up, but never adds a tail after the requested endpoint.
            val finishAt = current.expectedAt + minOf(MAX_PLAYING_MILLIS,
                remainingMillis + POSITION_TOLERANCE)
            while (clock.nowMillis() < finishAt) {
                val snapshot = checked(current)
                if (!isOwnedPlaying(current, snapshot)) throw PassageInterrupted(playbackFailure(snapshot))
                val positionRemaining = endPositionMillis - snapshot.positionMillis
                if (positionRemaining <= 0L) break
                // The absolute endpoint and the finite playback cap both remain enforced.
                clock.waitMillis(minOf(POLL_MILLIS, positionRemaining,
                    finishAt - clock.nowMillis()).coerceAtLeast(1))
            }
            val finalPlaying = checked(current)
            if (!isOwnedPlaying(current, finalPlaying)) throw PassageInterrupted(playbackFailure(finalPlaying))
            current.playingElapsed = (clock.nowMillis() - current.expectedAt).coerceIn(0L, 120_000L)
            current.endingPositionError = (finalPlaying.positionMillis - endPositionMillis)
                .coerceIn(-MAX_TRACK_MILLIS, MAX_TRACK_MILLIS)
            if (finalPlaying.positionMillis < endPositionMillis)
                throw PassageInterrupted(SongPassageReason.CONFIRM_TIMEOUT)
            enter(current, SongPassageStage.ENDING_PAUSE)
            // We confirmed our own playback. A missing advertised action must not suppress the
            // bounded pause attempt; the following same-recording PAUSED confirmation is decisive.
            val pauseRequestedAt = clock.nowMillis()
            session.pause()
            val ended = await(current) { it.playback == PassagePlayback.PAUSED }
            current.pausedEndingPositionError = (ended.positionMillis - endPositionMillis)
                .coerceIn(-MAX_TRACK_MILLIS, MAX_TRACK_MILLIS)
            current.expectsPlaying = false
            // A late pause can leave the song past its cue while still following our playback.
            // A jump outside that elapsed trajectory belongs to the listener.
            val pauseElapsed = (clock.nowMillis() - pauseRequestedAt).coerceAtLeast(0L)
            val advance = ended.positionMillis - finalPlaying.positionMillis
            if (advance !in -POSITION_TOLERANCE..(pauseElapsed + POSITION_TOLERANCE))
                throw PassageInterrupted(SongPassageReason.POSITION_DRIFT)
            current.expectedPosition = ended.positionMillis
            val rest = pauseBeforeMusicReturns && restoreTarget.playback == PassagePlayback.PLAYING
            waitBeforeRestore(current, endPositionMillis, rest)
            // Spotify App Remote cannot silently load another recording. During run completion,
            // leave the finished excerpt paused and restore the originally playing song only when
            // Save Activity deliberately returns playback. This removes the audible load-and-pause
            // fragment that otherwise occurs before the runner saves.
            if (request.deferOriginalRestore && current.switchedTrack) {
                val pausedSelection = checked(current)
                completed = true
                report(current, SongPassageReason.FINISHED)
                return SongPassageResult(SongPassageStatus.FINISHED,
                    deferredRestore = DeferredSongPassageRestore(initial, pausedSelection))
            }
            restoreOriginal(current, restoreTarget)
            completed = true
            report(current, SongPassageReason.FINISHED)
            return SongPassageResult(SongPassageStatus.FINISHED, playbackRestored = true)
        } catch (cancelled: CancellationException) {
            report(current, SongPassageReason.CANCELLED)
            throw cancelled
        } catch (interrupted: PassageInterrupted) {
            current.failureReason = interrupted.reason
            report(current, interrupted.reason)
            completed = recoverPausedSelection(current, restoreTarget, interrupted.reason)
            return SongPassageResult(SongPassageStatus.INTERRUPTED, playbackRestored = completed)
        } catch (_: RuntimeException) {
            current.failureReason = SongPassageReason.TRANSPORT_ERROR
            report(current, SongPassageReason.TRANSPORT_ERROR)
            completed = recoverPausedSelection(current, restoreTarget, SongPassageReason.TRANSPORT_ERROR)
            return SongPassageResult(SongPassageStatus.FAILED, playbackRestored = completed)
        } finally {
            // Leaving cannot resume music. Cancel our unconfirmed play on the same valid recording,
            // including a wrong reported entrance. Once confirmed, preserve a user seek by requiring
            // our trajectory; that also covers buffering that may otherwise play after we leave.
            if (!completed && current.changedPlayback && current.expectsPlaying) {
                withContext(NonCancellable) {
                    try {
                        enter(current, SongPassageStage.CLEANUP)
                        val snapshot = session.snapshot()
                        snapshot?.let { sampleDiagnostic(current, it) }
                        val durationOnlyContainment = snapshot != null &&
                            current.failureReason == SongPassageReason.DURATION_CHANGED &&
                            !current.initial.mediaId.isNullOrBlank() &&
                            sameIdentity(current.initial, snapshot) &&
                            snapshot.durationMillis in 1_000..MAX_TRACK_MILLIS &&
                            (current.pendingPlay || snapshot.playback == PassagePlayback.PLAYING ||
                                snapshot.playback == PassagePlayback.OTHER) &&
                            isOnExpectedTrajectory(current, snapshot)
                        val pendingSelectionContainment = snapshot != null && current.loadingFrom?.let { before ->
                            sameRecording(before, snapshot) && snapshot.playback != PassagePlayback.PLAYING &&
                                (snapshot.playback == PassagePlayback.OTHER ||
                                    abs(snapshot.positionMillis - before.positionMillis) <= POSITION_TOLERANCE)
                        } == true
                        val pendingTargetContainment = snapshot != null && current.loadingFrom != null &&
                            snapshot.sourcePackage == SPOTIFY_PACKAGE && snapshot.sessionKey == current.initial.sessionKey &&
                            canonicalSpotifyTrackUri(snapshot.mediaId) != null && snapshot.mediaId == current.initial.mediaId &&
                            (snapshot.positionMillis in 0..((clock.nowMillis() - current.expectedAt)
                                .coerceAtLeast(0L) + POSITION_TOLERANCE) ||
                                snapshot.playback == PassagePlayback.OTHER && snapshot.positionMillis < 0L)
                        if (snapshot != null && (pendingSelectionContainment || pendingTargetContainment || durationOnlyContainment ||
                            (sameRecording(current.initial, snapshot) &&
                            (isOwnedPlaying(current, snapshot) ||
                                (current.pendingPlay && current.loadingFrom == null &&
                                    snapshot.positionMillis in 0..snapshot.durationMillis) ||
                                (snapshot.playback == PassagePlayback.OTHER &&
                                    isOnExpectedTrajectory(current, snapshot)))))) {
                            // The pause action may not be advertised until pending play completes.
                            // This command only cancels our outstanding play; it never resumes music.
                            // A duration-only failure still aborts the clip. It may cancel our own
                            // trajectory on the otherwise identical recording, never restore it.
                            if (pendingSelectionContainment || pendingTargetContainment) session.cancelPendingTrackLoad()
                            else session.pause()
                            report(current, SongPassageReason.CLEANUP_PAUSE_SENT)
                        } else {
                            report(current, when {
                                snapshot == null -> SongPassageReason.SESSION_MISSING
                                !sameRecording(current.initial, snapshot) -> identityFailure(current.initial, snapshot)
                                snapshot.positionMillis !in 0..snapshot.durationMillis -> SongPassageReason.INVALID_POSITION
                                snapshot.playback != PassagePlayback.PLAYING -> SongPassageReason.PLAYBACK_CHANGED
                                else -> SongPassageReason.POSITION_DRIFT
                            })
                        }
                    } catch (_: RuntimeException) { report(current, SongPassageReason.TRANSPORT_ERROR) }
                }
            } else {
                report(current, SongPassageReason.CLEANUP_NOT_REQUIRED)
            }
            if (owner === current) owner = null
        }
    }

    /** Completion-only fallback: start the selected recording once and seek it without pausing. */
    private suspend fun startSwitchedPassage(current: Owner, before: SongPassageSnapshot,
        expected: SongPassageSnapshot, positionMillis: Long): SongPassageSnapshot {
        val uri = canonicalSpotifyTrackUri(expected.mediaId)
            ?: throw PassageInterrupted(SongPassageReason.TRACK_LOAD_UNSUPPORTED)
        enter(current, SongPassageStage.TRACK_LOAD, positionMillis)
        current.initial = expected.copy(positionMillis = positionMillis)
        current.changedPlayback = true
        current.pendingPlay = true
        current.expectsPlaying = true
        current.expectedPosition = positionMillis
        current.expectedAt = clock.nowMillis()
        current.loadingFrom = before
        onEntranceStarting()
        coroutineContext.ensureActive()
        if (current.stopped || owner !== current) throw PassageInterrupted(SongPassageReason.STOPPED)
        enter(current, SongPassageStage.ENTRANCE_PLAY, positionMillis)
        if (!session.playFromTrackUriAtPosition(uri, positionMillis))
            throw PassageInterrupted(SongPassageReason.TRACK_LOAD_UNSUPPORTED)
        current.expectedAt = clock.nowMillis()
        onEntranceReady()
        val until = clock.nowMillis() + TRACK_LOAD_TIMEOUT_MILLIS
        do {
            coroutineContext.ensureActive()
            if (current.stopped || owner !== current) throw PassageInterrupted(SongPassageReason.STOPPED)
            val snapshot = session.snapshot()
            if (snapshot != null) {
                sampleDiagnostic(current, snapshot)
                if (snapshot.sourcePackage != SPOTIFY_PACKAGE || snapshot.sessionKey != before.sessionKey)
                    throw PassageInterrupted(identityFailure(before, snapshot))
                if (snapshot.mediaId == expected.mediaId) {
                    if (snapshot.title.isNullOrBlank() || snapshot.artist.isNullOrBlank() ||
                        snapshot.durationMillis == 0L || snapshot.positionMillis < 0L) {
                        clock.waitMillis(POLL_MILLIS)
                        continue
                    }
                    if (!expected.title?.trim().equals(snapshot.title?.trim(), ignoreCase = true) ||
                        !expected.artist?.trim().equals(snapshot.artist?.trim(), ignoreCase = true))
                        throw PassageInterrupted(identityFailure(expected, snapshot))
                    if (!sameSpotifyRecordingDuration(expected.durationMillis, snapshot.durationMillis, expected.mediaId))
                        throw PassageInterrupted(SongPassageReason.DURATION_CHANGED)
                    current.initial = expected.copy(title = snapshot.title, artist = snapshot.artist,
                        positionMillis = positionMillis)
                    current.loadingFrom = null
                    if (snapshot.playback == PassagePlayback.PLAYING && isConfirmedPlay(current, snapshot)) {
                        if (!snapshot.canSeek) throw PassageInterrupted(SongPassageReason.CAPABILITY_CHANGED)
                        current.entrancePositionError = snapshot.positionMillis - positionMillis
                        return snapshot
                    }
                    if (snapshot.playback == PassagePlayback.PAUSED)
                        throw PassageInterrupted(SongPassageReason.PLAYBACK_CHANGED)
                } else if (!sameRecording(before, snapshot)) {
                    throw PassageInterrupted(identityFailure(before, snapshot))
                } else if (snapshot.playback != PassagePlayback.PAUSED ||
                    abs(snapshot.positionMillis - before.positionMillis) > POSITION_TOLERANCE) {
                    throw PassageInterrupted(playbackFailure(snapshot))
                }
            }
            clock.waitMillis(POLL_MILLIS)
        } while (clock.nowMillis() < until)
        throw PassageInterrupted(SongPassageReason.TRACK_LOAD_TIMEOUT)
    }

    /** Loading is a request, not proof. Only the exact requested recording can acquire ownership. */
    private suspend fun loadTrack(current: Owner, before: SongPassageSnapshot,
        expected: SongPassageSnapshot, stage: SongPassageStage) {
        coroutineContext.ensureActive()
        if (current.stopped || owner !== current) throw PassageInterrupted(SongPassageReason.STOPPED)
        val uri = canonicalSpotifyTrackUri(expected.mediaId)
            ?: throw PassageInterrupted(SongPassageReason.TRACK_LOAD_UNSUPPORTED)
        if (!before.canPrepareTrack && !before.canPlayTrack)
            throw PassageInterrupted(SongPassageReason.TRACK_LOAD_UNSUPPORTED)
        enter(current, stage)
        current.initial = expected
        current.changedPlayback = true
        // Even prepare implementations can misbehave; cleanup may pause only this exact target.
        current.pendingPlay = true
        current.expectsPlaying = true
        current.expectedPosition = 0L
        current.expectedAt = clock.nowMillis()
        current.loadingFrom = before
        val sent = if (before.canPrepareTrack) session.prepareFromTrackUri(uri) else {
            // Loading by playing makes the chosen song's player take audio focus. Announce it first so
            // the shared speech pause can treat that change as this handoff, not an interruption.
            if (stage == SongPassageStage.TRACK_LOAD) onAudibleTrackLoad()
            session.playFromTrackUri(uri)
        }
        if (!sent) throw PassageInterrupted(SongPassageReason.TRACK_LOAD_UNSUPPORTED)
        val until = clock.nowMillis() + TRACK_LOAD_TIMEOUT_MILLIS
        do {
            coroutineContext.ensureActive()
            if (current.stopped || owner !== current) throw PassageInterrupted(SongPassageReason.STOPPED)
            val snapshot = session.snapshot()
            if (snapshot != null) {
                sampleDiagnostic(current, snapshot)
                if (snapshot.sourcePackage != SPOTIFY_PACKAGE || snapshot.sessionKey != before.sessionKey)
                    throw PassageInterrupted(identityFailure(before, snapshot))
                if (snapshot.mediaId == expected.mediaId) {
                    // Loading metadata can arrive in pieces. It still cannot authorize a seek
                    // or a passage until title, artist, duration and position are all confirmed.
                    if (snapshot.title.isNullOrBlank() || snapshot.artist.isNullOrBlank() ||
                        snapshot.durationMillis == 0L || snapshot.positionMillis < 0L) {
                        clock.waitMillis(POLL_MILLIS)
                        continue
                    }
                    if (!expected.title?.trim().equals(snapshot.title?.trim(), ignoreCase = true) ||
                        !expected.artist?.trim().equals(snapshot.artist?.trim(), ignoreCase = true))
                        throw PassageInterrupted(identityFailure(expected, snapshot))
                    // Keep the observed duration as the fixed baseline; tolerance cannot accumulate.
                    current.initial = expected.copy(title = snapshot.title, artist = snapshot.artist)
                    if (!sameSpotifyRecordingDuration(expected.durationMillis, snapshot.durationMillis, expected.mediaId))
                        throw PassageInterrupted(SongPassageReason.DURATION_CHANGED)
                    if (snapshot.positionMillis in 0..snapshot.durationMillis) {
                        // A distant seek while metadata arrives belongs to the user. Matching
                        // the recording alone does not authorize replacing their position.
                        if (!isAtLoadedEntrance(current, snapshot))
                            throw PassageInterrupted(SongPassageReason.POSITION_DRIFT)
                        val paused = if (snapshot.playback == PassagePlayback.PAUSED) snapshot else {
                            // playFrom... can begin audibly before metadata arrives. Contain only the
                            // verified requested recording, then seek to the deliberate passage.
                            session.pause()
                            await(current) { it.playback == PassagePlayback.PAUSED }
                        }
                        if (!isAtLoadedEntrance(current, paused))
                            throw PassageInterrupted(SongPassageReason.POSITION_DRIFT)
                        current.pendingPlay = false
                        current.expectsPlaying = false
                        current.expectedPosition = paused.positionMillis
                        current.ownedPausedPosition = paused.positionMillis
                        current.loadingFrom = null
                        return
                    }
                } else if (!sameRecording(before, snapshot)) {
                    throw PassageInterrupted(identityFailure(before, snapshot))
                } else if (snapshot.playback == PassagePlayback.PLAYING ||
                    snapshot.playback == PassagePlayback.PAUSED &&
                    abs(snapshot.positionMillis - before.positionMillis) > POSITION_TOLERANCE) {
                    // A user resumed or sought the previous recording while loading. They win.
                    throw PassageInterrupted(playbackFailure(snapshot))
                }
            }
            clock.waitMillis(POLL_MILLIS)
        } while (clock.nowMillis() < until)
        throw PassageInterrupted(SongPassageReason.TRACK_LOAD_TIMEOUT)
    }

    /** Rest on the paused clip. Loading the original in App Remote can already produce sound. */
    private suspend fun waitBeforeRestore(current: Owner, endPosition: Long, rest: Boolean) {
        if (rest) enter(current, SongPassageStage.RESTORE_DELAY)
        suspend fun confirmEndingPause(): SongPassageSnapshot {
            val snapshot = checked(current)
            if (snapshot.playback != PassagePlayback.PAUSED)
                throw PassageInterrupted(SongPassageReason.PLAYBACK_CHANGED)
            if (!snapshot.canSeek) throw PassageInterrupted(SongPassageReason.CAPABILITY_CHANGED)
            if (abs(snapshot.positionMillis - current.expectedPosition) > POSITION_TOLERANCE)
                throw PassageInterrupted(SongPassageReason.POSITION_DRIFT)
            return snapshot
        }
        val paused = confirmEndingPause()
        val startedAt = clock.nowMillis()
        val chimeMillis = if (abs(paused.positionMillis - endPosition) <= POSITION_TOLERANCE) {
            try { onPassageEnded().coerceIn(0L, SONG_PASSAGE_RETURN_GAP_MILLIS) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: RuntimeException) { 0L }
        } else 0L
        val deadline = startedAt + if (rest) SONG_PASSAGE_RETURN_GAP_MILLIS else chimeMillis
        while (true) {
            val remaining = deadline - clock.nowMillis()
            if (remaining <= 0L) return
            clock.waitMillis(minOf(POLL_MILLIS, remaining))
            confirmEndingPause()
        }
    }

    private suspend fun restoreOriginal(current: Owner, original: SongPassageSnapshot) {
        current.restoreAttempted = true
        if (current.switchedTrack) {
            val before = checked(current)
            if (before.playback != PassagePlayback.PAUSED)
                throw PassageInterrupted(SongPassageReason.PLAYBACK_CHANGED)
            loadTrack(current, before, original, SongPassageStage.RESTORE_TRACK)
        }
        val paused = checked(current)
        if (paused.playback != PassagePlayback.PAUSED || !paused.canSeek)
            throw PassageInterrupted(SongPassageReason.CAPABILITY_CHANGED)
        enter(current, SongPassageStage.RESTORE_SEEK, original.positionMillis)
        session.seekTo(original.positionMillis)
        val restored = await(current) { it.playback == PassagePlayback.PAUSED &&
            abs(it.positionMillis - original.positionMillis) <= POSITION_TOLERANCE }
        if (original.playback == PassagePlayback.PLAYING) {
            if (!restored.canPlay) throw PassageInterrupted(SongPassageReason.CAPABILITY_CHANGED)
            checked(current)
            current.expectedPosition = original.positionMillis
            current.expectedAt = clock.nowMillis()
            current.expectsPlaying = true
            current.pendingPlay = true
            enter(current, SongPassageStage.RESTORE_PLAY)
            session.play()
            val resumed = await(current) { it.playback == PassagePlayback.PLAYING &&
                hasFreshPlaybackReport(current, it) }
            if (!isConfirmedPlay(current, resumed)) throw PassageInterrupted(playbackFailure(resumed))
            current.pendingPlay = false
            current.expectedPosition = resumed.positionMillis
            current.expectedAt = clock.nowMillis()
        }
    }

    /** A failed entrance seek may recover the original song only while our target remains paused. */
    private suspend fun recoverPausedSelection(current: Owner, original: SongPassageSnapshot,
        reason: SongPassageReason): Boolean {
        if (!current.switchedTrack || current.restoreAttempted || current.stopped || current.expectsPlaying ||
            current.stage !in setOf(SongPassageStage.TRACK_LOAD, SongPassageStage.ENTRANCE_SEEK) ||
            reason !in setOf(SongPassageReason.TRANSPORT_ERROR, SongPassageReason.CONFIRM_TIMEOUT,
                SongPassageReason.CAPABILITY_CHANGED)) return false
        return try {
            val snapshot = checked(current)
            val nearOwnedPosition = abs(snapshot.positionMillis - current.ownedPausedPosition) <= POSITION_TOLERANCE ||
                current.diagnosticTarget?.let { abs(snapshot.positionMillis - it) <= POSITION_TOLERANCE } == true
            if (snapshot.playback != PassagePlayback.PAUSED || !nearOwnedPosition) return false
            restoreOriginal(current, original)
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            false
        }
    }

    private suspend fun checked(current: Owner): SongPassageSnapshot {
        coroutineContext.ensureActive()
        if (current.stopped || owner !== current) throw PassageInterrupted(SongPassageReason.STOPPED)
        val snapshot = session.snapshot() ?: throw PassageInterrupted(SongPassageReason.SESSION_MISSING)
        sampleDiagnostic(current, snapshot)
        if (!sameRecording(current.initial, snapshot) || snapshot.positionMillis !in 0..snapshot.durationMillis) {
            throw PassageInterrupted(if (!sameRecording(current.initial, snapshot))
                identityFailure(current.initial, snapshot) else SongPassageReason.INVALID_POSITION)
        }
        return snapshot
    }

    private suspend fun await(current: Owner, predicate: (SongPassageSnapshot) -> Boolean): SongPassageSnapshot {
        val until = clock.nowMillis() + CONFIRM_TIMEOUT_MILLIS
        do {
            val snapshot = checked(current)
            if (predicate(snapshot)) return snapshot
            clock.waitMillis(POLL_MILLIS)
        } while (clock.nowMillis() < until)
        throw PassageInterrupted(SongPassageReason.CONFIRM_TIMEOUT)
    }

    private fun isOwnedPlaying(current: Owner, snapshot: SongPassageSnapshot): Boolean =
        snapshot.playback == PassagePlayback.PLAYING && isOnExpectedTrajectory(current, snapshot)

    private fun isAtLoadedEntrance(current: Owner, snapshot: SongPassageSnapshot): Boolean =
        snapshot.positionMillis in 0..((clock.nowMillis() - current.expectedAt).coerceAtLeast(0L) +
            POSITION_TOLERANCE)

    private fun isConfirmedPlay(current: Owner, snapshot: SongPassageSnapshot): Boolean {
        // A transport command does not mean audio started immediately. The first PLAYING
        // report may describe any progress from the requested seek through the bounded command
        // wait. Admit that interval once, then follow the confirmed position with the ordinary
        // drift guard. Keep the requested target here so seek tolerance cannot accumulate.
        val commandElapsed = (clock.nowMillis() - current.expectedAt)
            .coerceIn(0L, CONFIRM_TIMEOUT_MILLIS)
        return snapshot.playback == PassagePlayback.PLAYING &&
            hasFreshPlaybackReport(current, snapshot) &&
            snapshot.positionMillis in 0..snapshot.durationMillis &&
            snapshot.positionMillis >= current.expectedPosition - POSITION_TOLERANCE &&
            snapshot.positionMillis <= current.expectedPosition + commandElapsed + POSITION_TOLERANCE
    }

    /**
     * A cached PLAYING position from before our command is not an audible-start receipt.
     * In a short clip it can already be near the endpoint and make a newly started song
     * stop almost immediately. Wait within the existing confirmation budget for a report
     * whose clock covers this play command. Missing provider clocks remain supported.
     */
    private fun hasFreshPlaybackReport(current: Owner, snapshot: SongPassageSnapshot): Boolean {
        val age = snapshot.positionUpdateAgeMillis ?: return true
        val elapsed = (clock.nowMillis() - current.expectedAt).coerceAtLeast(0L)
        return age in 0..(elapsed + POSITION_REPORT_CLOCK_TOLERANCE)
    }

    private fun isOnExpectedTrajectory(current: Owner, snapshot: SongPassageSnapshot): Boolean =
        snapshot.positionMillis in 0..snapshot.durationMillis &&
            abs(snapshot.positionMillis - (current.expectedPosition + clock.nowMillis() - current.expectedAt)) <=
            POSITION_TOLERANCE

    private fun matches(request: SongPassageRequest, snapshot: SongPassageSnapshot): Boolean =
        snapshot.sourcePackage == SPOTIFY_PACKAGE &&
            request.trackTitle.trim().equals(snapshot.title?.trim(), ignoreCase = true) &&
            request.artistName.trim().equals(snapshot.artist?.trim(), ignoreCase = true) &&
            (request.spotifyMediaId == null || request.spotifyMediaId == snapshot.mediaId)

    private fun sameRecording(first: SongPassageSnapshot, next: SongPassageSnapshot): Boolean =
        sameIdentity(first, next) && sameSpotifyRecordingDuration(first.durationMillis, next.durationMillis, first.mediaId)

    private fun sameIdentity(first: SongPassageSnapshot, next: SongPassageSnapshot): Boolean =
        next.sourcePackage == SPOTIFY_PACKAGE && first.sessionKey == next.sessionKey &&
            first.mediaId == next.mediaId && first.title == next.title && first.artist == next.artist

    private fun playbackFailure(snapshot: SongPassageSnapshot) = when {
        snapshot.playback != PassagePlayback.PLAYING -> SongPassageReason.PLAYBACK_CHANGED
        snapshot.positionMillis !in 0..snapshot.durationMillis -> SongPassageReason.INVALID_POSITION
        else -> SongPassageReason.POSITION_DRIFT
    }

    private fun identityFailure(first: SongPassageSnapshot, next: SongPassageSnapshot) = when {
        next.sourcePackage != SPOTIFY_PACKAGE -> SongPassageReason.SOURCE_CHANGED
        first.sessionKey != next.sessionKey -> SongPassageReason.SESSION_CHANGED
        first.mediaId != next.mediaId -> SongPassageReason.MEDIA_ID_CHANGED
        first.title != next.title -> SongPassageReason.TITLE_CHANGED
        first.artist != next.artist -> SongPassageReason.ARTIST_CHANGED
        else -> SongPassageReason.DURATION_CHANGED
    }

    private fun enter(current: Owner, stage: SongPassageStage, target: Long? = null) {
        current.stage = stage
        current.stageStartedAt = clock.nowMillis()
        current.diagnosticTarget = target
        current.lastPositionError = null
        report(current, SongPassageReason.ENTERED)
    }

    private fun sampleDiagnostic(current: Owner, snapshot: SongPassageSnapshot) {
        current.lastPlayback = snapshot.playback
        val target = if (current.expectsPlaying) current.expectedPosition + clock.nowMillis() - current.expectedAt
            else current.diagnosticTarget
        current.lastPositionError = target?.let {
            (snapshot.positionMillis - it).coerceIn(-MAX_TRACK_MILLIS, MAX_TRACK_MILLIS)
        }
        current.lastPositionAge = snapshot.positionUpdateAgeMillis?.coerceIn(-MAX_TRACK_MILLIS, MAX_TRACK_MILLIS)
        current.lastDurationDelta = snapshot.durationMillis.coerceIn(0L, MAX_TRACK_MILLIS) -
            current.initial.durationMillis
    }

    private fun report(current: Owner?, reason: SongPassageReason) {
        val event = SongPassageDiagnostic(current?.stage ?: SongPassageStage.ADMISSION, reason,
            current?.lastPlayback,
            current?.let { (clock.nowMillis() - it.stageStartedAt).coerceIn(0L, 120_000L) } ?: 0L,
            current?.lastPositionError, current?.lastPositionAge, current?.lastDurationDelta,
            current?.entrancePositionError?.coerceIn(-MAX_TRACK_MILLIS, MAX_TRACK_MILLIS),
            current?.playingElapsed ?: current?.playingStartedAt?.let {
                (clock.nowMillis() - it).coerceIn(0L, 120_000L)
            }, current?.endingPositionError, current?.pausedEndingPositionError)
        try { diagnosticObserver(event) } catch (_: RuntimeException) { /* Diagnostics never own playback. */ }
    }

    private class PassageInterrupted(val reason: SongPassageReason) : RuntimeException()
    private companion object {
        const val SPOTIFY_PACKAGE = "com.spotify.music"
        const val POSITION_TOLERANCE = 1_500L
        const val POSITION_REPORT_CLOCK_TOLERANCE = 100L
        const val CONFIRM_TIMEOUT_MILLIS = 3_000L
        const val TRACK_LOAD_TIMEOUT_MILLIS = 5_000L
        const val POLL_MILLIS = 100L
        const val MAX_PLAYING_MILLIS = 10_000L
    }
}

/** Restores a deferred run-completion song only after Save Activity asks music to continue. */
internal class SpotifyDeferredSongRestorer(
    private val session: SongPassageSession,
    private val clock: PassageClock = RealPassageClock
) {
    suspend fun restoreAndPlay(
        restore: DeferredSongPassageRestore,
        onPlaybackCommand: () -> Unit
    ): Boolean {
        val originalUri = canonicalSpotifyTrackUri(restore.original.mediaId) ?: return false
        val admitted = try { session.snapshot() } catch (_: RuntimeException) { null } ?: return false
        if (!samePausedRecording(admitted, restore.pausedSelection) || !admitted.canPlayTrack) return false
        var commandSent = false
        var expectedPosition = restore.original.positionMillis
        var expectedAt = clock.nowMillis()
        return try {
            if (!session.playFromTrackUriAtPosition(originalUri, restore.original.positionMillis)) return false
            commandSent = true
            expectedAt = clock.nowMillis()
            // The play request now owns the handoff. Releasing focus before this dispatch is what
            // allowed the old paused track to flicker at the excerpt entrance.
            onPlaybackCommand()
            val loaded = await(RESTORE_LOAD_TIMEOUT_MILLIS) { snapshot ->
                when {
                    sameRecording(snapshot, restore.original) && snapshot.playback == PassagePlayback.PLAYING -> {
                        val elapsed = (clock.nowMillis() - expectedAt).coerceAtLeast(0L)
                        snapshot.positionMillis >= restore.original.positionMillis - POSITION_TOLERANCE &&
                            snapshot.positionMillis <= restore.original.positionMillis + elapsed + POSITION_TOLERANCE
                    }
                    samePausedRecording(snapshot, restore.pausedSelection) -> false
                    else -> throw RestoreInterrupted()
                }
            }
            if (loaded.playback != PassagePlayback.PLAYING) throw RestoreInterrupted()
            true
        } catch (cancelled: CancellationException) {
            containOwnedPlayback(restore.original, commandSent, expectedPosition, expectedAt)
            throw cancelled
        } catch (_: RuntimeException) {
            containOwnedPlayback(restore.original, commandSent, expectedPosition, expectedAt)
            false
        }
    }

    private suspend fun await(timeoutMillis: Long, accepted: (SongPassageSnapshot) -> Boolean): SongPassageSnapshot {
        val until = clock.nowMillis() + timeoutMillis
        do {
            coroutineContext.ensureActive()
            val snapshot = session.snapshot() ?: throw RestoreInterrupted()
            if (accepted(snapshot)) return snapshot
            clock.waitMillis(POLL_MILLIS)
        } while (clock.nowMillis() < until)
        throw RestoreInterrupted()
    }

    private fun containOwnedPlayback(original: SongPassageSnapshot, commandSent: Boolean,
        expectedPosition: Long, expectedAt: Long) {
        if (!commandSent) return
        try {
            val snapshot = session.snapshot() ?: return
            val elapsed = (clock.nowMillis() - expectedAt).coerceAtLeast(0L)
            if (sameRecording(snapshot, original) && snapshot.playback == PassagePlayback.PLAYING &&
                kotlin.math.abs(snapshot.positionMillis - expectedPosition - elapsed) <= POSITION_TOLERANCE) {
                session.pause()
            }
        } catch (_: RuntimeException) { }
    }

    private fun samePausedRecording(actual: SongPassageSnapshot, expected: SongPassageSnapshot): Boolean =
        actual.playback == PassagePlayback.PAUSED && sameRecording(actual, expected) &&
            kotlin.math.abs(actual.positionMillis - expected.positionMillis) <= POSITION_TOLERANCE

    private fun sameRecording(actual: SongPassageSnapshot, expected: SongPassageSnapshot): Boolean =
        actual.sessionKey == expected.sessionKey && actual.sourcePackage == expected.sourcePackage &&
            actual.mediaId == expected.mediaId && actual.title == expected.title && actual.artist == expected.artist &&
            sameSpotifyRecordingDuration(actual.durationMillis, expected.durationMillis, actual.mediaId)

    private class RestoreInterrupted : RuntimeException()

    private companion object {
        const val POSITION_TOLERANCE = 1_500L
        const val RESTORE_LOAD_TIMEOUT_MILLIS = 5_000L
        const val POLL_MILLIS = 100L
    }
}

/** Uses the user's existing system grant. No Spotify SDK/key, notification text, or audio capture. */
internal class AndroidSpotifyPassageSession(context: Context) : SongPassageSession {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(MediaSessionManager::class.java)
    private val listener = ComponentName(appContext, RunMusicNotificationListener::class.java)
    private var selected: SongPassageSnapshot? = null

    private fun controller() = manager.getActiveSessions(listener)
        .filter { it.packageName == "com.spotify.music" }.singleOrNull()

    override fun snapshot(): SongPassageSnapshot? {
        val controller = controller() ?: return null
        val metadata = controller.metadata ?: return null
        val state = controller.playbackState ?: return null
        val duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION)
        val playing = state.state == PlaybackState.STATE_PLAYING
        val reportAge = if (state.lastPositionUpdateTime > 0)
            SystemClock.elapsedRealtime() - state.lastPositionUpdateTime else null
        val advance = if (playing && state.lastPositionUpdateTime > 0 && state.playbackSpeed == 1f) {
            (SystemClock.elapsedRealtime() - state.lastPositionUpdateTime).coerceAtLeast(0)
        } else 0L
        return SongPassageSnapshot(
            sessionKey = controller.sessionToken, sourcePackage = controller.packageName,
            mediaId = spotifySessionMediaId(metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID),
                metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_URI)),
            title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE),
            artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST),
            durationMillis = duration, positionMillis = if (state.position < 0) -1 else state.position + advance,
            playback = when {
                playing && state.playbackSpeed == 1f -> PassagePlayback.PLAYING
                state.state == PlaybackState.STATE_PAUSED -> PassagePlayback.PAUSED
                else -> PassagePlayback.OTHER
            },
            canPause = state.actions and PlaybackState.ACTION_PAUSE != 0L,
            canPlay = state.actions and PlaybackState.ACTION_PLAY != 0L,
            canSeek = state.actions and PlaybackState.ACTION_SEEK_TO != 0L,
            positionUpdateAgeMillis = reportAge,
            canPrepareTrack = state.actions and (PlaybackState.ACTION_PREPARE_FROM_MEDIA_ID or
                PlaybackState.ACTION_PREPARE_FROM_URI) != 0L,
            canPlayTrack = state.actions and (PlaybackState.ACTION_PLAY_FROM_MEDIA_ID or
                PlaybackState.ACTION_PLAY_FROM_URI) != 0L
        ).also { selected = it }
    }

    private fun transport(allowUnconfirmedDuration: Boolean = false) = checkNotNull(controller()).also { controller ->
        val expected = checkNotNull(selected)
        val metadata = checkNotNull(controller.metadata)
        check(controller.sessionToken == expected.sessionKey &&
            spotifySessionMediaId(metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID),
                metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_URI)) == expected.mediaId &&
            metadata.getString(MediaMetadata.METADATA_KEY_TITLE) == expected.title &&
            metadata.getString(MediaMetadata.METADATA_KEY_ARTIST) == expected.artist &&
            (sameSpotifyRecordingDuration(expected.durationMillis, metadata.getLong(MediaMetadata.METADATA_KEY_DURATION),
                expected.mediaId) ||
                allowUnconfirmedDuration && canonicalSpotifyTrackUri(expected.mediaId) != null))
    }.transportControls
    override fun pause() { transport().pause() }
    override fun seekTo(positionMillis: Long) { transport().seekTo(positionMillis) }
    override fun play() { transport().play() }
    override fun cancelPendingTrackLoad() { transport(allowUnconfirmedDuration = true).pause() }
    override fun prepareFromTrackUri(uri: String): Boolean {
        require(canonicalSpotifyTrackUri(uri) != null)
        val transport = transport()
        val actions = checkNotNull(controller()?.playbackState).actions
        return when {
            actions and PlaybackState.ACTION_PREPARE_FROM_MEDIA_ID != 0L -> {
                transport.prepareFromMediaId(uri, null); true
            }
            actions and PlaybackState.ACTION_PREPARE_FROM_URI != 0L -> {
                transport.prepareFromUri(Uri.parse(uri), null); true
            }
            else -> false
        }
    }
    override fun playFromTrackUri(uri: String): Boolean {
        require(canonicalSpotifyTrackUri(uri) != null)
        val transport = transport()
        val actions = checkNotNull(controller()?.playbackState).actions
        return when {
            actions and PlaybackState.ACTION_PLAY_FROM_MEDIA_ID != 0L -> {
                transport.playFromMediaId(uri, null); true
            }
            actions and PlaybackState.ACTION_PLAY_FROM_URI != 0L -> {
                transport.playFromUri(Uri.parse(uri), null); true
            }
            else -> false
        }
    }
    override fun playFromTrackUriAtPosition(uri: String, positionMillis: Long): Boolean {
        require(canonicalSpotifyTrackUri(uri) != null && positionMillis >= 0L)
        val transport = transport()
        val actions = checkNotNull(controller()?.playbackState).actions
        val sent = when {
            actions and PlaybackState.ACTION_PLAY_FROM_MEDIA_ID != 0L -> {
                transport.playFromMediaId(uri, null); true
            }
            actions and PlaybackState.ACTION_PLAY_FROM_URI != 0L -> {
                transport.playFromUri(Uri.parse(uri), null); true
            }
            else -> false
        }
        if (sent) transport.seekTo(positionMillis)
        return sent
    }
}
