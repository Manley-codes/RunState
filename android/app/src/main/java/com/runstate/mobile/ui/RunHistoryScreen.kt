package com.runstate.mobile.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.media.VolumeShaper
import android.media.MediaDataSource
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.runstate.mobile.data.local.PostRunEffort
import com.runstate.mobile.data.local.TelemetryCoverage
import com.runstate.mobile.data.local.PreRunEnergy
import com.runstate.mobile.data.local.RunCompany
import com.runstate.mobile.data.local.MetricSource
import com.runstate.mobile.data.local.RunSplitStatus
import com.runstate.mobile.data.local.RunIntention
import com.runstate.mobile.R
import com.runstate.mobile.RunStateApplication
import com.runstate.mobile.reflection.ReflectionSpeechGateway
import com.runstate.mobile.reflection.MAX_REFLECTION_AUDIO_BYTES
import com.runstate.mobile.reflection.RehearsableVoice
import com.runstate.mobile.music.AndroidSpotifyPassageSession
import com.runstate.mobile.music.PassagePlayback
import com.runstate.mobile.music.SongPassageRequest
import com.runstate.mobile.music.SongPassageStatus
import com.runstate.mobile.music.SongPassageDiagnostic
import com.runstate.mobile.music.SongPassageSession
import com.runstate.mobile.music.SongPassageSnapshot
import com.runstate.mobile.music.SONG_PASSAGE_RETURN_GAP_MILLIS
import com.runstate.mobile.music.DeferredSongPassageRestore
import com.runstate.mobile.music.SpotifyDeferredSongRestorer
import com.runstate.mobile.music.SpotifySongPassageController
import com.runstate.mobile.music.SpotifyAppRemoteConnection
import com.runstate.mobile.music.sameSpotifyRecordingDuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.coroutineContext
import com.runstate.mobile.data.local.ReflectionBranch

internal const val RUN_HISTORY_SCREEN_TAG = "runHistoryScreen"
internal const val RUN_HISTORY_LIST_TAG = "runHistoryList"
internal const val RUN_HISTORY_ROW_TAG_PREFIX = "runHistoryRow:"
internal const val RUN_HISTORY_REFLECTION_TAG_PREFIX = "runHistoryReflection:"
internal const val RUN_HISTORY_RETRY_TAG_PREFIX = "runHistoryRetry:"
internal const val RUN_HISTORY_EFFORT_TAG_PREFIX = "runHistoryEffort:"
internal const val RUN_HISTORY_ENERGY_TAG_PREFIX = "runHistoryEnergy:"
internal const val RUN_HISTORY_ENERGY_SHEET_TAG = "runHistoryEnergySheet"
internal const val RUN_HISTORY_ENERGY_CHOICE_TAG_PREFIX = "runHistoryEnergyChoice:"
// Survives one speaker being disposed/replaced while its cancelled foreign-player load cleans up.
private val spotifyPassageMutex = Mutex()
// Dynamic facts get the speech transport's full bounded preparation window. A five-second
// cutoff discarded slower original-voice responses before their request deadline.
// Timed countdown cues remain cache-only and never enter this wait.
private const val RUN_VOICE_WAIT_MILLIS = 20_000L
// Run-voice audio plays at the same level the phone voice uses for the saved facts.
private const val RUN_VOICE_VOLUME = 0.8f
private const val COMPLETION_FACTS_PLAYBACK_SPEED = 0.90f
// The countdown voice's silent rehearsal: one fixed line synthesized into a private temporary file
// that is deleted as soon as the engine stops, so the voice is already loaded at the Start tap.
private const val WARM_UP_UTTERANCE_ID = "runstate-countdown-warm-up"
private const val WARM_UP_FILE_NAME = "countdown-voice-warm-up.wav"
internal const val REFLECTION_SONG_HANDOFF_MILLIS = 150L
private const val MILE_FOCUS_WAIT_MILLIS = 5_000L
private const val MILE_FOCUS_RETRY_MILLIS = 500L

internal enum class SpeechDeliveryKind { RECEIPT, COMPLETION_FACTS, MILE_ANNOUNCEMENT, TIMED_CUE, REFLECTION }
internal enum class SpeechDeliveryStage { REQUESTED, WAITING_FOR_FOCUS, CLOUD_QUEUED, PHONE_QUEUED, FINISHED, STOPPED }
internal enum class SpeechDeliverySource { CLOUD, PHONE }
internal enum class SpeechStopReason { CANCELLED, FOCUS_LOST, FOCUS_UNAVAILABLE, PLAYBACK_ERROR, TIMEOUT }
/** Timing and delivery only: no spoken text, run/song identity, location or credentials. */
internal data class SpeechDeliveryDiagnostic(
    val kind: SpeechDeliveryKind,
    val stage: SpeechDeliveryStage,
    val source: SpeechDeliverySource?,
    val rate: Float,
    val elapsedMillis: Long,
    val reason: SpeechStopReason? = null
)

private fun logSpeechDelivery(event: SpeechDeliveryDiagnostic) {
    if (com.runstate.mobile.BuildConfig.DEBUG) android.util.Log.d("RunStateVoiceDelivery",
        "kind=${event.kind} stage=${event.stage} source=${event.source} " +
            "rate=${event.rate} elapsedMs=${event.elapsedMillis} reason=${event.reason}")
}

private fun logSongPassage(event: SongPassageDiagnostic) {
    if (com.runstate.mobile.BuildConfig.DEBUG) android.util.Log.d("RunStateSongPassage",
        "stage=${event.stage} reason=${event.reason} playback=${event.playback} " +
            "elapsedMs=${event.stageElapsedMillis} positionErrorMs=${event.positionErrorMillis} " +
            "positionAgeMs=${event.positionUpdateAgeMillis} durationDeltaMs=${event.durationDeltaMillis} " +
            "entranceErrorMs=${event.entrancePositionErrorMillis} playingElapsedMs=${event.playingElapsedMillis} " +
            "endingErrorMs=${event.endingPositionErrorMillis} pausedEndingErrorMs=${event.pausedEndingPositionErrorMillis}")
}

/** One completion owns the pause, even while neither of its separate speakers is talking. */
internal class CompletionAudioSession(
    private val snapshot: () -> SongPassageSnapshot?,
    private val requestPause: (() -> Unit) -> Boolean,
    private val releasePause: () -> Unit,
    private val onInterrupted: () -> Unit,
    val holdMusicUntilSave: Boolean = false,
    private val resumeOriginalOnSave: () -> Unit = {},
    private val diagnostic: (Event, Long) -> Unit = { _, _ -> }
) {
    enum class Event { PAUSE_HELD, RECEIPT_REQUESTED, RECEIPT_FINISHED, ENERGY_CHOSEN,
        TEXT_READY, VOICE_READY, REFLECTION_STARTED, PASSAGE_LOADING, FOCUS_TO_PASSAGE, PAUSE_REHELD,
        PASSAGE_STARTING, FOCUS_LOST, PASSAGE_READY, WAITING_FOR_SAVE, FINISHED, CANCELLED }
    private enum class Phase { NEW, HOLDING, PASSAGE, PASSAGE_HOLD, FINISHED, CANCELLED }
    private data class DeferredRestore(
        val pausedSelection: SongPassageSnapshot,
        val restore: suspend (() -> Unit) -> Boolean,
        val abandon: () -> Unit
    )
    private var phase = Phase.NEW
    private var held = false
    private var pauseEpoch = 0L
    private var handoffLossSeen = false
    private var original: SongPassageSnapshot? = null
    private var resumeAfterSave = false
    private var deferredRestore: DeferredRestore? = null
    private val voices = mutableMapOf<Any, Pair<String, (String) -> Unit>>()
    private val createdAtNanos = System.nanoTime()
    private val notedEvents = mutableSetOf<Event>()
    val canContinue: Boolean get() = phase == Phase.NEW || phase == Phase.HOLDING

    fun note(event: Event) {
        if (notedEvents.add(event)) {
            diagnostic(event, ((System.nanoTime() - createdAtNanos) / 1_000_000L).coerceAtLeast(0))
        }
    }

    fun begin(): Boolean {
        if (phase != Phase.NEW) return phase == Phase.HOLDING && held
        original = try { snapshot() } catch (_: RuntimeException) { null }
        phase = Phase.HOLDING
        held = true // Also owns cleanup if the driver synchronously reports loss/denial.
        val epoch = ++pauseEpoch
        val granted = try { requestPause { if (pauseEpoch == epoch) onPauseLost() } } catch (_: RuntimeException) { false }
        if (phase != Phase.HOLDING) {
            return false
        }
        if (!granted) {
            phase = Phase.CANCELLED
            releaseHold()
            onInterrupted()
        } else note(Event.PAUSE_HELD)
        return granted
    }

    private fun onPauseLost() {
        // After control passes to Spotify, a loss belongs to the passage: the chosen song's
        // own focus request during an audible load, or a queued loss from the old lease.
        if (phase == Phase.PASSAGE) {
            if (held) handoffLossSeen = true
            note(Event.FOCUS_TO_PASSAGE)
        }
        if (phase == Phase.HOLDING || phase == Phase.PASSAGE_HOLD) {
            note(Event.FOCUS_LOST)
            val callbacks = voices.values.toList()
            phase = Phase.CANCELLED
            voices.clear()
            releaseHold()
            note(Event.CANCELLED)
            onInterrupted()
            callbacks.forEach { (id, lost) -> lost(id) }
        }
    }

    fun acquireVoice(owner: Any, id: String, onLost: (String) -> Unit): Boolean {
        if (!begin()) return false
        voices[owner] = id to onLost
        return true
    }

    fun releaseVoice(owner: Any) { voices.remove(owner) }

    fun resumePausedOriginal(admitted: SongPassageSnapshot? = null): Boolean {
        if (holdMusicUntilSave) return false
        return matchesPausedOriginal(admitted)
    }

    /** A run completion may defer a switched-track restore only for its originally playing song. */
    fun shouldDeferPassageRestore(admitted: SongPassageSnapshot? = null): Boolean {
        if (!holdMusicUntilSave) return false
        return matchesPausedOriginal(admitted)
    }

    private fun matchesPausedOriginal(admitted: SongPassageSnapshot?): Boolean {
        val before = original ?: return false
        val now = try { snapshot() } catch (_: RuntimeException) { null } ?: return false
        val sameAdmitted = admitted == null ||
            (admitted.sourcePackage == now.sourcePackage && admitted.mediaId == now.mediaId &&
                (now.mediaId != null || admitted.title == now.title && admitted.artist == now.artist) &&
                sameSpotifyRecordingDuration(admitted.durationMillis, now.durationMillis, now.mediaId))
        return sameAdmitted && phase == Phase.HOLDING && before.playback == PassagePlayback.PLAYING &&
            now.playback == PassagePlayback.PAUSED && before.sessionKey == now.sessionKey &&
            before.sourcePackage == now.sourcePackage && before.mediaId == now.mediaId &&
            before.title == now.title && before.artist == now.artist &&
            sameSpotifyRecordingDuration(before.durationMillis, now.durationMillis, now.mediaId) &&
            kotlin.math.abs(before.positionMillis - now.positionMillis) <= 2_000L
    }

    /**
     * RunState is about to load the chosen song by playing it, so that player will take audio focus.
     * Treat that loss as this handoff, not an interruption. Keep the lease until the entrance:
     * abandoning it now could hand focus back to a paused player before the chosen song claims it.
     * Until the pause is taken back below, the passage's own checks notice an outside interruption.
     */
    fun expectPassageLoad() {
        if (phase != Phase.HOLDING) return
        phase = Phase.PASSAGE
        handoffLossSeen = false
        note(Event.PASSAGE_LOADING)
        voices.clear()
    }

    /**
     * The audibly loaded song is paused again at its start. Take the shared pause back until the
     * entrance, so an app that starts playing during the seek interrupts this completion, as it does
     * after a silent load. Only after the chosen song's own focus change has arrived, so that change
     * can never be read as an interruption. A refused request, such as during a call, also ends it.
     */
    fun reholdAfterPassageLoad() {
        if (phase != Phase.PASSAGE || !held || !handoffLossSeen) return
        phase = Phase.PASSAGE_HOLD
        val epoch = pauseEpoch
        val granted = try { requestPause { if (pauseEpoch == epoch) onPauseLost() } } catch (_: RuntimeException) { false }
        if (phase != Phase.PASSAGE_HOLD) return
        if (granted) note(Event.PAUSE_REHELD) else {
            phase = Phase.CANCELLED
            note(Event.CANCELLED)
            releaseHold()
            onInterrupted()
        }
    }

    /** Arm the deliberate excerpt play before its command can synchronously request focus. */
    fun expectPassagePlayback() {
        if (phase != Phase.HOLDING && phase != Phase.PASSAGE_HOLD) return
        phase = Phase.PASSAGE
        handoffLossSeen = false
        voices.clear()
        note(Event.PASSAGE_STARTING)
    }

    fun releaseForPassage() {
        if (phase != Phase.HOLDING && phase != Phase.PASSAGE && phase != Phase.PASSAGE_HOLD) return
        phase = Phase.PASSAGE
        note(Event.PASSAGE_READY)
        voices.clear()
        releaseHold()
    }

    /** Keep a switched excerpt paused and retain its transport until Save Activity. */
    fun deferPassageRestore(
        pausedSelection: SongPassageSnapshot,
        restore: suspend (() -> Unit) -> Boolean,
        abandon: () -> Unit
    ): Boolean {
        if (!holdMusicUntilSave || phase != Phase.PASSAGE || deferredRestore != null ||
            original?.playback != PassagePlayback.PLAYING) return false
        deferredRestore = DeferredRestore(pausedSelection, restore, abandon)
        return true
    }

    /** Completion keeps its pause after speaking; History and demos retain immediate release. */
    fun deliveryFinished() {
        if (!holdMusicUntilSave) { finish(); return }
        if (phase == Phase.HOLDING && held) {
            voices.clear()
            note(Event.WAITING_FOR_SAVE)
            return
        }
        if (phase != Phase.PASSAGE && phase != Phase.PASSAGE_HOLD) return
        val deferred = deferredRestore
        if (deferred != null) {
            if (!unchangedPaused(deferred.pausedSelection)) { finish(); return }
            phase = Phase.HOLDING
            if (!held) pauseEpoch++
            held = true
            val epoch = pauseEpoch
            val granted = try { requestPause { if (pauseEpoch == epoch) onPauseLost() } }
            catch (_: RuntimeException) { false }
            if (phase != Phase.HOLDING) return
            if (!granted) {
                cancel()
                onInterrupted()
                return
            }
            resumeAfterSave = true
            note(Event.WAITING_FOR_SAVE)
            return
        }
        // A passage restores the original recording paused. Take focus back only after
        // that exact restoration; never pause a different song the runner selected.
        if (!unchangedPausedOriginal()) { finish(); return }
        phase = Phase.HOLDING
        if (!held) pauseEpoch++
        held = true
        val epoch = pauseEpoch
        val granted = try { requestPause { if (pauseEpoch == epoch) onPauseLost() } } catch (_: RuntimeException) { false }
        if (phase != Phase.HOLDING) return
        if (!granted) {
            cancel()
            onInterrupted()
            return
        }
        resumeAfterSave = true
        note(Event.WAITING_FOR_SAVE)
    }

    /** Only a successful durable Save earns return of an unchanged, originally playing song. */
    fun saveActivity() {
        val resume = holdMusicUntilSave && resumeAfterSave && phase == Phase.HOLDING && unchangedPausedOriginal()
        finish()
        // Focus release may already have resumed Spotify. Recheck before an explicit play,
        // and let a manual seek, song switch, missing permission or prior pause win.
        if (resume && unchangedPausedOriginal()) {
            try { resumeOriginalOnSave() } catch (_: RuntimeException) { }
        }
    }

    /** Save may own a still-paused selected excerpt whose original cannot be loaded silently. */
    suspend fun saveActivityAndRestore() {
        val deferred = deferredRestore
        if (deferred == null) {
            saveActivity()
            return
        }
        val allowed = holdMusicUntilSave && resumeAfterSave && phase == Phase.HOLDING &&
            unchangedPaused(deferred.pausedSelection)
        deferredRestore = null
        resumeAfterSave = false
        if (!allowed) {
            try { deferred.abandon() } catch (_: RuntimeException) { }
            finish()
            return
        }
        phase = Phase.PASSAGE
        voices.clear()
        try {
            deferred.restore { releaseForPassage() }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) { }
        finally {
            finish()
        }
    }

    private fun unchangedPausedOriginal(): Boolean {
        val before = original ?: return false
        val now = try { snapshot() } catch (_: RuntimeException) { null } ?: return false
        return before.playback == PassagePlayback.PLAYING && now.playback == PassagePlayback.PAUSED &&
            now.canPlay && before.sessionKey == now.sessionKey && before.sourcePackage == now.sourcePackage &&
            before.mediaId == now.mediaId && before.title == now.title && before.artist == now.artist &&
            sameSpotifyRecordingDuration(before.durationMillis, now.durationMillis, now.mediaId) &&
            kotlin.math.abs(before.positionMillis - now.positionMillis) <= 2_000L
    }

    private fun unchangedPaused(expected: SongPassageSnapshot): Boolean {
        val now = try { snapshot() } catch (_: RuntimeException) { null } ?: return false
        val sameIdentity = expected.sourcePackage == now.sourcePackage && expected.mediaId == now.mediaId &&
            (now.mediaId != null || expected.title == now.title && expected.artist == now.artist)
        return now.playback == PassagePlayback.PAUSED && now.canPlay &&
            sameIdentity &&
            sameSpotifyRecordingDuration(expected.durationMillis, now.durationMillis, now.mediaId) &&
            kotlin.math.abs(expected.positionMillis - now.positionMillis) <= 2_000L
    }

    fun finish() {
        if (phase == Phase.FINISHED || phase == Phase.CANCELLED) return
        phase = Phase.FINISHED
        note(Event.FINISHED)
        voices.clear()
        abandonDeferredRestore()
        releaseHold()
    }

    fun cancel() {
        if (phase == Phase.FINISHED || phase == Phase.CANCELLED) return
        val callbacks = voices.values.toList()
        phase = Phase.CANCELLED
        note(Event.CANCELLED)
        voices.clear()
        abandonDeferredRestore()
        releaseHold()
        callbacks.forEach { (id, lost) -> lost(id) }
    }

    private fun releaseHold() {
        if (!held) return
        held = false
        pauseEpoch++
        try { releasePause() } catch (_: RuntimeException) { }
    }

    private fun abandonDeferredRestore() {
        val deferred = deferredRestore ?: return
        deferredRestore = null
        try { deferred.abandon() } catch (_: RuntimeException) { }
    }
}

/** Kept injectable so screen behavior can be checked without a device voice engine. */
internal interface ReflectionSpeaker : RehearsableVoice {
    fun bindReflectionRun(runId: String) = Unit
    fun attachCompletionAudio(session: CompletionAudioSession) = Unit
    /** Prepare one exact reflection silently; custom speakers can retain their existing behavior. */
    fun prepare(text: String) = Unit
    fun cancelPreparation() = Unit
    fun prepareSongPassageConnection() = Unit
    fun speak(text: String)
    fun speakSavedReflection(text: String, onFinished: () -> Unit) {
        try { speak(text) } finally { onFinished() }
    }
    fun speakWithSongPassage(
        text: String,
        passage: SongPassageRequest,
        canPlayPassage: () -> Boolean = { true },
        onFinished: () -> Unit
    ) {
        try { speak(text) } finally { onFinished() }
    }
    fun speakWithInstrumental(
        text: String,
        canPlayInstrumental: () -> Boolean = { true },
        onFinished: () -> Unit
    ) {
        // Test/custom speakers without a player retain their plain-speech behavior.
        try { speak(text) } finally { onFinished() }
    }
    fun speakReceipt(text: String, onFinished: () -> Unit) {
        speak(text)
        onFinished()
    }
    /** Completed facts and mile announcements share the accepted gentler pace. */
    fun speakCompletionFacts(text: String, onFinished: () -> Unit) = speakReceipt(text, onFinished)
    fun speakMileAnnouncement(text: String, onFinished: () -> Unit) = speakCompletionFacts(text, onFinished)
    /**
     * A countdown line that must land on its second: prepared run-voice audio when [useRunVoice],
     * otherwise the phone voice. It never waits on the network.
     */
    fun speakTimedCue(text: String, useRunVoice: Boolean) = speakReceipt(text) { }
    /** Completes on playback completion or failure; the caller still owns cancellation/generation. */
    fun speakTimedCue(text: String, useRunVoice: Boolean, onFinished: () -> Unit) {
        speakTimedCue(text, useRunVoice)
        onFinished()
    }
    /** Silent loading ahead of a countdown; injected test speakers keep their existing behavior. */
    override fun warmUp(text: String) = Unit
    fun stop()
    override fun close()
}

/** The Android boundary is separate so request ownership can be verified without playing audio. */
internal interface ReflectionSpeechPlatform {
    fun attachCompletionAudio(session: CompletionAudioSession) = Unit
    fun reflectionSpeechGateway(): ReflectionSpeechGateway? = null
    fun reflectionSpeechGateway(runId: String?): ReflectionSpeechGateway? = reflectionSpeechGateway()
    /** The separately chosen run voice; null keeps countdown, facts and announcements on the phone voice. */
    fun runVoiceGateway(): ReflectionSpeechGateway? = null
    /** Fixed run-voice lines prepared ahead of time, so timed lines never wait on the network. */
    fun preparedRunVoiceAudio(text: String): ByteArray? = null
    /** Loads the phone voice for [text] silently: no playback, audio focus or speech callbacks. */
    fun warmUpSpeech(text: String) = Unit
    fun prepareSongPassageConnection() = Unit
    fun initialize(onReady: (Boolean) -> Unit, onDone: (String) -> Unit, onError: (String) -> Unit)
    fun requestAudioFocus(utteranceId: String, onFocusLost: (String) -> Unit): Boolean
    /** The spoken reflection pauses other audio instead of lowering it; custom platforms keep their focus. */
    fun requestPausingAudioFocus(utteranceId: String, onFocusLost: (String) -> Unit): Boolean =
        requestAudioFocus(utteranceId, onFocusLost)
    fun speak(utteranceId: String, text: String, rate: Float): Boolean
    /** The saved facts have their own delivery; reflection/fallback speech keeps its normal level. */
    fun speakReceipt(utteranceId: String, text: String, rate: Float): Boolean =
        speak(utteranceId, text, rate)
    /** Unavailable is allowed only before playback starts; an audible failure must never repeat text. */
    fun playReflectionAudio(
        utteranceId: String, audio: ByteArray,
        onDone: (String) -> Unit, onUnavailable: (String) -> Unit, onError: (String) -> Unit
    ): Boolean = false
    /** Run-voice audio: the same bounded in-memory playback, at the facts' level without the entry ease. */
    fun playRunVoiceAudio(
        utteranceId: String, audio: ByteArray,
        onDone: (String) -> Unit, onUnavailable: (String) -> Unit, onError: (String) -> Unit
    ): Boolean = playReflectionAudio(utteranceId, audio, onDone, onUnavailable, onError)
    fun playCompletionFactsAudio(
        utteranceId: String, audio: ByteArray,
        onDone: (String) -> Unit, onUnavailable: (String) -> Unit, onError: (String) -> Unit
    ): Boolean = playRunVoiceAudio(utteranceId, audio, onDone, onUnavailable, onError)
    fun playMileAnnouncementAudio(
        utteranceId: String, audio: ByteArray,
        onDone: (String) -> Unit, onUnavailable: (String) -> Unit, onError: (String) -> Unit
    ): Boolean = playCompletionFactsAudio(utteranceId, audio, onDone, onUnavailable, onError)
    fun stopReflectionAudio() = Unit
    fun playSongPassage(
        utteranceId: String,
        passage: SongPassageRequest,
        onDone: (String) -> Unit,
        onError: (String) -> Unit,
        onFocusLost: (String) -> Unit
    ): Boolean = false
    fun stopSongPassage() = Unit
    fun playInstrumental(
        utteranceId: String,
        onDone: (String) -> Unit,
        onError: (String) -> Unit,
        onFocusLost: (String) -> Unit
    ): Boolean = false
    fun stopInstrumental() = Unit
    fun stop()
    fun releaseAudioFocus()
    fun close()
}

/** The selected saved text owns one voice attempt and, only on success, its optional music. */
internal class AndroidReflectionSpeaker(
    context: Context,
    private val platform: ReflectionSpeechPlatform = AndroidReflectionSpeechPlatform(context),
    private val scheduleTimeout: ((Runnable, Long) -> Unit)? = null,
    private val cancelTimeout: ((Runnable) -> Unit)? = null,
    private val deliveryDiagnostic: (SpeechDeliveryDiagnostic) -> Unit = ::logSpeechDelivery,
    private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime
) : ReflectionSpeaker {
    private enum class SpeechPhase { PREPARING_CLOUD, WAITING_FOR_ENGINE, WAITING_FOR_FOCUS, SPEAKING, WAITING_FOR_MUSIC, INSTRUMENTAL }
    private enum class SpeechPurpose { RECEIPT, REFLECTION }
    /** Where a run-voice line may come from. Timed countdown lines never use the network. */
    private enum class RunVoiceMode { NONE, PREPARED_ONLY, PREPARED_OR_FETCH }

    private data class SpeechRequest(
        val id: String,
        val text: String,
        val rate: Float,
        val purpose: SpeechPurpose,
        val onFinished: (() -> Unit)?,
        val canPlayInstrumental: (() -> Boolean)?,
        val songPassage: SongPassageRequest? = null,
        val deliveryKind: SpeechDeliveryKind,
        val requestedAtMillis: Long = SystemClock.elapsedRealtime(),
        var phase: SpeechPhase = SpeechPhase.WAITING_FOR_ENGINE,
        var cloudAudio: Boolean = false,
        var deliverySource: SpeechDeliverySource? = null,
        var focusWaitStartedAtMillis: Long? = null
    )

    private data class PreparedReflection(val text: String, val audio: Deferred<ByteArray?>)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val voiceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var preparation: Job? = null
    private var preparedReflection: PreparedReflection? = null
    private var reflectionRunId: String? = null
    private var adoptedReflection: PreparedReflection? = null
    private var initialized = false
    private var initializationFailed = false
    private var request: SpeechRequest? = null
    private var speechTimeout: Runnable? = null
    private var focusAttempt = 0L
    private var closed = false
    private var completionSession: CompletionAudioSession? = null
    /** A rehearsal requested before the engine was ready; real speech always takes precedence. */
    private var pendingWarmUp: String? = null

    init {
        try {
            platform.initialize(
                onReady = { ready -> onMain {
                    if (!closed) {
                        initialized = ready
                        initializationFailed = !initialized
                        val rehearsal = pendingWarmUp
                        pendingWarmUp = null
                        if (request?.phase == SpeechPhase.WAITING_FOR_ENGINE) {
                            if (initialized) speakPending() else request?.id?.let(::finish)
                        } else if (initialized && rehearsal != null) rehearse(rehearsal)
                    }
                } },
                onDone = { id -> onMain { if (request?.cloudAudio != true) finishSpeech(id) } },
                onError = { id -> onMain {
                    if (request?.id == id && !requireNotNull(request).cloudAudio &&
                        request?.phase == SpeechPhase.SPEAKING) stop(SpeechStopReason.PLAYBACK_ERROR)
                } }
            )
        } catch (_: RuntimeException) {
            initializationFailed = true
            // The exact saved text remains on screen if no speech engine is available.
        }
    }

    override fun speak(text: String) {
        submit(text, rate = 0.94f, onFinished = null, canPlayInstrumental = null)
    }

    override fun speakSavedReflection(text: String, onFinished: () -> Unit) {
        submit(text, rate = 0.94f, onFinished = onFinished, canPlayInstrumental = null)
    }

    override fun warmUp(text: String) {
        if (closed || initializationFailed || !validSpeechText(text)) return
        if (initialized) rehearse(text) else pendingWarmUp = text
    }

    /** A line already in progress loads the same voice, so a rehearsal never competes with it. */
    private fun rehearse(text: String) {
        if (closed || request != null) return
        try { platform.warmUpSpeech(text) } catch (_: RuntimeException) { }
    }

    override fun attachCompletionAudio(session: CompletionAudioSession) {
        completionSession = session
        platform.attachCompletionAudio(session)
    }

    override fun bindReflectionRun(runId: String) {
        if (reflectionRunId != runId) cancelPreparation()
        reflectionRunId = runId
    }

    private fun selectedSpeechGateway(): ReflectionSpeechGateway? {
        val runId = reflectionRunId ?: return platform.reflectionSpeechGateway()
        return platform.reflectionSpeechGateway(runId)
    }

    override fun prepare(text: String) {
        if (closed || completionSession?.canContinue == false || !validSpeechText(text)) {
            cancelPreparation()
            return
        }
        if (preparedReflection?.text == text) return
        cancelPreparation()
        val gateway = try { selectedSpeechGateway() } catch (_: RuntimeException) { null } ?: return
        preparedReflection = PreparedReflection(text, voiceScope.async {
            withTimeoutOrNull(20_000L) { synthesizeAudio(gateway, text) }?.also {
                completionSession?.note(CompletionAudioSession.Event.VOICE_READY)
            }
        })
    }

    override fun cancelPreparation() {
        val abandoned = preparedReflection
        preparedReflection = null
        abandoned?.audio?.cancel()
    }

    private fun cancelAdoptedPreparation() {
        val abandoned = adoptedReflection
        adoptedReflection = null
        abandoned?.audio?.cancel()
    }

    private fun validSpeechText(text: String) = text.isNotBlank() &&
        text.length <= TextToSpeech.getMaxSpeechInputLength()

    private suspend fun synthesizeAudio(gateway: ReflectionSpeechGateway, text: String): ByteArray? = try {
        gateway.synthesize(text)?.takeIf { it.isNotEmpty() && it.size <= MAX_REFLECTION_AUDIO_BYTES }
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { null }

    override fun speakWithSongPassage(
        text: String,
        passage: SongPassageRequest,
        canPlayPassage: () -> Boolean,
        onFinished: () -> Unit
    ) {
        prepareSongPassageConnection()
        submit(text, 0.94f, onFinished, canPlayPassage, passage)
    }

    override fun prepareSongPassageConnection() {
        if (!closed) try { platform.prepareSongPassageConnection() } catch (_: RuntimeException) { }
    }

    override fun speakWithInstrumental(
        text: String,
        canPlayInstrumental: () -> Boolean,
        onFinished: () -> Unit
    ) {
        submit(text, rate = 0.94f, onFinished = onFinished, canPlayInstrumental = canPlayInstrumental)
    }

    override fun speakReceipt(text: String, onFinished: () -> Unit) {
        submit(text, rate = 0.96f, onFinished = onFinished, canPlayInstrumental = null,
            purpose = SpeechPurpose.RECEIPT, runVoice = RunVoiceMode.PREPARED_OR_FETCH)
    }

    override fun speakCompletionFacts(text: String, onFinished: () -> Unit) {
        submit(text, rate = 0.864f, onFinished = onFinished, canPlayInstrumental = null,
            purpose = SpeechPurpose.RECEIPT, runVoice = RunVoiceMode.PREPARED_OR_FETCH,
            deliveryKind = SpeechDeliveryKind.COMPLETION_FACTS)
    }

    override fun speakMileAnnouncement(text: String, onFinished: () -> Unit) {
        submit(text, rate = 0.864f, onFinished = onFinished, canPlayInstrumental = null,
            purpose = SpeechPurpose.RECEIPT, runVoice = RunVoiceMode.PREPARED_OR_FETCH,
            deliveryKind = SpeechDeliveryKind.MILE_ANNOUNCEMENT)
    }

    override fun speakTimedCue(text: String, useRunVoice: Boolean) =
        speakTimedCue(text, useRunVoice) { }

    override fun speakTimedCue(text: String, useRunVoice: Boolean, onFinished: () -> Unit) {
        submit(text, rate = 0.96f, onFinished = onFinished, canPlayInstrumental = null,
            purpose = SpeechPurpose.RECEIPT,
            runVoice = if (useRunVoice) RunVoiceMode.PREPARED_ONLY else RunVoiceMode.NONE,
            deliveryKind = SpeechDeliveryKind.TIMED_CUE)
    }

    private fun submit(
        text: String,
        rate: Float,
        onFinished: (() -> Unit)?,
        canPlayInstrumental: (() -> Boolean)?,
        songPassage: SongPassageRequest? = null,
        purpose: SpeechPurpose = SpeechPurpose.REFLECTION,
        runVoice: RunVoiceMode = RunVoiceMode.NONE,
        deliveryKind: SpeechDeliveryKind = if (purpose == SpeechPurpose.RECEIPT)
            SpeechDeliveryKind.RECEIPT else SpeechDeliveryKind.REFLECTION
    ) {
        // A matching silent request becomes this speech attempt's sole preparation. Detach it
        // before stop() clears the old owner, so an in-flight request is awaited, not repeated.
        val prepared = preparedReflection?.takeIf {
            purpose == SpeechPurpose.REFLECTION && !closed && validSpeechText(text) && it.text == text
        }
        if (prepared != null) preparedReflection = null
        stop()
        if (closed || completionSession?.canContinue == false || !validSpeechText(text)) {
            onFinished?.invoke()
            return
        }
        val next = SpeechRequest(UUID.randomUUID().toString(), text, rate, purpose, onFinished,
            canPlayInstrumental, songPassage, deliveryKind)
        request = next
        noteDelivery(next, SpeechDeliveryStage.REQUESTED)
        // A prepared run-voice line plays at once, so a timed cue never waits for the network.
        val preparedRunVoice = if (runVoice == RunVoiceMode.NONE) null
            else try { platform.preparedRunVoiceAudio(text) } catch (_: RuntimeException) { null }
        if (preparedRunVoice != null) {
            playCloudVoice(next, preparedRunVoice)
            return
        }
        val gateway = when {
            purpose == SpeechPurpose.REFLECTION -> selectedSpeechGateway()
            runVoice == RunVoiceMode.PREPARED_OR_FETCH ->
                try { platform.runVoiceGateway() } catch (_: RuntimeException) { null }
            else -> null
        }
        if (prepared == null && gateway == null) useLocalVoice(next) else {
            adoptedReflection = prepared
            next.phase = SpeechPhase.PREPARING_CLOUD
            // Preserve the original run voice through its bounded request window; reflection
            // preparation keeps its own deadline. Stop/pause still cancels either immediately.
            armTimeout(next.id, if (purpose == SpeechPurpose.RECEIPT) RUN_VOICE_WAIT_MILLIS else 25_000L)
            preparation = voiceScope.launch {
                val audio = if (prepared != null) {
                    try { prepared.audio.await() }
                    catch (cancelled: CancellationException) {
                        // Cancelling the speech owner still exits immediately. A separately
                        // cancelled prepared worker instead falls back once without another call.
                        coroutineContext.ensureActive()
                        null
                    }
                } else synthesizeAudio(requireNotNull(gateway), next.text)
                if (request !== next || closed || next.phase != SpeechPhase.PREPARING_CLOUD) return@launch
                if (adoptedReflection === prepared) adoptedReflection = null
                preparation = null
                if (audio == null) useLocalVoice(next) else playCloudVoice(next, audio)
            }
        }
    }

    private fun useLocalVoice(current: SpeechRequest) {
        if (request !== current || closed) return
        preparation?.cancel()
        preparation = null
        cancelAdoptedPreparation()
        current.cloudAudio = false
        current.phase = SpeechPhase.WAITING_FOR_ENGINE
        clearTimeout()
        try { platform.stopReflectionAudio() } catch (_: RuntimeException) { }
        releaseFocus()
        if (initializationFailed) finish(current.id)
        else if (initialized) speakPending() else armTimeout(current.id, 15_000L)
    }

    private fun playCloudVoice(current: SpeechRequest, audio: ByteArray) {
        if (request !== current || closed) return
        current.cloudAudio = true
        current.phase = SpeechPhase.SPEAKING
        try {
            if (!requestFocusFor(current) { id -> onMain {
                    if (request?.id == id && request?.phase in
                        setOf(SpeechPhase.SPEAKING, SpeechPhase.WAITING_FOR_MUSIC)) stop(SpeechStopReason.FOCUS_LOST)
                } }) {
                waitForMileFocus(current) { playCloudVoice(current, audio) }
                return
            }
            if (request !== current || closed) return
            armSpeechTimeout(current)
            fun ownsCloud(id: String) = request === current && current.id == id &&
                current.cloudAudio && current.phase == SpeechPhase.SPEAKING && !closed
            val onDone: (String) -> Unit = { id -> onMain { if (ownsCloud(id)) finishSpeech(id) } }
            val onUnavailable: (String) -> Unit = { id -> onMain { if (ownsCloud(id)) useLocalVoice(current) } }
            val onError: (String) -> Unit = { id -> onMain { if (ownsCloud(id)) stop(SpeechStopReason.PLAYBACK_ERROR) } }
            val accepted = when {
                current.deliveryKind == SpeechDeliveryKind.COMPLETION_FACTS ->
                    platform.playCompletionFactsAudio(current.id, audio, onDone, onUnavailable, onError)
                current.deliveryKind == SpeechDeliveryKind.MILE_ANNOUNCEMENT ->
                    platform.playMileAnnouncementAudio(current.id, audio, onDone, onUnavailable, onError)
                current.purpose == SpeechPurpose.RECEIPT -> platform.playRunVoiceAudio(current.id, audio, onDone, onUnavailable, onError)
                else -> platform.playReflectionAudio(current.id, audio, onDone, onUnavailable, onError)
            }
            if (accepted && ownsCloud(current.id)) {
                current.deliverySource = SpeechDeliverySource.CLOUD
                noteDelivery(current, SpeechDeliveryStage.CLOUD_QUEUED)
            }
            if (!accepted && ownsCloud(current.id)) useLocalVoice(current)
        } catch (_: RuntimeException) {
            // The platform reports pre-playback failures explicitly. Unknown failures cannot repeat speech.
            if (request === current) stop(SpeechStopReason.PLAYBACK_ERROR)
        }
    }

    override fun stop() = stop(SpeechStopReason.CANCELLED)

    private fun stop(reason: SpeechStopReason) {
        val interrupted = request
        request = null
        interrupted?.let { noteDelivery(it, SpeechDeliveryStage.STOPPED, reason) }
        clearTimeout()
        preparation?.cancel()
        preparation = null
        cancelPreparation()
        cancelAdoptedPreparation()
        try {
            platform.stop()
        } catch (_: RuntimeException) {
            // A disconnected engine must not disturb History navigation.
        }
        stopInstrumental()
        try { platform.stopReflectionAudio() } catch (_: RuntimeException) { }
        releaseFocus()
        interrupted?.onFinished?.invoke()
    }

    override fun close() {
        if (closed) return
        closed = true
        voiceScope.cancel()
        try {
            stop()
        } finally {
            try { platform.close() } catch (_: RuntimeException) {
                // The screen is already leaving; the visible run is still intact.
            }
        }
    }

    private fun speakPending() {
        val current = request ?: return
        if (current.phase != SpeechPhase.WAITING_FOR_ENGINE) return
        current.phase = SpeechPhase.SPEAKING
        try {
            if (!requestFocusFor(current) { id -> onMain {
                    if (request?.id == id && request?.phase in
                        setOf(SpeechPhase.SPEAKING, SpeechPhase.WAITING_FOR_MUSIC)) stop(SpeechStopReason.FOCUS_LOST)
                } }) {
                waitForMileFocus(current) {
                    current.phase = SpeechPhase.WAITING_FOR_ENGINE
                    speakPending()
                }
                return
            }
            if (request?.id != current.id || closed) return
            // The bounded playback budget starts only once a ready engine can queue this text.
            armSpeechTimeout(current)
            val accepted = if (current.purpose == SpeechPurpose.RECEIPT) {
                platform.speakReceipt(current.id, current.text, current.rate)
            } else platform.speak(current.id, current.text, current.rate)
            if (accepted && request === current) {
                current.deliverySource = SpeechDeliverySource.PHONE
                noteDelivery(current, SpeechDeliveryStage.PHONE_QUEUED)
            }
            if (!accepted && request?.id == current.id) stop(SpeechStopReason.PLAYBACK_ERROR)
        } catch (_: RuntimeException) {
            if (request?.id == current.id) stop(SpeechStopReason.PLAYBACK_ERROR)
            // Speech failure is independent of the saved reflection.
        }
    }

    /** Standalone cues duck; completion participants use their shared pause through the platform. */
    private fun requestFocusFor(current: SpeechRequest, onFocusLost: (String) -> Unit): Boolean {
        val attempt = ++focusAttempt
        // Cloud-to-phone fallback reuses the utterance ID, but never the abandoned focus lease.
        val ownedLoss: (String) -> Unit = { id -> onMain {
            if (focusAttempt == attempt && request === current && !closed) onFocusLost(id)
        } }
        return if (current.purpose == SpeechPurpose.REFLECTION)
            platform.requestPausingAudioFocus(current.id, ownedLoss)
        else platform.requestAudioFocus(current.id, ownedLoss)
    }

    /** Retry only admission, before sound has been queued. Retain the same downloaded audio/text. */
    private fun waitForMileFocus(current: SpeechRequest, retry: () -> Unit) {
        if (request !== current || closed) return
        if (current.deliveryKind != SpeechDeliveryKind.MILE_ANNOUNCEMENT) {
            finish(current.id)
            return
        }
        clearTimeout()
        releaseFocus()
        val now = elapsedRealtime()
        if (current.focusWaitStartedAtMillis == null) {
            current.focusWaitStartedAtMillis = now
            noteDelivery(current, SpeechDeliveryStage.WAITING_FOR_FOCUS)
        }
        val deadline = requireNotNull(current.focusWaitStartedAtMillis) + MILE_FOCUS_WAIT_MILLIS
        if (now >= deadline) {
            stop(SpeechStopReason.FOCUS_UNAVAILABLE)
            return
        }
        current.phase = SpeechPhase.WAITING_FOR_FOCUS
        val pending = object : Runnable {
            override fun run() {
                if (speechTimeout !== this || request !== current || closed ||
                    current.phase != SpeechPhase.WAITING_FOR_FOCUS) return
                speechTimeout = null
                if (elapsedRealtime() >= deadline) stop(SpeechStopReason.FOCUS_UNAVAILABLE) else retry()
            }
        }
        speechTimeout = pending
        val delay = minOf(MILE_FOCUS_RETRY_MILLIS, deadline - now)
        if (scheduleTimeout != null) scheduleTimeout.invoke(pending, delay)
        else mainHandler.postDelayed(pending, delay)
    }

    private fun armSpeechTimeout(current: SpeechRequest) {
        val maximum = if (current.purpose == SpeechPurpose.RECEIPT) 120_000L else 600_000L
        armTimeout(current.id, (current.text.length * 100L + 15_000L).coerceIn(30_000L, maximum))
    }

    private fun finishSpeech(utteranceId: String) {
        val current = request?.takeIf {
            it.id == utteranceId && it.phase == SpeechPhase.SPEAKING
        } ?: return
        val allowed = try { current.canPlayInstrumental?.invoke() == true }
        catch (_: RuntimeException) { false }
        if (!allowed || closed || request !== current) {
            finish(utteranceId)
            return
        }
        // Only successful voice completion can schedule music. Keep focus during the brief
        // pause so a background player cannot resume between the voice and selected passage.
        current.phase = SpeechPhase.WAITING_FOR_MUSIC
        clearTimeout()
        if (current.songPassage == null) {
            startMusic(current)
            return
        }
        val handoff = object : Runnable {
            override fun run() {
                if (speechTimeout !== this || request !== current || closed ||
                    current.phase != SpeechPhase.WAITING_FOR_MUSIC) return
                speechTimeout = null
                startMusic(current)
            }
        }
        speechTimeout = handoff
        try {
            if (scheduleTimeout != null) scheduleTimeout.invoke(handoff, REFLECTION_SONG_HANDOFF_MILLIS)
            else mainHandler.postDelayed(handoff, REFLECTION_SONG_HANDOFF_MILLIS)
        } catch (_: RuntimeException) {
            if (request === current) stop()
        }
    }

    private fun startMusic(current: SpeechRequest) {
        if (request !== current || closed || current.phase != SpeechPhase.WAITING_FOR_MUSIC) return
        val allowed = try { current.canPlayInstrumental?.invoke() == true }
        catch (_: RuntimeException) { false }
        if (!allowed || request !== current || closed) {
            if (request === current) finish(current.id)
            return
        }
        current.phase = SpeechPhase.INSTRUMENTAL
        if (current.songPassage == null) releaseFocus()
        if (request !== current || closed) return
        // Track loading and best-effort restoration have their own confirmation budgets.
        // Leave room for every stage and cancellation containment, not just the audible clip.
        armTimeout(current.id, if (current.songPassage != null) 60_000L else 15_000L)
        try {
            val done: (String) -> Unit = { id -> onMain {
                    if (request?.id == id && request?.phase == SpeechPhase.INSTRUMENTAL) finish(id)
                } }
            val error: (String) -> Unit = { id -> onMain {
                    if (request?.id == id && request?.phase == SpeechPhase.INSTRUMENTAL) stop()
                } }
            val accepted = if (current.songPassage != null) {
                platform.playSongPassage(current.id, current.songPassage, done, error, error)
            } else platform.playInstrumental(current.id, done, error, error)
            if (!accepted && request === current) finish(current.id)
        } catch (_: RuntimeException) {
            if (request === current) stop()
        }
    }

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == mainHandler.looper) action() else mainHandler.post { action() }
    }

    private fun armTimeout(id: String, delayMillis: Long) {
        clearTimeout()
        val timeout = object : Runnable {
            override fun run() {
                if (speechTimeout === this && request?.id == id) {
                    val current = requireNotNull(request)
                    if (current.phase == SpeechPhase.PREPARING_CLOUD) useLocalVoice(current)
                    else stop(SpeechStopReason.TIMEOUT)
                }
            }
        }
        speechTimeout = timeout
        if (scheduleTimeout != null) scheduleTimeout.invoke(timeout, delayMillis)
        else mainHandler.postDelayed(timeout, delayMillis)
    }

    private fun clearTimeout() {
        speechTimeout?.let { timeout ->
            if (cancelTimeout != null) cancelTimeout.invoke(timeout) else mainHandler.removeCallbacks(timeout)
        }
        speechTimeout = null
    }

    private fun finish(utteranceId: String) {
        val finished = request?.takeIf { it.id == utteranceId } ?: return
        request = null
        noteDelivery(finished, SpeechDeliveryStage.FINISHED)
        clearTimeout()
        preparation?.cancel()
        preparation = null
        cancelAdoptedPreparation()
        try { platform.stopReflectionAudio() } catch (_: RuntimeException) { }
        stopInstrumental()
        releaseFocus()
        finished.onFinished?.invoke()
    }

    private fun noteDelivery(current: SpeechRequest, stage: SpeechDeliveryStage, reason: SpeechStopReason? = null) {
        val rate = if (current.deliverySource == SpeechDeliverySource.CLOUD) {
            if (current.deliveryKind == SpeechDeliveryKind.COMPLETION_FACTS ||
                current.deliveryKind == SpeechDeliveryKind.MILE_ANNOUNCEMENT) COMPLETION_FACTS_PLAYBACK_SPEED else 1f
        } else current.rate
        try { deliveryDiagnostic(SpeechDeliveryDiagnostic(current.deliveryKind, stage,
            current.deliverySource, rate, (SystemClock.elapsedRealtime() - current.requestedAtMillis).coerceAtLeast(0), reason)) }
        catch (_: RuntimeException) { /* Diagnostics never interrupt speech or tracking. */ }
    }

    private fun stopInstrumental() {
        try { platform.stopSongPassage() } catch (_: RuntimeException) { }
        try { platform.stopInstrumental() }
        catch (_: RuntimeException) { /* Saved text remains available without music playback. */ }
    }

    private fun releaseFocus() {
        ++focusAttempt
        try { platform.releaseAudioFocus() }
        catch (_: RuntimeException) { /* Saved text stays readable if the audio service disconnects. */ }
    }
}

/** Native focus is acquired lazily by a real speaker, never by an injected silent test speaker. */
internal fun completionAudioSessionFor(context: Context, holdMusicUntilSave: Boolean = false,
    onInterrupted: () -> Unit): CompletionAudioSession {
    val appContext = context.applicationContext
    val manager = appContext.getSystemService(AudioManager::class.java)
    val handler = Handler(Looper.getMainLooper())
    var ownedFocus: AudioFocusRequest? = null
    val spotifyConnection = SpotifyAppRemoteConnection.get(appContext)
    val musicControlsOwner = Any()
    val originalPlayer = AndroidSpotifyPassageSession(appContext)
    return CompletionAudioSession(
        snapshot = originalPlayer::snapshot,
        requestPause = request@{ lost ->
            if (!spotifyConnection.tryAcquireAudioOwnership(musicControlsOwner)) return@request false
            // Taking the pause back asks again with the same request, so the system keeps one entry.
            val focus = ownedFocus ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener({ change -> if (change < 0) lost() }, handler)
                .build()
            ownedFocus = focus
            manager?.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        },
        releasePause = {
            val focus = ownedFocus
            ownedFocus = null
            try {
                if (focus != null) manager?.abandonAudioFocusRequest(focus)
            } finally {
                spotifyConnection.releaseAudioOwnership(musicControlsOwner)
            }
            Unit
        },
        onInterrupted = onInterrupted,
        holdMusicUntilSave = holdMusicUntilSave,
        resumeOriginalOnSave = originalPlayer::play,
        diagnostic = { event, elapsedMillis ->
            // Timing only: never song titles, run facts, Energy values, text or credentials.
            if (com.runstate.mobile.BuildConfig.DEBUG) android.util.Log.d(
                "RunStateCompletionAudio", "stage=${event.name} elapsedMs=$elapsedMillis")
        }
    )
}

internal enum class SnippetChimeLevel(val gain: Float) {
    RUN(0.76f), HISTORY(0.47f)
}

/** One local media sound per excerpt, prepared silently without taking audio focus from Spotify. */
private class SnippetClosingChime(context: Context, private val level: SnippetChimeLevel) {
    private var player: MediaPlayer? = null
    private var ready = false

    init {
        try {
            val media = MediaPlayer()
            player = media
            media.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            media.setVolume(level.gain, level.gain)
            media.setOnPreparedListener { if (player === it) ready = true }
            media.setOnErrorListener { _, _, _ -> close(); true }
            context.resources.openRawResourceFd(R.raw.snippet_close).use {
                media.setDataSource(it.fileDescriptor, it.startOffset, it.length)
            }
            media.prepareAsync()
        } catch (_: Exception) {
            close()
        }
    }

    fun play(): Long {
        val duration = try { playIfReady() } catch (_: RuntimeException) { 0L }
        if (com.runstate.mobile.BuildConfig.DEBUG) {
            val result = if (duration > 0L) "started" else "unavailable"
            android.util.Log.d("RunStateSongPassage", "closingChime=$result level=${level.name}")
        }
        return duration
    }

    private fun playIfReady(): Long {
        val media = player ?: return 0L
        if (!ready) return 0L
        ready = false
        val duration = media.duration.toLong()
        if (duration !in 1L..SONG_PASSAGE_RETURN_GAP_MILLIS) return 0L
        media.start()
        return duration
    }

    fun close() {
        val media = player
        player = null
        ready = false
        try { media?.release() } catch (_: RuntimeException) { }
    }
}

internal class AndroidReflectionSpeechPlatform(
    context: Context,
    private val passageSessionFactory: (() -> SongPassageSession)? = null,
    private val snippetChimeLevel: SnippetChimeLevel = SnippetChimeLevel.RUN,
    passageDiagnosticObserver: (SongPassageDiagnostic) -> Unit = ::logSongPassage
) : ReflectionSpeechPlatform {
    private class DeferredPassageLease(
        private val session: SongPassageSession,
        private val scope: CoroutineScope
    ) {
        private var claimed = false

        suspend fun restore(plan: DeferredSongPassageRestore, onPlaybackCommand: () -> Unit): Boolean {
            if (claimed) return false
            claimed = true
            return try {
                SpotifyDeferredSongRestorer(session).restoreAndPlay(plan, onPlaybackCommand)
            } finally {
                withContext(NonCancellable) { session.release() }
            }
        }

        fun abandon() {
            if (claimed) return
            claimed = true
            scope.launch(NonCancellable) { session.release() }
        }
    }

    private class MemoryAudioSource(private var audio: ByteArray?) : MediaDataSource() {
        @Synchronized override fun getSize(): Long = audio?.size?.toLong() ?: 0L
        @Synchronized override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            val bytes = audio ?: return -1
            if (position < 0L) return -1
            if (size == 0) return 0
            if (position >= bytes.size) return -1
            val count = minOf(size, bytes.size - position.toInt())
            bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
            return count
        }
        @Synchronized override fun close() { audio = null }
    }
    private class ReflectionAudio(
        val id: String, val player: MediaPlayer, val source: MemoryAudioSource,
        var started: Boolean = false, var released: Boolean = false,
        var entryShaper: VolumeShaper? = null
    )
    private class InstrumentalPlayback(
        val id: String,
        val player: MediaPlayer,
        var focus: AudioFocusRequest? = null,
        var released: Boolean = false
    )

    private val appContext = context.applicationContext
    private val spotifyConnection by lazy { SpotifyAppRemoteConnection.get(appContext) }
    private val musicControlsOwner = Any()
    override fun reflectionSpeechGateway(): ReflectionSpeechGateway? =
        (appContext as? RunStateApplication)?.reflectionSpeechGateway
    override fun reflectionSpeechGateway(runId: String?): ReflectionSpeechGateway? =
        (appContext as? RunStateApplication)?.reflectionSpeechForRun(runId)
    override fun runVoiceGateway(): ReflectionSpeechGateway? =
        (appContext as? RunStateApplication)?.runVoiceGateway
    override fun preparedRunVoiceAudio(text: String): ByteArray? =
        (appContext as? RunStateApplication)?.runVoiceCues?.audioFor(text)
    private val passageScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val passageDiagnostics = passageDiagnosticObserver
    private var passageController: SpotifySongPassageController? = null
    private var passageJob: Job? = null
    private var passageId: String? = null
    private var deferredPassage: DeferredPassageLease? = null
    private var closingChime: SnippetClosingChime? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val speechAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private var engine: TextToSpeech? = null
    private var focusRequest: AudioFocusRequest? = null
    private var completionAudio: CompletionAudioSession? = null
    private val completionParticipant = Any()
    private var pausedForUtterance: String? = null
    private var resumeMusicAfter: String? = null
    private var localReceiptId: String? = null
    private var instrumental: InstrumentalPlayback? = null
    private var reflectionAudio: ReflectionAudio? = null
    private var closed = false
    @Volatile private var warmUpRequestedAt = 0L

    override fun attachCompletionAudio(session: CompletionAudioSession) {
        if (completionAudio === session) return
        releaseAudioFocus()
        completionAudio = session
        session.begin()
    }

    override fun initialize(onReady: (Boolean) -> Unit, onDone: (String) -> Unit, onError: (String) -> Unit) {
        engine = TextToSpeech(appContext) { result ->
            // Posting also lets the constructor assign engine before a very fast init callback.
            mainHandler.post {
                if (!closed) {
                    try {
                        val activeEngine = engine
                        // The silent rehearsal reports only to its own cleanup, never to a speech owner.
                        val listener = object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {
                                if (utteranceId != null && utteranceId != localReceiptId &&
                                    utteranceId != WARM_UP_UTTERANCE_ID) mainHandler.post {
                                    completionAudio?.note(CompletionAudioSession.Event.REFLECTION_STARTED)
                                }
                            }
                            override fun onDone(utteranceId: String?) {
                                if (utteranceId == WARM_UP_UTTERANCE_ID) finishWarmUp("FINISHED")
                                else utteranceId?.let(onDone)
                            }
                            @Deprecated("Required by the Android speech listener")
                            override fun onError(utteranceId: String?) {
                                if (utteranceId == WARM_UP_UTTERANCE_ID) finishWarmUp("FAILED")
                                else utteranceId?.let(onError)
                            }
                            override fun onError(utteranceId: String?, errorCode: Int) {
                                if (utteranceId == WARM_UP_UTTERANCE_ID) finishWarmUp("FAILED")
                                else utteranceId?.let(onError)
                            }
                            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                                if (utteranceId == WARM_UP_UTTERANCE_ID) finishWarmUp("STOPPED")
                                else utteranceId?.let(onError)
                            }
                        }
                        onReady(result == TextToSpeech.SUCCESS && activeEngine != null &&
                            activeEngine.setAudioAttributes(speechAttributes) == TextToSpeech.SUCCESS &&
                            activeEngine.setOnUtteranceProgressListener(listener) == TextToSpeech.SUCCESS)
                    } catch (_: RuntimeException) { onReady(false) }
                }
            }
        }
    }

    override fun requestAudioFocus(utteranceId: String, onFocusLost: (String) -> Unit): Boolean =
        requestFocus(utteranceId, onFocusLost, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)

    override fun requestPausingAudioFocus(utteranceId: String, onFocusLost: (String) -> Unit): Boolean {
        // Note once per reflection whether Spotify was playing before this pause, so its snippet
        // can resume the runner's song afterward. A repeat request for the same reflection keeps it.
        if (completionAudio == null && pausedForUtterance != utteranceId) {
            pausedForUtterance = utteranceId
            resumeMusicAfter = if (spotifyIsPlaying()) utteranceId else null
        }
        return requestFocus(utteranceId, onFocusLost, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
    }

    private fun spotifyIsPlaying(): Boolean = try {
        AndroidSpotifyPassageSession(appContext).snapshot()?.playback == PassagePlayback.PLAYING
    } catch (_: RuntimeException) { false }

    private fun requestFocus(utteranceId: String, onFocusLost: (String) -> Unit, gain: Int): Boolean {
        completionAudio?.let { return it.acquireVoice(completionParticipant, utteranceId, onFocusLost) }
        // A manual skip already sent to Spotify cannot be cancelled. Decline this focus
        // request rather than race it; normal cues keep their accepted timing unchanged.
        if (!spotifyConnection.tryAcquireAudioOwnership(musicControlsOwner)) return false
        // Every focus listener belongs to one utterance; a queued old LOSS cannot stop a new one.
        try {
            val next = AudioFocusRequest.Builder(gain)
                .setAudioAttributes(speechAttributes)
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener({ change -> if (change < 0) onFocusLost(utteranceId) }, mainHandler)
                .build()
            focusRequest = next
            val granted = audioManager?.requestAudioFocus(next) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            if (!granted) {
                focusRequest = null
                spotifyConnection.releaseAudioOwnership(musicControlsOwner)
            }
            return granted
        } catch (failure: RuntimeException) {
            spotifyConnection.releaseAudioOwnership(musicControlsOwner)
            throw failure
        }
    }

    override fun speak(utteranceId: String, text: String, rate: Float): Boolean =
        speakLocally(utteranceId, text, rate, volume = 1.0f)

    override fun speakReceipt(utteranceId: String, text: String, rate: Float): Boolean {
        localReceiptId = utteranceId
        return speakLocally(utteranceId, text, rate, volume = 0.8f)
    }

    private fun speakLocally(utteranceId: String, text: String, rate: Float, volume: Float): Boolean {
        val activeEngine = engine ?: return false
        // This scales only this utterance; it never changes the phone's media-volume setting.
        val parameters = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume) }
        return activeEngine.setSpeechRate(rate) == TextToSpeech.SUCCESS &&
            activeEngine.speak(text, TextToSpeech.QUEUE_FLUSH, parameters, utteranceId) == TextToSpeech.SUCCESS
    }

    /**
     * Synthesizing into a private file runs the same voice pipeline as speech, without playback or
     * audio focus. The file holds only the fixed rehearsal line and is deleted when the engine stops.
     */
    override fun warmUpSpeech(text: String) {
        val activeEngine = engine ?: return
        if (closed) return
        warmUpRequestedAt = SystemClock.elapsedRealtime()
        logWarmUp("REQUESTED")
        val accepted = try {
            activeEngine.synthesizeToFile(text, Bundle(), warmUpFile(), WARM_UP_UTTERANCE_ID) == TextToSpeech.SUCCESS
        } catch (_: RuntimeException) { false }
        if (!accepted) finishWarmUp("FAILED")
    }

    private fun warmUpFile() = File(appContext.cacheDir, WARM_UP_FILE_NAME)

    private fun finishWarmUp(stage: String) {
        try { warmUpFile().delete() } catch (_: RuntimeException) { }
        logWarmUp(stage)
    }

    /** Timing only, in debug builds: no text, run, song or provider detail. */
    private fun logWarmUp(stage: String) {
        if (com.runstate.mobile.BuildConfig.DEBUG) android.util.Log.d("RunStateVoiceDelivery",
            "kind=WARM_UP stage=$stage elapsedMs=${(SystemClock.elapsedRealtime() - warmUpRequestedAt).coerceAtLeast(0)}")
    }

    override fun playReflectionAudio(
        utteranceId: String, audio: ByteArray,
        onDone: (String) -> Unit, onUnavailable: (String) -> Unit, onError: (String) -> Unit
    ): Boolean = playMemoryAudio(utteranceId, audio, onDone, onUnavailable, onError, runVoice = false)

    override fun playRunVoiceAudio(
        utteranceId: String, audio: ByteArray,
        onDone: (String) -> Unit, onUnavailable: (String) -> Unit, onError: (String) -> Unit
    ): Boolean = playMemoryAudio(utteranceId, audio, onDone, onUnavailable, onError, runVoice = true)

    override fun playCompletionFactsAudio(
        utteranceId: String, audio: ByteArray,
        onDone: (String) -> Unit, onUnavailable: (String) -> Unit, onError: (String) -> Unit
    ): Boolean = playMemoryAudio(utteranceId, audio, onDone, onUnavailable, onError,
        runVoice = true, playbackSpeed = COMPLETION_FACTS_PLAYBACK_SPEED)

    override fun playMileAnnouncementAudio(
        utteranceId: String, audio: ByteArray,
        onDone: (String) -> Unit, onUnavailable: (String) -> Unit, onError: (String) -> Unit
    ): Boolean = playMemoryAudio(utteranceId, audio, onDone, onUnavailable, onError,
        runVoice = true, playbackSpeed = COMPLETION_FACTS_PLAYBACK_SPEED)

    private fun playMemoryAudio(
        utteranceId: String, audio: ByteArray,
        onDone: (String) -> Unit, onUnavailable: (String) -> Unit, onError: (String) -> Unit,
        runVoice: Boolean,
        playbackSpeed: Float = 1.0f
    ): Boolean {
        stopReflectionAudio()
        if (closed || audio.isEmpty()) return false
        val playback = ReflectionAudio(utteranceId, MediaPlayer(), MemoryAudioSource(audio))
        reflectionAudio = playback
        fun owns() = reflectionAudio === playback && !playback.released && !closed
        fun failed() {
            if (!owns()) return
            val hadStarted = playback.started
            releaseReflectionAudio(playback)
            if (hadStarted) onError(playback.id) else onUnavailable(playback.id)
        }
        return try {
            playback.player.setAudioAttributes(speechAttributes)
            playback.player.isLooping = false
            playback.player.setOnPreparedListener { player ->
                if (owns()) try {
                    // Run lines keep the saved facts' level and start crisply; only the reflection eases in.
                    if (runVoice) player.setVolume(RUN_VOICE_VOLUME, RUN_VOICE_VOLUME)
                    // Ease only this reflection's initial attack; keep the first word audible.
                    // This changes neither the designed voice nor the phone/Spotify volume.
                    playback.entryShaper = if (runVoice) null else try {
                        player.createVolumeShaper(VolumeShaper.Configuration.Builder()
                            .setDuration(480L)
                            .setCurve(floatArrayOf(0f, 0.55f, 1f), floatArrayOf(0.58f, 0.9f, 1f))
                            .setInterpolatorType(VolumeShaper.Configuration.INTERPOLATOR_TYPE_CUBIC_MONOTONIC)
                            .build())
                    } catch (_: RuntimeException) { null }
                    player.start()
                    if (!runVoice) completionAudio?.note(CompletionAudioSession.Event.REFLECTION_STARTED)
                    playback.started = true
                    try { playback.entryShaper?.apply(VolumeShaper.Operation.PLAY) }
                    catch (_: RuntimeException) {
                        // Optional polish must not leave speech stuck at its initial lower gain.
                        try { playback.entryShaper?.close() } catch (_: RuntimeException) { }
                        playback.entryShaper = null
                    }
                } catch (_: RuntimeException) { failed() }
            }
            playback.player.setOnCompletionListener {
                if (owns()) {
                    releaseReflectionAudio(playback)
                    onDone(playback.id)
                }
            }
            playback.player.setOnErrorListener { _, _, _ -> failed(); true }
            playback.player.setDataSource(playback.source)
            if (playbackSpeed != 1.0f) try {
                // Set this while Initialized: a nonzero speed set after preparation starts playback.
                playback.player.playbackParams = PlaybackParams().allowDefaults()
                    .setSpeed(playbackSpeed).setPitch(1.0f)
            } catch (_: RuntimeException) {
                // An unsupported pace must still deliver the same facts at the original speed.
            }
            playback.player.prepareAsync()
            true
        } catch (_: Exception) {
            releaseReflectionAudio(playback)
            false
        }
    }

    override fun stopReflectionAudio() {
        reflectionAudio?.let(::releaseReflectionAudio)
    }

    private fun releaseReflectionAudio(playback: ReflectionAudio) {
        if (playback.released) return
        playback.released = true
        if (reflectionAudio === playback) reflectionAudio = null
        try { playback.player.release() } catch (_: RuntimeException) { }
        // Release the player before closing its envelope, avoiding a volume jump during Stop.
        try { playback.entryShaper?.close() } catch (_: RuntimeException) { }
        playback.entryShaper = null
        playback.source.close()
    }

    override fun playInstrumental(
        utteranceId: String,
        onDone: (String) -> Unit,
        onError: (String) -> Unit,
        onFocusLost: (String) -> Unit
    ): Boolean {
        stopInstrumental()
        if (closed) return false
        val playback = InstrumentalPlayback(utteranceId, MediaPlayer())
        instrumental = playback
        fun failed() {
            if (instrumental !== playback || playback.released) return
            releaseInstrumental(playback)
            onError(playback.id)
        }
        try {
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            playback.player.setAudioAttributes(attributes)
            playback.player.isLooping = false
            playback.player.setVolume(0.22f, 0.22f)
            playback.player.setOnPreparedListener { player ->
                if (instrumental === playback && !playback.released && !closed) {
                    try { player.start() } catch (_: RuntimeException) { failed() }
                }
            }
            playback.player.setOnCompletionListener {
                if (instrumental === playback && !playback.released) {
                    releaseInstrumental(playback)
                    onDone(playback.id)
                }
            }
            playback.player.setOnErrorListener { _, _, _ -> failed(); true }
            val nextFocus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attributes)
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener({ change ->
                    if (change < 0 && instrumental === playback && !playback.released) {
                        // Never resume a cue after a call, another player, or lost focus.
                        releaseInstrumental(playback)
                        onFocusLost(playback.id)
                    }
                }, mainHandler)
                .build()
            playback.focus = nextFocus
            val granted = completionAudio?.acquireVoice(completionParticipant, utteranceId, onFocusLost)
                ?: (spotifyConnection.tryAcquireAudioOwnership(playback) &&
                    audioManager?.requestAudioFocus(nextFocus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
            if (completionAudio != null) playback.focus = null
            if (!granted || instrumental !== playback || playback.released || closed) {
                releaseInstrumental(playback)
                return false
            }
            appContext.resources.openRawResourceFd(R.raw.runstate_reflection_instrumental).use { source ->
                playback.player.setDataSource(source.fileDescriptor, source.startOffset, source.length)
            }
            playback.player.prepareAsync()
            return true
        } catch (_: Exception) {
            releaseInstrumental(playback)
            return false
        }
    }

    override fun playSongPassage(
        utteranceId: String,
        passage: SongPassageRequest,
        onDone: (String) -> Unit,
        onError: (String) -> Unit,
        onFocusLost: (String) -> Unit
    ): Boolean {
        stopSongPassage()
        abandonDeferredPassage()
        if (closed) return false
        // Ordinary playback restores after the snippet; run completion may retain it until Save.
        passageId = utteranceId
        passageJob = passageScope.launch {
            val controlsOwner = Any()
            try {
                val result = spotifyPassageMutex.withLock {
                    coroutineContext.ensureActive()
                    // This also covers the native fallback: failing the SDK lease must not
                    // silently bypass a pending manual command through another transport.
                    check(spotifyConnection.tryAcquireAudioOwnership(controlsOwner))
                    // One transport is held until cleanup finishes. A new retry cannot race a
                    // cancelled SDK load, and a live passage never changes transport midway.
                    val session = passageSessionFactory?.invoke()
                        ?: SpotifyAppRemoteConnection.get(appContext).newPassageSession()
                        ?: AndroidSpotifyPassageSession(appContext)
                    val chime = SnippetClosingChime(appContext, snippetChimeLevel)
                    closingChime = chime
                    var sessionTransferred = false
                    val controller = SpotifySongPassageController(session,
                        onEntranceStarting = { completionAudio?.expectPassagePlayback() },
                        onEntranceReady = {
                            completionAudio?.releaseForPassage() ?: releaseAudioFocus()
                        }, quiescePausedBeforeEntry = true, pauseBeforeMusicReturns = true,
                        onPassageEnded = { if (!closed && passageId == utteranceId) chime.play() else 0L },
                        diagnosticObserver = passageDiagnostics,
                        onAudibleTrackLoad = { completionAudio?.expectPassageLoad() },
                        onAudibleTrackContained = { completionAudio?.reholdAfterPassageLoad() })
                    passageController = controller
                    try {
                        session.expectTrack(passage)
                        session.prepareForPlayback()
                        // Recheck after every queued/SDK wait, against the track being admitted.
                        val admitted = session.snapshot()
                        val resumeOriginal = completionAudio?.resumePausedOriginal(admitted)
                            ?: (passage.resumePausedOriginal || resumeMusicAfter == utteranceId)
                        val passageToPlay = passage.copy(resumePausedOriginal = resumeOriginal,
                            keepOriginalPaused = passage.keepOriginalPaused || completionAudio?.holdMusicUntilSave == true,
                            deferOriginalRestore = passage.deferOriginalRestore ||
                                completionAudio?.shouldDeferPassageRestore(admitted) == true)
                        val result = controller.play(passageToPlay)
                        val deferred = result.deferredRestore
                        if (deferred != null) {
                            val completion = completionAudio
                            val lease = DeferredPassageLease(session, passageScope)
                            val registered = completion?.deferPassageRestore(
                                pausedSelection = deferred.pausedSelection,
                                restore = { onPlaybackCommand ->
                                    try { lease.restore(deferred, onPlaybackCommand) }
                                    finally { if (deferredPassage === lease) deferredPassage = null }
                                },
                                abandon = {
                                    if (deferredPassage === lease) deferredPassage = null
                                    lease.abandon()
                                }
                            ) == true
                            if (registered) {
                                deferredPassage = lease
                                sessionTransferred = true
                            } else {
                                return@withLock result.copy(status = SongPassageStatus.FAILED,
                                    deferredRestore = null)
                            }
                        }
                        result
                    }
                    finally {
                        chime.close()
                        if (closingChime === chime) closingChime = null
                        if (!sessionTransferred) withContext(NonCancellable) { session.release() }
                        if (passageController === controller) passageController = null
                    }
                }
                if (passageId == utteranceId && !closed) {
                    passageId = null
                    passageJob = null
                    if (result.status == SongPassageStatus.FINISHED) onDone(utteranceId)
                    else onError(utteranceId)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RuntimeException) {
                if (passageId == utteranceId && !closed) {
                    passageId = null
                    passageJob = null
                    onError(utteranceId)
                }
            } finally {
                spotifyConnection.releaseAudioOwnership(controlsOwner)
            }
        }
        return true
    }

    override fun stopSongPassage() {
        passageId = null
        closingChime?.close()
        closingChime = null
        passageController?.stop()
        passageJob?.cancel()
        passageJob = null
    }

    private fun abandonDeferredPassage() {
        val deferred = deferredPassage ?: return
        deferredPassage = null
        deferred.abandon()
    }

    override fun prepareSongPassageConnection() {
        SpotifyAppRemoteConnection.get(appContext).connectSilently()
    }

    override fun stopInstrumental() {
        instrumental?.let(::releaseInstrumental)
    }

    private fun releaseInstrumental(playback: InstrumentalPlayback) {
        if (playback.released) return
        // Invalidate identity before release/abandon can deliver queued callbacks.
        playback.released = true
        if (instrumental === playback) instrumental = null
        try { playback.player.release() } catch (_: RuntimeException) { }
        val focus = playback.focus
        playback.focus = null
        if (focus != null) {
            try { audioManager?.abandonAudioFocusRequest(focus) } catch (_: RuntimeException) { }
        }
        spotifyConnection.releaseAudioOwnership(playback)
    }

    override fun stop() {
        stopReflectionAudio()
        engine?.stop()
    }
    override fun releaseAudioFocus() {
        completionAudio?.let { it.releaseVoice(completionParticipant); return }
        val owned = focusRequest
        focusRequest = null
        try {
            if (owned != null) audioManager?.abandonAudioFocusRequest(owned)
        } finally {
            spotifyConnection.releaseAudioOwnership(musicControlsOwner)
        }
    }
    override fun close() {
        closed = true
        stopReflectionAudio()
        stopSongPassage()
        abandonDeferredPassage()
        passageScope.cancel()
        stopInstrumental()
        try { releaseAudioFocus() } catch (_: RuntimeException) { }
        val owned = engine
        engine = null
        owned?.shutdown()
        // A rehearsal cut short by shutdown never reports back, so its file is removed here.
        try { warmUpFile().delete() } catch (_: RuntimeException) { }
    }
}

/** Display facts read from local storage; opening a row never starts generation. */
internal data class RunHistoryItem(
    val runId: String,
    val dateLabel: String,
    val metrics: RunMetricsDisplay?,
    val reflectionStatus: String?,
    val reflectionText: String?,
    val energyLabel: String?,
    val isTestData: Boolean,
    val preRunEnergyLabel: String? = null,
    val effort: PostRunEffort? = null,
    val isGpsRun: Boolean = false,
    val energy: ReflectionBranch? = null,
    val reflectionMusicSummary: String? = null,
    val weatherSummary: String? = null,
    /** Frozen at completion; path geometry never infers complete recording by itself. */
    val telemetryCoverage: TelemetryCoverage? = null,
    val preRunEnergy: PreRunEnergy? = null,
    val metricSource: MetricSource? = null,
    val insightEligible: Boolean = true,
    val splitStatus: RunSplitStatus? = null,
    val postRunNote: String? = null,
    val shoeLabel: String? = null,
    val officialStartEpochMillis: Long? = null,
    val finishEpochMillis: Long? = null,
    val startTimezoneId: String? = null,
    val activeDurationMillis: Long? = null,
    val distanceMeters: Double? = null,
    val runIntention: RunIntention? = null,
    val routeLabel: String? = null,
    val energyQuestionVersion: Int? = null,
    val preRunEnergyRecordedAtEpochMillis: Long? = null,
    val postRunEffortRating: Int? = null,
    val postRunEffortQuestionVersion: Int? = null,
    val postRunEffortRecordedAtEpochMillis: Long? = null,
    val postRunEffortUpdatedAtEpochMillis: Long? = null,
    val firstPostRunEffortRating: Int? = null,
    val postRunEnergyRecordedAtEpochMillis: Long? = null,
    val postRunEnergyUpdatedAtEpochMillis: Long? = null,
    val postRunEnergyQuestionVersion: Int? = null,
    val firstPostRunEnergy: ReflectionBranch? = null,
    val firstPostRunEnergyQuestionVersion: Int? = null,
    /** Trusted saved pace before display-unit conversion or rounding. */
    val paceSecondsPerMeter: Double? = null,
    val reflectionSong: SavedReflectionSong? = null,
    val goalSummary: String? = null,
    val runCompany: RunCompany? = null
)

internal sealed interface HistoryRouteDisplay {
    data object Loading : HistoryRouteDisplay
    data class Ready(val data: GpsRoutePreviewData) : HistoryRouteDisplay
    data object Failed : HistoryRouteDisplay
}

private val HistoryDark = Color(0xFF263029)
private val HistoryLightInk = Color(0xFFF4F5ED)
private val HistoryLightMuted = Color(0xFFCAD0C5)
private val HistoryGold = Color(0xFFD6BC72)

/** A single expanded saved record keeps exact reflection text readable on a phone. */
@Composable
internal fun RunHistoryScreen(
    items: List<RunHistoryItem>,
    onBack: () -> Unit,
    onRetryReflection: (String) -> Unit,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false,
    error: String? = null,
    speakerFactory: (Context) -> ReflectionSpeaker = {
        AndroidReflectionSpeaker(it, AndroidReflectionSpeechPlatform(it, snippetChimeLevel = SnippetChimeLevel.HISTORY))
    },
    onSelectEffort: (String, PostRunEffort?) -> Unit = { _, _ -> },
    effortSavingRunId: String? = null,
    effortError: Pair<String, String>? = null,
    onSelectEnergy: (String, ReflectionBranch) -> Unit = { _, _ -> },
    energySavingRunId: String? = null,
    energyError: Pair<String, String>? = null,
    routeLoader: (suspend (String) -> GpsRoutePreviewData)? = null,
    speechLifecycle: Lifecycle = LocalLifecycleOwner.current.lifecycle,
    splitLoader: (suspend (String) -> HistorySplitDisplay)? = null,
    onRetrySplits: suspend (String) -> Unit = {},
    onSelectEffortRating: (String, Int?) -> Unit = { _, _ -> },
    showRecordingSources: Boolean = false,
    onDeleteRun: (suspend (String) -> Boolean)? = null,
    autoPlayOnExpand: Boolean = com.runstate.mobile.BuildConfig.OWNER_TOOLS_ENABLED,
    onSelectCompany: (String, RunCompany?) -> Unit = { _, _ -> },
    companySavingRunId: String? = null,
    companyError: Pair<String, String>? = null,
    showRunStyleLab: Boolean = false
) {
    val listState = rememberLazyListState()
    val choices = if (showRecordingSources)
        listOf(HistoryFilter.ALL, HistoryFilter.GPS, HistoryFilter.SAMPLES)
    else listOf(HistoryFilter.ALL, HistoryFilter.LONGEST, HistoryFilter.FASTEST)
    var selectedFilter by rememberSaveable(showRecordingSources) { mutableStateOf(HistoryFilter.ALL) }
    // An older saved Activity may restore GPS/Samples into the new everyday History view.
    val filter = selectedFilter.takeIf { it in choices } ?: HistoryFilter.ALL
    val availableItems = remember(items, showRecordingSources) {
        historyItemsFor(items, HistoryFilter.ALL, showRecordingSources)
    }
    val visibleItems = remember(items, filter, showRecordingSources) {
        historyItemsFor(items, filter, showRecordingSources)
    }
    // A newly saved run is inserted above the old first row. LazyColumn's stable row keys
    // otherwise preserve that old row as the scroll anchor and hide the new run above it.
    // The saved identity guard leaves initial loading, rotation, and same-run feedback alone.
    val newestRunId = availableItems.firstOrNull()?.runId
    var previousNewestRunId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(newestRunId) {
        if (newestRunId != null) {
            if (previousNewestRunId != null && previousNewestRunId != newestRunId) {
                listState.scrollToItem(0)
            }
            previousNewestRunId = newestRunId
        }
    }
    var expandedRunId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingEffortRunId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingCompanyRunId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingEnergyRunId by rememberSaveable { mutableStateOf<String?>(null) }
    var energyEvidenceOpen by rememberSaveable { mutableStateOf(false) }
    var deletingRunId by rememberSaveable { mutableStateOf<String?>(null) }
    var deletePending by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    val deleteScope = rememberCoroutineScope()
    val currentDeleteRun by rememberUpdatedState(onDeleteRun)
    var speaker by remember { mutableStateOf<ReflectionSpeaker?>(null) }
    var playbackSession by remember { mutableStateOf<CompletionAudioSession?>(null) }
    var playbackAttempt by remember { mutableStateOf<Any?>(null) }
    val currentItems by rememberUpdatedState(items)
    var route by remember { mutableStateOf<Pair<String, HistoryRouteDisplay>?>(null) }
    val currentRouteLoader by rememberUpdatedState(routeLoader)
    var splitDetails by remember { mutableStateOf<Pair<String, HistorySplitDisplay>?>(null) }
    var splitLoadAttempt by remember { mutableStateOf(0) }
    var retrySplitsForRun by remember { mutableStateOf<String?>(null) }
    val currentSplitLoader by rememberUpdatedState(splitLoader)
    val currentSplitRetry by rememberUpdatedState(onRetrySplits)
    val context = LocalContext.current

    fun closeSpeaker() {
        playbackAttempt = null
        val owned = speaker
        speaker = null
        val session = playbackSession
        playbackSession = null
        try { owned?.stop() } catch (_: RuntimeException) { }
        session?.cancel()
        try { owned?.close() } catch (_: RuntimeException) { /* Saved details remain readable. */ }
    }
    fun playReflection(item: RunHistoryItem) {
        val exact = item.reflectionText
        if (playbackAttempt != null || expandedRunId != item.runId || item.reflectionStatus != "READY" ||
            exact.isNullOrBlank() || !speechLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        closeSpeaker()
        val attempt = Any()
        playbackAttempt = attempt
        try {
            val voice = speakerFactory(context).also { speaker = it }
            val passage = item.reflectionSong?.passage
            voice.bindReflectionRun(item.runId)
            val finished = {
                if (playbackAttempt === attempt) {
                    playbackAttempt = null
                    playbackSession?.finish()
                    playbackSession = null
                }
            }
            val session = if (passage == null) null else try {
                completionAudioSessionFor(context) {
                    if (playbackAttempt === attempt) closeSpeaker()
                }
            } catch (_: RuntimeException) { null }
            if (passage == null || session == null) {
                voice.speakSavedReflection(exact, finished)
            } else {
                playbackSession = session
                voice.attachCompletionAudio(session)
                voice.speakWithSongPassage(exact, passage, canPlayPassage = {
                    playbackAttempt === attempt && expandedRunId == item.runId &&
                        speechLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                        currentItems.any { it.runId == item.runId && it.reflectionStatus == "READY" &&
                            it.reflectionText == exact && it.reflectionSong?.passage == passage }
                }, onFinished = finished)
            }
        } catch (_: RuntimeException) {
            closeSpeaker()
        }
    }

    // A removed record must not retain an open route, editor, confirmation or voice.
    LaunchedEffect(availableItems, isLoading) {
        if (!isLoading) {
            if (expandedRunId != null && availableItems.none { it.runId == expandedRunId }) {
                closeSpeaker()
                expandedRunId = null
            }
            if (deletingRunId != null && availableItems.none { it.runId == deletingRunId }) {
                deletingRunId = null
                deleteError = null
            }
        }
    }

    val expandedGpsRun = items.firstOrNull { it.runId == expandedRunId }?.isGpsRun == true
    val expandedSplitStatus = items.firstOrNull { it.runId == expandedRunId }?.splitStatus
    LaunchedEffect(expandedRunId, expandedGpsRun, expandedSplitStatus, splitLoadAttempt) {
        splitDetails = null
        val id = expandedRunId ?: return@LaunchedEffect
        if (!expandedGpsRun) return@LaunchedEffect
        splitDetails = id to HistorySplitDisplay.Loading
        val retryRequested = retrySplitsForRun == id
        retrySplitsForRun = null
        try {
            if (retryRequested) currentSplitRetry(id)
            val display = currentSplitLoader?.invoke(id) ?: if (expandedSplitStatus == null) {
                HistorySplitDisplay.NotRecorded
            } else HistorySplitDisplay.Failed
            coroutineContext.ensureActive()
            splitDetails = id to display
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { splitDetails = id to HistorySplitDisplay.Failed }
    }
    LaunchedEffect(expandedRunId, expandedGpsRun) {
        route = null
        val id = expandedRunId ?: return@LaunchedEffect
        if (!expandedGpsRun) return@LaunchedEffect
        val loader = currentRouteLoader
        if (loader == null) {
            route = id to HistoryRouteDisplay.Failed
            return@LaunchedEffect
        }
        route = id to HistoryRouteDisplay.Loading
        try {
            val data = loader(id)
            coroutineContext.ensureActive()
            route = id to HistoryRouteDisplay.Ready(data)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { route = id to HistoryRouteDisplay.Failed }
    }

    DisposableEffect(speechLifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) closeSpeaker()
        }
        speechLifecycle.addObserver(observer)
        // Read the current speaker on exit, including one created by the last tap before recomposition.
        onDispose {
            speechLifecycle.removeObserver(observer)
            closeSpeaker()
        }
    }
    LaunchedEffect(items, expandedRunId) {
        val openItem = items.firstOrNull { it.runId == expandedRunId }
        if (expandedRunId != null &&
            (openItem?.reflectionStatus != "READY" || openItem?.reflectionText.isNullOrBlank())
        ) {
            closeSpeaker()
        }
    }
    LaunchedEffect(items, editingEffortRunId) {
        if (editingEffortRunId != null && items.none { it.runId == editingEffortRunId }) {
            editingEffortRunId = null
        }
    }
    LaunchedEffect(items, editingEnergyRunId) {
        if (editingEnergyRunId != null &&
            items.firstOrNull { it.runId == editingEnergyRunId }?.reflectionStatus == null
        ) {
            editingEnergyRunId = null
        }
    }

    var previousFilter by rememberSaveable(showRecordingSources) { mutableStateOf(filter) }
    LaunchedEffect(filter) {
        if (previousFilter != filter) {
            listState.scrollToItem(0)
            previousFilter = filter
        }
    }
    val summaryItem = visibleItems.firstOrNull { it.runId == expandedRunId }
        ?: visibleItems.firstOrNull()
    val stateInsight = remember(items, isLoading, error) {
        if (isLoading || error != null) null else runnerStateInsightFor(items)
    }
    val energyFoundation = remember(items, isLoading, error) {
        if (isLoading || error != null) null else runnerEnergyFoundationFor(items)
    }
    val runStyleReport = remember(availableItems, isLoading, error, showRunStyleLab) {
        if (!showRunStyleLab || isLoading || error != null) null else runStyleReportFor(availableItems)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag(RUN_HISTORY_SCREEN_TAG)
            .background(CompletionSurfaceBottom)
    ) {
        val compactSummary = maxHeight < 680.dp || LocalDensity.current.fontScale > 1.25f
        Image(
            painter = painterResource(R.drawable.history_running_trail),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to HistoryDark.copy(alpha = 0.50f),
            0.34f to Color(0xFFF2F4EB).copy(alpha = 0.14f),
            0.72f to Color(0xFFF4F6EF).copy(alpha = 0.64f),
            1f to Color(0xFFFAFBF6).copy(alpha = 0.96f)
        )))
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(
                    onClick = {
                        closeSpeaker()
                        onBack()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 12.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(if (showRecordingSources) "Back to settings" else "Back to run", fontSize = 12.sp)
                }
                Text(
                    text = if (showRecordingSources) "RECORDING SOURCES" else "LOG HISTORY",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.8.sp,
                    modifier = Modifier.semantics { heading() }
                )
            }

            if (summaryItem != null) {
                HistoryMetricsPanel(summaryItem,
                    Modifier.padding(horizontal = 20.dp, vertical = 6.dp), compact = compactSummary)
            }
            if (availableItems.isNotEmpty()) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                        .fillMaxWidth()
                        .background(Color.White.copy(alpha = 0.58f), RoundedCornerShape(24.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    choices.forEach { choice ->
                        Box(
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(if (filter == choice) Color.White.copy(alpha = 0.94f) else Color.Transparent)
                                .selectable(
                                    selected = filter == choice,
                                    role = Role.Tab,
                                    onClick = {
                                        if (filter != choice) {
                                            closeSpeaker()
                                            expandedRunId = null
                                            editingEffortRunId = null
                                            editingEnergyRunId = null
                                            energyEvidenceOpen = false
                                            selectedFilter = choice
                                        }
                                    }
                                )
                                .testTag("runHistoryFilter:" + choice.name),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(if (showRecordingSources && choice == HistoryFilter.ALL) "All records" else choice.label,
                                fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
                                fontWeight = if (filter == choice) FontWeight.Bold else FontWeight.Medium,
                                color = CompletionStrongInk)
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 5.dp)
                        .background(Color(0xFFF5F7EE).copy(alpha = 0.86f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(if (showRecordingSources) "SAVED RECORDS" else "YOUR SAVED RUNS", color = HistoryDark, fontSize = 12.sp,
                        lineHeight = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp,
                        modifier = Modifier.weight(1f).padding(end = 12.dp).semantics { heading() })
                    Text("${visibleItems.size} ${if (visibleItems.size == 1) "activity" else "activities"}",
                        color = HistoryDark, fontSize = 13.sp, lineHeight = 18.sp,
                        fontWeight = FontWeight.Medium, textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.7f))
                }
            }

            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 20.dp, top = 4.dp, end = 20.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().weight(1f).testTag(RUN_HISTORY_LIST_TAG)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        val fadeAtTop = listState.canScrollBackward
                        val fadeAtBottom = listState.canScrollForward
                        if (size.height > 0f && (fadeAtTop || fadeAtBottom)) {
                            val fadeFraction = (20.dp.toPx() / size.height).coerceAtMost(0.5f)
                            // Fade only the scrolling content, revealing the existing photograph.
                            // The first/last resting edge and fixed headings stay fully readable.
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = if (fadeAtTop) 0f else 1f),
                                    fadeFraction to Color.Black,
                                    (1f - fadeFraction) to Color.Black,
                                    1f to Color.Black.copy(alpha = if (fadeAtBottom) 0f else 1f)
                                ),
                                blendMode = BlendMode.DstIn
                            )
                        }
                    }
            ) {
                if (filter != HistoryFilter.SAMPLES && energyFoundation != null) {
                    item(key = "runner-state-insight") {
                        RunnerEnergyFoundationPanel(energyFoundation, onInspect = { energyEvidenceOpen = true })
                    }
                } else if (filter != HistoryFilter.SAMPLES && stateInsight != null) {
                    item(key = "runner-state-insight") { RunnerStateInsightPanel(stateInsight) }
                }
                if (filter != HistoryFilter.SAMPLES && runStyleReport != null) {
                    item(key = "runstyle-lab") { RunStyleLabPanel(runStyleReport) }
                }
                if (isLoading) {
                    item(key = "loading") {
                        HistoryMessage("Loading your saved runs…")
                    }
                }
                if (error != null) {
                    item(key = "error") {
                        HistoryMessage(error)
                    }
                }
                if (!isLoading && error == null && availableItems.isEmpty()) {
                    item(key = "empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color.White.copy(alpha = 0.65f), RoundedCornerShape(22.dp))
                                .padding(22.dp)
                        ) {
                            Text(
                                text = "Your first run starts the story.",
                                color = CompletionStrongInk,
                                fontSize = 23.sp,
                                lineHeight = 30.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Complete a run and it will appear here with its saved details and reflection.",
                                color = CompletionMutedInk,
                                fontSize = 14.sp,
                                lineHeight = 21.sp,
                                modifier = Modifier.padding(top = 10.dp)
                            )
                        }
                    }
                }
                if (!isLoading && error == null && availableItems.isNotEmpty() && visibleItems.isEmpty()) {
                    item(key = "empty-filter") {
                        HistoryMessage(when (filter) {
                            HistoryFilter.GPS -> "No GPS runs saved yet."
                            HistoryFilter.SAMPLES -> "No sample runs saved yet."
                            HistoryFilter.LONGEST -> "No GPS runs with recorded distance yet."
                            HistoryFilter.FASTEST -> "No runs with complete GPS and a recorded average pace yet."
                            HistoryFilter.ALL -> "No runs saved yet."
                        })
                    }
                }
                items(items = visibleItems, key = { it.runId }) { item ->
                    HistoryRow(
                        item = item,
                        expanded = expandedRunId == item.runId,
                        onToggle = {
                            closeSpeaker()
                            val opening = expandedRunId != item.runId
                            expandedRunId = if (opening) item.runId else null
                            if (opening && com.runstate.mobile.BuildConfig.OWNER_TOOLS_ENABLED && autoPlayOnExpand) {
                                playReflection(item)
                            }
                        },
                        replayEnabled = playbackAttempt == null,
                        onReplayReflection = { playReflection(item) },
                        onRetryReflection = { onRetryReflection(item.runId) },
                        onEditEffort = { editingEffortRunId = item.runId },
                        onEditCompany = { editingCompanyRunId = item.runId },
                        companyEditingEnabled = companySavingRunId == null,
                        companySaving = companySavingRunId == item.runId,
                        companyError = companyError?.takeIf { it.first == item.runId }?.second,
                        effortSaving = effortSavingRunId == item.runId,
                        effortError = effortError?.takeIf { it.first == item.runId }?.second,
                        onEditEnergy = { editingEnergyRunId = item.runId },
                        showRunStyleChecklist = showRunStyleLab,
                        runStyleEvaluation = runStyleReport?.evaluations?.get(item.runId),
                        energySaving = energySavingRunId == item.runId,
                        energyError = energyError?.takeIf { it.first == item.runId }?.second,
                        route = route?.takeIf { it.first == item.runId }?.second,
                        splits = splitDetails?.takeIf { it.first == item.runId }?.second,
                        onRetrySplits = {
                            retrySplitsForRun = item.runId
                            splitLoadAttempt += 1
                        },
                        onDelete = onDeleteRun?.let {
                            {
                                closeSpeaker()
                                deletingRunId = item.runId
                                deleteError = null
                            }
                        }
                    )
                }
            }
        }
        val deletingItem = availableItems.firstOrNull { it.runId == deletingRunId }
        if (deletingItem != null && onDeleteRun != null) {
            AlertDialog(
                onDismissRequest = { if (!deletePending) { deletingRunId = null; deleteError = null } },
                modifier = Modifier.testTag("runHistoryDeleteDialog"),
                containerColor = HistoryDark,
                titleContentColor = HistoryLightInk,
                textContentColor = HistoryLightMuted,
                title = { Text("Delete this run?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("${deletingItem.metrics?.distance ?: "Saved run"} · ${deletingItem.dateLabel}",
                            color = HistoryLightInk, fontWeight = FontWeight.Medium)
                        Text("This permanently removes the run and its saved details from this phone. This can't be undone.")
                        deleteError?.let { Text(it, color = Color(0xFFFFB4AB)) }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = !deletePending,
                        modifier = Modifier.testTag("runHistoryDeleteConfirm"),
                        colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFFFB4AB)),
                        onClick = {
                            val delete = currentDeleteRun
                            if (!deletePending && delete != null) {
                                val id = deletingItem.runId
                                deletePending = true
                                deleteError = null
                                closeSpeaker()
                                deleteScope.launch {
                                    try {
                                        if (delete(id)) {
                                            if (expandedRunId == id) {
                                                expandedRunId = null
                                            }
                                            if (editingEffortRunId == id) {
                                                editingEffortRunId = null
                                            }
                                            if (editingEnergyRunId == id) {
                                                editingEnergyRunId = null
                                            }
                                            deletingRunId = null
                                        } else deleteError = "This run couldn't be deleted. Try again."
                                    } catch (cancelled: CancellationException) { throw cancelled }
                                    catch (_: Exception) { deleteError = "This run couldn't be deleted. Try again." }
                                    finally { deletePending = false }
                                }
                            }
                        }
                    ) { Text("Delete") }
                },
                dismissButton = {
                    TextButton(enabled = !deletePending,
                        colors = ButtonDefaults.textButtonColors(contentColor = HistoryLightInk),
                        onClick = { deletingRunId = null; deleteError = null }) { Text("Cancel") }
                },
                properties = DialogProperties(dismissOnBackPress = !deletePending,
                    dismissOnClickOutside = !deletePending)
            )
        }
        val editingCompanyItem = availableItems.firstOrNull { it.runId == editingCompanyRunId }
        if (editingCompanyItem != null) {
            RunCompanySelectionDialog(
                selectedCompany = editingCompanyItem.runCompany,
                enabled = companySavingRunId == null,
                onDismiss = { editingCompanyRunId = null },
                onSelect = { company ->
                    editingCompanyRunId = null
                    onSelectCompany(editingCompanyItem.runId, company)
                }
            )
        }
        val editingItem = availableItems.firstOrNull { it.runId == editingEffortRunId }
        if (editingItem != null && (editingItem.energyQuestionVersion == 2 || editingItem.hasNumericEffortHistory())) {
            EffortRatingSheet(
                selectedRating = editingItem.postRunEffortRating,
                scale = editingItem.effortScaleForEditor(),
                enabled = effortSavingRunId != editingItem.runId,
                onDismiss = { editingEffortRunId = null },
                onSelect = { rating ->
                    editingEffortRunId = null
                    onSelectEffortRating(editingItem.runId, rating)
                }
            )
        } else if (editingItem != null) {
            EffortChoiceSheet(
                selectedEffort = editingItem.effort,
                enabled = effortSavingRunId != editingItem.runId,
                onDismiss = { editingEffortRunId = null },
                onSelect = { effort ->
                    editingEffortRunId = null
                    onSelectEffort(editingItem.runId, effort)
                }
            )
        }
        if (energyEvidenceOpen && energyFoundation != null && filter != HistoryFilter.SAMPLES) {
            RunnerEnergyEvidenceSheet(energyFoundation, onDismiss = { energyEvidenceOpen = false })
        }
        val editingEnergyItem = availableItems.firstOrNull { it.runId == editingEnergyRunId }
        if (editingEnergyItem?.reflectionStatus != null) {
            HistoryEnergyChoiceSheet(
                selectedEnergy = editingEnergyItem.energy,
                clarifiedQuestion = true,
                enabled = energySavingRunId != editingEnergyItem.runId,
                onDismiss = { editingEnergyRunId = null },
                onSelect = { energy ->
                    editingEnergyRunId = null
                    onSelectEnergy(editingEnergyItem.runId, energy)
                }
            )
        }
    }
}

@Composable
private fun HistoryMetricsPanel(
    item: RunHistoryItem,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    Column(
        modifier = modifier.fillMaxWidth()
            .background(Color(0xFFF7F8F1).copy(alpha = 0.82f), RoundedCornerShape(18.dp))
            .border(1.dp, Color.White.copy(alpha = 0.58f), RoundedCornerShape(18.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.metrics?.distance ?: "—",
                    color = HistoryDark,
                    fontFamily = CompletionNumberFont,
                    fontSize = if (compact) 38.sp else 49.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = if (compact) 42.sp else 52.sp,
                    letterSpacing = (-1.5).sp
                )
                Text("DISTANCE", color = CompletionMutedInk, fontSize = 8.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            }
            Column(Modifier.weight(0.85f), horizontalAlignment = Alignment.End) {
                Text(
                    text = item.energyLabel?.let { "ENERGY · ${it.uppercase()}" } ?: "ENERGY NOT RECORDED",
                    color = CompletionStrongInk,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 14.sp,
                    modifier = Modifier.background(Color.White.copy(alpha = 0.40f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                )
                Text(
                    text = item.metrics?.sourceLabel ?: "Metrics unavailable",
                    color = CompletionMutedInk,
                    fontSize = 10.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(top = 5.dp)
                )
            }
        }
        Text(item.dateLabel, color = CompletionStrongInk, fontSize = 10.sp,
            fontWeight = FontWeight.Medium, lineHeight = 16.sp,
            modifier = Modifier.padding(top = 4.dp))
        if (!compact) {
            Spacer(Modifier.fillMaxWidth().padding(top = 10.dp).height(1.dp)
                .background(CompletionStrongInk.copy(alpha = 0.13f)))
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HistorySummaryMetric("PACE", item.metrics?.averagePace ?: "—", Modifier.weight(1f))
                HistorySummaryMetric("TIME", item.metrics?.active ?: "—", Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun HistorySummaryMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, color = HistoryDark, fontFamily = CompletionNumberFont,
            fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Medium)
        Text(label, color = CompletionMutedInk, fontSize = 8.sp,
            fontWeight = FontWeight.SemiBold, letterSpacing = 1.3.sp)
    }
}

@Composable
private fun HistoryMessage(text: String) {
    Text(
        text = text,
        color = CompletionStrongInk,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        modifier = Modifier.fillMaxWidth()
            .background(Color.White.copy(alpha = 0.82f), RoundedCornerShape(14.dp))
            .padding(18.dp)
    )
}

@Composable
private fun HistoryRow(
    item: RunHistoryItem,
    expanded: Boolean,
    onToggle: () -> Unit,
    replayEnabled: Boolean,
    onReplayReflection: () -> Unit,
    onRetryReflection: () -> Unit,
    onEditEffort: () -> Unit,
    onEditCompany: () -> Unit,
    companyEditingEnabled: Boolean,
    companySaving: Boolean,
    companyError: String?,
    effortSaving: Boolean,
    effortError: String?,
    onEditEnergy: () -> Unit,
    showRunStyleChecklist: Boolean,
    runStyleEvaluation: com.runstate.mobile.runstyle.RunStyleRunEvaluation?,
    energySaving: Boolean,
    energyError: String?,
    route: HistoryRouteDisplay?,
    splits: HistorySplitDisplay?,
    onRetrySplits: () -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(13.dp)
    val rowInk = if (expanded) HistoryLightInk else CompletionStrongInk
    val rowMuted = if (expanded) HistoryLightMuted else CompletionMutedInk
    val rowAccent = if (expanded) HistoryGold else CompletionGreen
    val reflectionState = when (item.reflectionStatus) {
        "READY" -> "Reflection saved"
        "PENDING" -> "Reflection pending"
        "FAILED" -> "Reflection unavailable"
        else -> "Saved run"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(tween(250))
            .clip(shape)
            .background(if (expanded) HistoryDark.copy(alpha = 0.96f) else Color(0xFFF5F7EE).copy(alpha = 0.87f))
            .border(1.dp, if (expanded) HistoryGold.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.68f), shape)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(RUN_HISTORY_ROW_TAG_PREFIX + item.runId)
                .semantics {
                    stateDescription = "${if (expanded) "Expanded" else "Collapsed"} · $reflectionState"
                }
                .clickable(
                    role = Role.Button,
                    onClickLabel = if (expanded) "Close run details" else "Open run details",
                    onClick = onToggle
                )
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.width(3.dp).height(31.dp)
                    .background(if (item.isGpsRun) rowAccent else rowMuted.copy(alpha = 0.50f), RoundedCornerShape(2.dp)))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = item.metrics?.distance ?: "—",
                        color = rowInk,
                        fontFamily = CompletionNumberFont,
                        fontSize = if (expanded) 22.sp else 25.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = if (expanded) 26.sp else 29.sp,
                        letterSpacing = (-0.5).sp
                    )
                    Text(
                        text = "${item.metrics?.active ?: "—"} time · ${item.metrics?.averagePace ?: "—"} pace",
                        color = rowMuted,
                        fontSize = 11.sp,
                        lineHeight = 14.sp
                    )
                }
                Column(Modifier.weight(0.80f), horizontalAlignment = Alignment.End) {
                    Text(item.dateLabel, color = rowInk, fontSize = 10.sp,
                        lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = if (expanded) "CLOSE −" else "OPEN +",
                        color = rowMuted,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 15.dp, top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = (item.metrics?.sourceLabel ?: "Metrics unavailable") +
                        if (!expanded && item.reflectionStatus in listOf("PENDING", "FAILED"))
                            " · $reflectionState" else "",
                    color = rowMuted,
                    fontSize = 9.sp,
                    lineHeight = 13.sp,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                if (expanded) {
                    Text(
                        text = reflectionState,
                        color = rowAccent,
                        fontSize = 9.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(0.85f)
                    )
                }
            }
        }
        if (expanded) {
            Column(modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 22.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = "RUNSTATE",
                        color = rowAccent,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.8.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    if (onDelete != null) {
                        var menuOpen by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { menuOpen = true },
                                modifier = Modifier.testTag("runHistoryMenu:" + item.runId)
                                    .semantics { contentDescription = "Run options" }) {
                                Canvas(Modifier.size(20.dp)) {
                                    listOf(0.2f, 0.5f, 0.8f).forEach { y ->
                                        drawCircle(rowMuted, radius = 1.8.dp.toPx(),
                                            center = Offset(size.width / 2, size.height * y))
                                    }
                                }
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false },
                                containerColor = HistoryDark) {
                                DropdownMenuItem(text = { Text("Delete run", color = Color(0xFFFFB4AB)) },
                                    onClick = { menuOpen = false; onDelete() })
                            }
                        }
                    }
                }
                Text(
                    text = when {
                        item.reflectionStatus == "READY" && !item.reflectionText.isNullOrBlank() -> item.reflectionText
                        item.reflectionStatus == "PENDING" -> "Your run is saved. Its reflection is still being prepared."
                        item.reflectionStatus == "FAILED" -> "Your run is saved. The reflection couldn’t be prepared."
                        item.reflectionStatus == null -> "No reflection saved for this run."
                        else -> "Reflection unavailable. Your run is saved."
                    },
                    color = rowInk,
                    fontSize = 17.sp,
                    lineHeight = 25.sp,
                    modifier = Modifier
                        .padding(top = 9.dp, bottom = 10.dp)
                        .testTag(RUN_HISTORY_REFLECTION_TAG_PREFIX + item.runId)
                )
                if (item.reflectionStatus == "READY" && !item.reflectionText.isNullOrBlank()) {
                    item.reflectionSong?.let { song ->
                        Text("Reflection song · ${song.title} — ${song.artist}", color = rowAccent,
                            fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
                    }
                    TextButton(onClick = onReplayReflection, enabled = replayEnabled) {
                        Text("Replay reflection", color = if (replayEnabled) rowInk else rowMuted)
                    }
                }
                item.weatherSummary?.let { summary ->
                    Text(text = summary, color = rowInk.copy(alpha = 0.8f),
                        fontSize = 12.sp, lineHeight = 19.sp,
                        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)
                            .testTag("historyWeather:" + item.runId))
                    RunWeatherCredit(color = rowInk.copy(alpha = 0.8f),
                        modifier = Modifier.padding(bottom = 10.dp))
                }
                if (item.isGpsRun) {
                    when (route) {
                        is HistoryRouteDisplay.Ready -> RecordedRouteDetails(route.data,
                            Modifier.padding(top = 10.dp, bottom = 12.dp)
                                .background(CompletionSurfaceTop, RoundedCornerShape(12.dp)).padding(12.dp),
                            coverage = item.telemetryCoverage)
                        HistoryRouteDisplay.Failed -> Text(
                            "Recorded GPS path couldn't load. Close and reopen this run to retry.",
                            color = rowMuted, fontSize = 12.sp, lineHeight = 18.sp,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                        HistoryRouteDisplay.Loading, null -> Text(
                            "Loading recorded GPS path…", color = rowMuted,
                            fontSize = 12.sp, modifier = Modifier.padding(vertical = 12.dp)
                        )
                    }
                }
                Text(
                    text = "Active time · ${item.metrics?.active ?: "—"}",
                    color = rowMuted,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
                if (item.isGpsRun) HistorySplitsPanel(splits, onRetrySplits)
                item.goalSummary?.let { goal ->
                    Text(goal, color = rowInk, fontSize = 13.sp, lineHeight = 20.sp,
                        modifier = Modifier.padding(top = 12.dp).testTag("runHistoryGoal:" + item.runId))
                }
                item.shoeLabel?.let { shoe ->
                    Text("Shoes · $shoe", color = rowInk, fontSize = 13.sp, lineHeight = 20.sp,
                        modifier = Modifier.padding(top = 12.dp).testTag("historyShoes:" + item.runId))
                }
                if (item.preRunEnergyLabel != null) {
                    Text(
                        text = "Before run · ${item.preRunEnergyLabel}",
                        color = rowInk,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
                item.postRunNote?.takeIf { it.isNotBlank() }?.let { note ->
                    Text("YOUR NOTE", color = rowMuted, fontSize = 10.sp,
                        letterSpacing = 1.sp, modifier = Modifier.padding(top = 14.dp))
                    Text(note, color = rowInk, fontSize = 13.sp, lineHeight = 20.sp,
                        modifier = Modifier.padding(top = 4.dp))
                }
                if (item.reflectionStatus != null) {
                    TextButton(
                        onClick = onEditEnergy,
                        enabled = !energySaving,
                        colors = ButtonDefaults.textButtonColors(contentColor = rowInk),
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 10.dp),
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .heightIn(min = 48.dp)
                            .testTag(RUN_HISTORY_ENERGY_TAG_PREFIX + item.runId)
                    ) {
                        Text(
                            text = item.energyLabel?.let { "After run · $it" } ?: "After run +",
                            fontSize = 13.sp,
                            lineHeight = 20.sp
                        )
                    }
                    if (energySaving) {
                        Text("Saving Energy…", color = rowMuted, fontSize = 12.sp)
                    }
                    if (energyError != null) {
                        Text(energyError, color = rowInk, fontSize = 12.sp, lineHeight = 18.sp)
                    }
                }
                TextButton(
                    onClick = onEditEffort,
                    enabled = !effortSaving,
                    colors = ButtonDefaults.textButtonColors(contentColor = rowMuted),
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 10.dp),
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .heightIn(min = 48.dp)
                        .testTag(RUN_HISTORY_EFFORT_TAG_PREFIX + item.runId)
                ) {
                    Text(
                        text = when {
                            item.hasNumericEffortHistory() -> item.postRunEffortRating
                                ?.let { "EFFORT · ${historyEffortLabel(item)}" } ?: "EFFORT +"
                            item.effort != null -> "EFFORT · ${item.effort.displayLabel().uppercase()}"
                            else -> "EFFORT +"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.1.sp
                    )
                }
                TextButton(onClick = onEditCompany, enabled = companyEditingEnabled,
                    colors = ButtonDefaults.textButtonColors(contentColor = rowMuted),
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 10.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("runHistoryCompany:" + item.runId)) {
                    Text(item.runCompany?.let { "COMPANY · ${it.companyLabel()}" } ?: "COMPANY +",
                        fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.1.sp)
                }
                if (companySaving) Text("Saving company…", color = rowMuted, fontSize = 12.sp)
                companyError?.let { Text(it, color = rowInk, fontSize = 12.sp, lineHeight = 18.sp) }
                intentionEffortDescription(item)?.let { description ->
                    Text(description, color = rowInk, fontSize = 13.sp, lineHeight = 20.sp,
                        modifier = Modifier.testTag("runHistoryIntentionEffort:" + item.runId))
                }
                if (effortSaving) {
                    Text("Saving Effort…", color = rowMuted, fontSize = 12.sp)
                }
                if (effortError != null) {
                    Text(effortError, color = rowInk, fontSize = 12.sp, lineHeight = 18.sp)
                }
                if (showRunStyleChecklist) {
                    RunStyleCharacteristicsChecklist(
                        item = item,
                        evaluation = runStyleEvaluation,
                        onEditEnergy = onEditEnergy,
                        onEditEffort = onEditEffort,
                        onEditCompany = onEditCompany,
                        detectedRoute = (route as? HistoryRouteDisplay.Ready)?.data?.routeLocation,
                        modifier = Modifier.padding(top = 14.dp)
                    )
                }
                if (item.isTestData) {
                    Text(
                        text = "FAKE BACKEND · TEST DATA",
                        color = rowAccent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.1.sp,
                        modifier = Modifier.padding(top = 18.dp)
                    )
                }
                if (item.reflectionText.isNullOrBlank() && item.reflectionStatus in listOf(null, "FAILED", "PENDING")) {
                    OutlinedButton(
                        onClick = onRetryReflection,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = rowInk),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .padding(top = 16.dp)
                            .heightIn(min = 48.dp)
                            .testTag(RUN_HISTORY_RETRY_TAG_PREFIX + item.runId)
                    ) {
                        Text(if (item.reflectionStatus == "PENDING") "Check again" else "Retry reflection")
                    }
                }
            }
        }
    }
}

/** Updating historical Energy reports feedback only; opening or choosing never reads the reply. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryEnergyChoiceSheet(
    selectedEnergy: ReflectionBranch?,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onSelect: (ReflectionBranch) -> Unit,
    clarifiedQuestion: Boolean = false
) {
    val choices = listOf(
        ReflectionBranch.SPENT to "Spent",
        ReflectionBranch.FEELING_GOOD to "Feeling Good",
        ReflectionBranch.POWERED_UP to "Powered Up"
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = CompletionSurfaceTop,
        modifier = Modifier.testTag(RUN_HISTORY_ENERGY_SHEET_TAG)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = if (clarifiedQuestion) "Physical energy after this run" else "How did you feel after this run?",
                color = CompletionStrongInk,
                fontSize = 22.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(bottom = 10.dp)
            )
            choices.forEach { (branch, label) ->
                OutlinedButton(
                    onClick = { onSelect(branch) },
                    enabled = enabled,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CompletionStrongInk),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag(RUN_HISTORY_ENERGY_CHOICE_TAG_PREFIX + branch.name)
                        .semantics { selected = branch == selectedEnergy }
                ) {
                    Text(
                        text = if (!clarifiedQuestion) label else label + " · " + when (branch) {
                            ReflectionBranch.SPENT -> "Low energy"
                            ReflectionBranch.FEELING_GOOD -> "Steady energy"
                            ReflectionBranch.POWERED_UP -> "High energy"
                            ReflectionBranch.NO_SELECTION -> "Not sure"
                        },
                        fontWeight = if (branch == selectedEnergy) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
            if (clarifiedQuestion) {
                TextButton(onClick = { onSelect(ReflectionBranch.NO_SELECTION) }, enabled = enabled,
                    modifier = Modifier.heightIn(min = 48.dp).testTag(RUN_HISTORY_ENERGY_CHOICE_TAG_PREFIX + "NO_SELECTION")) {
                    Text("Not sure", color = CompletionMutedInk)
                }
            }
        }
    }
}
