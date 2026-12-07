package com.runstate.mobile.music

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.runstate.mobile.BuildConfig
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.android.appremote.api.error.AuthenticationFailedException
import com.spotify.android.appremote.api.error.UserNotAuthorizedException
import com.spotify.protocol.client.Subscription
import com.spotify.protocol.types.Capabilities
import com.spotify.protocol.types.Image
import com.spotify.protocol.types.PlayerState
import com.spotify.sdk.android.auth.AuthorizationClient
import com.spotify.sdk.android.auth.AuthorizationRequest
import com.spotify.sdk.android.auth.AuthorizationResponse
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlin.math.abs

internal enum class SpotifyRemoteConnectionStatus { DISCONNECTED, CONNECTING, READY, NEEDS_AUTH, ERROR }
internal data class SpotifyRemoteConnectionState(
    val status: SpotifyRemoteConnectionStatus,
    val configured: Boolean,
    val canPlayOnDemand: Boolean = false,
    /** Safe diagnostic category only: never an exception message, URI, credential or account data. */
    val failureCategory: String? = null
)

/** Process-local SDK connection. The persisted flag is permission to reconnect, never an account token. */
internal class SpotifyAppRemoteConnection internal constructor(
    context: Context,
    private val connector: Connector = SpotifySdkConnector,
    private val preferences: SharedPreferences = context.applicationContext
        .getSharedPreferences("spotify_remote_connection", Context.MODE_PRIVATE),
    private val clientId: String = BuildConfig.SPOTIFY_CLIENT_ID
) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val configured = clientId.matches(Regex("[A-Fa-f0-9]{32}"))
    private val mutableState = MutableStateFlow(SpotifyRemoteConnectionState(
        if (configured && !hasGrant()) SpotifyRemoteConnectionStatus.NEEDS_AUTH else SpotifyRemoteConnectionStatus.DISCONNECTED,
        configured))
    val state: StateFlow<SpotifyRemoteConnectionState> = mutableState.asStateFlow()
    private val mutableLivePlayer = MutableStateFlow(SpotifyLivePlayerState())
    val livePlayer: StateFlow<SpotifyLivePlayerState> = mutableLivePlayer.asStateFlow()
    /** A preflight diagnostic, not proof that Spotify will accept the next connection. */
    val hasRememberedAuthorization: Boolean get() = hasGrant()
    private var generation = 0L
    private var remote: SpotifyAppRemote? = null
    private var playerSubscription: Subscription<PlayerState>? = null
    private var capabilitySubscription: Subscription<Capabilities>? = null
    private var player: PlayerState? = null
    private var playerReceivedAt = 0L
    private var playerRevision = 0L
    private var capabilitiesKnown = false
    private var onDemand = false
    private var background = true
    private var interactiveConnecting = false
    private var refreshPending = false
    private var refreshRequest = 0L
    private var lastRefreshAt = 0L
    private var recoveryAttempts = 0
    private var pendingRecovery: Runnable? = null
    private val sessions = mutableSetOf<RemotePassageSession>()
    private val manualCommands = SpotifyManualCommandGate()
    private var manualMessage: String? = null
    private var artworkKey: Pair<String?, String?>? = null
    private var artworkRequest = 0L
    private var artwork: Bitmap? = null
    private var loadingArtwork = false

    init { publishLivePlayer() }

    private fun hasGrant() = configured && preferences.getString("authorized_client", null) == clientId
    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == main.looper) action() else main.post(action)
    }

    /**
     * Explicit Connect Spotify. On Android 14+ the App Remote kit's own approval screen is started
     * by Spotify from the background and blocked, so the connection hangs. Spotify's login library
     * opens the same approval from RunState while it is on screen; once approved, App Remote
     * connects without any approval UI. A remembered grant retries that connection directly;
     * only missing/revoked authorization opens approval. Null means no approval UI is needed.
     */
    fun connectFromUserAction(activity: Activity): Intent? {
        check(Looper.myLooper() == main.looper)
        if (!configured) return null
        background = false
        if (interactiveConnecting || sessions.isNotEmpty() || manualCommands.busy) return null
        if (hasGrant()) {
            requestConnection()
            return null
        }
        clearConnection(SpotifyRemoteConnectionStatus.CONNECTING)
        // Keep this attempt alive while Spotify's approval screen puts RunState in the background.
        interactiveConnecting = true
        // Activity results survive process recreation. Keep only the fact that we requested
        // approval, never the returned code/token, so a legitimate restored result can settle.
        preferences.edit().putBoolean("authorization_pending", true).apply()
        return try {
            val request = AuthorizationRequest.Builder(clientId,
                AuthorizationResponse.Type.CODE, BuildConfig.SPOTIFY_REDIRECT_URI)
                .setScopes(arrayOf("app-remote-control")).build()
            AuthorizationClient.createLoginActivityIntent(activity, request)
        } catch (_: RuntimeException) {
            authorizationFailed("AuthorizationUnavailable")
            null
        }
    }

    /** The returned code is never used or stored: App Remote relies on the Spotify app's own session. */
    fun onAuthorizationResult(resultCode: Int, data: Intent?) = onMain {
        // Disconnect or another settled attempt must not be undone by an old Activity result.
        if (!preferences.getBoolean("authorization_pending", false)) return@onMain
        val response = try { AuthorizationClient.getResponse(resultCode, data) } catch (_: RuntimeException) { null }
        val errorCode = response?.error
        when (response?.type) {
            AuthorizationResponse.Type.CODE, AuthorizationResponse.Type.TOKEN -> {
                preferences.edit().remove("authorization_pending").putString("authorized_client", clientId).apply()
                clearConnection(SpotifyRemoteConnectionStatus.DISCONNECTED)
                // Activity results can arrive before ON_START. Remember consent now; let the
                // real foreground event reconnect rather than claiming the Activity is visible.
                if (!background) requestConnection()
            }
            AuthorizationResponse.Type.CANCELLED -> authorizationFailed("AuthorizationCancelled")
            AuthorizationResponse.Type.ERROR -> authorizationFailed(spotifyAuthorizationErrorCategory(errorCode))
            else -> authorizationFailed("AuthorizationIncomplete")
        }
    }

    private fun authorizationFailed(category: String) {
        preferences.edit().remove("authorization_pending").remove("authorized_client").apply()
        recordDebugFailure(category)
        clearConnection(SpotifyRemoteConnectionStatus.NEEDS_AUTH, category)
    }
    fun connectSilently() = onMain {
        if (!background && hasGrant()) requestConnection()
    }
    fun onForeground() = onMain { background = false; if (hasGrant()) requestConnection() }
    fun onBackground() = onMain { background = true; disconnectIfIdle() }

    private fun requestConnection() {
        cancelRecovery()
        recoveryAttempts = 0
        connect(appContext, interactive = false)
    }

    private fun cancelRecovery() {
        pendingRecovery?.let(main::removeCallbacks)
        pendingRecovery = null
    }

    /** Recover the link only. Never replay a playback command or open Spotify's approval UI. */
    private fun recoverIfIdle() {
        if (pendingRecovery != null || background || !hasGrant() || recoveryAttempts >= 2 ||
            sessions.isNotEmpty() || manualCommands.busy ||
            state.value.status != SpotifyRemoteConnectionStatus.ERROR ||
            state.value.failureCategory in setOf("NotLoggedInException", "SpotifyNotInstalledException")) return
        val attempt = generation
        val retry = Runnable {
            pendingRecovery = null
            if (generation == attempt && !background && hasGrant() &&
                sessions.isEmpty() && !manualCommands.busy) {
                recoveryAttempts++
                connect(appContext, interactive = false)
            }
        }
        pendingRecovery = retry
        main.postDelayed(retry, if (recoveryAttempts == 0) 1_000L else 3_000L)
    }

    /** Explicit disconnect also removes automatic reconnection permission. */
    fun disconnect() = onMain {
        preferences.edit().remove("authorization_pending").remove("authorized_client").apply()
        artworkKey = null
        artwork = null
        loadingArtwork = false
        artworkRequest++
        sessions.toList().forEach { it.cancelPendingTrackLoad() }
        background = true
        if (sessions.isEmpty()) clearConnection(SpotifyRemoteConnectionStatus.DISCONNECTED) else publishLivePlayer()
    }

    private fun disconnectIfIdle() {
        if (background) cancelRecovery()
        // Spotify authorization temporarily backgrounds this Activity. Let that explicit
        // attempt finish and remember its result before releasing the idle connection.
        if (background && sessions.isEmpty() && !manualCommands.busy && !interactiveConnecting)
            clearConnection(SpotifyRemoteConnectionStatus.DISCONNECTED, mutableState.value.failureCategory,
                keepArtwork = hasGrant())
    }

    private fun clearConnection(status: SpotifyRemoteConnectionStatus, failureCategory: String? = null,
                                keepArtwork: Boolean = false) {
        cancelRecovery()
        generation++
        interactiveConnecting = false
        playerSubscription?.cancel(); playerSubscription = null
        capabilitySubscription?.cancel(); capabilitySubscription = null
        val old = remote
        remote = null
        player = null
        playerRevision++
        playerReceivedAt = 0L
        // Keep a completed image for a normal reconnect. It can only be displayed after a fresh
        // player report confirms the same recording and image URI in updateArtwork().
        if (!keepArtwork || artwork == null || artworkKey?.first.isNullOrBlank() ||
            artworkKey?.second.isNullOrBlank()) {
            artworkKey = null
            artwork = null
        }
        artworkRequest++
        manualMessage = null
        loadingArtwork = false
        capabilitiesKnown = false
        onDemand = false
        refreshPending = false
        refreshRequest++
        if (old != null) try { connector.disconnect(old) } catch (_: RuntimeException) { }
        // Core voice must not remain blocked by an SDK command that never calls back.
        // Invalidate only after disconnecting; stale results cannot unlock a future tap.
        manualCommands.invalidateConnection()
        mutableState.value = SpotifyRemoteConnectionState(status, configured, failureCategory = failureCategory)
        publishLivePlayer()
    }

    private fun connect(context: Context, interactive: Boolean) {
        if (!configured || !interactive && !hasGrant()) return
        if (remote?.isConnected == true) { refreshPlayer(force = true); return }
        if (mutableState.value.status == SpotifyRemoteConnectionStatus.CONNECTING) return
        // A retry must not replace a transport while a tap or passage is still settling.
        // Its existing completion/timeout releases ownership; the next explicit retry is safe.
        if (sessions.isNotEmpty() || manualCommands.busy) return
        clearConnection(SpotifyRemoteConnectionStatus.CONNECTING, keepArtwork = !interactive && hasGrant())
        interactiveConnecting = interactive
        val attempt = generation
        val params = ConnectionParams.Builder(clientId)
            .setRedirectUri(BuildConfig.SPOTIFY_REDIRECT_URI).showAuthView(interactive).build()
        val timeout = Runnable {
            if (generation == attempt && mutableState.value.status == SpotifyRemoteConnectionStatus.CONNECTING) {
                val category = when {
                    remote == null -> "ConnectionTimeout"
                    player == null && !capabilitiesKnown -> "ReadinessTimeout"
                    player == null -> "PlayerStateTimeout"
                    else -> "CapabilitiesTimeout"
                }
                recordDebugFailure(category)
                clearConnection(SpotifyRemoteConnectionStatus.ERROR, category)
                recoverIfIdle()
            }
        }
        main.postDelayed(timeout, 20_000L)
        try {
            connector.connect(context, params, object : Connector.ConnectionListener {
                override fun onConnected(connected: SpotifyAppRemote) = onMain {
                    if (generation != attempt) { connector.disconnect(connected); return@onMain }
                    interactiveConnecting = false
                    remote = connected
                    preferences.edit().putString("authorized_client", clientId).apply()
                    try {
                        playerSubscription = connected.playerApi.subscribeToPlayerState().also { subscription ->
                            subscription.setEventCallback { next -> onMain {
                                if (generation == attempt && remote === connected) acceptPlayer(next)
                            } }
                            subscription.setErrorCallback { failure -> onMain { failed(attempt, failure) } }
                        }
                        capabilitySubscription = connected.userApi.subscribeToCapabilities().also { subscription ->
                            subscription.setEventCallback { next -> onMain {
                                if (generation == attempt && remote === connected) acceptCapabilities(next)
                            } }
                            subscription.setErrorCallback { failure -> onMain { failed(attempt, failure) } }
                        }
                        connected.userApi.capabilities.setResultCallback { next -> onMain {
                            if (generation == attempt && remote === connected) acceptCapabilities(next)
                        } }.setErrorCallback { failure -> onMain { failed(attempt, failure) } }
                        refreshPlayer(force = true)
                    } catch (failure: RuntimeException) { failed(attempt, failure) }
                    disconnectIfIdle()
                }
                override fun onFailure(failure: Throwable) = onMain { failed(attempt, failure) }
            })
        } catch (failure: RuntimeException) { failed(attempt, failure) }
    }

    private fun failed(attempt: Long, failure: Throwable) {
        if (generation != attempt) return
        // A missing Spotify login is not revoked app consent. Keep the remembered grant so
        // returning after sign-in, or reopening the player, can retry without a new approval.
        val auth = failure is UserNotAuthorizedException || failure is AuthenticationFailedException
        if (auth) preferences.edit().remove("authorized_client").apply()
        val category = spotifyRemoteFailureCategory(failure)
        recordDebugFailure(category)
        clearConnection(if (auth) SpotifyRemoteConnectionStatus.NEEDS_AUTH else SpotifyRemoteConnectionStatus.ERROR,
            category)
        recoverIfIdle()
    }

    private fun recordDebugFailure(category: String) {
        if (!BuildConfig.DEBUG) return
        val bounded = category.takeIf { it.matches(Regex("[A-Za-z][A-Za-z0-9_]{0,79}")) } ?: "UnknownFailure"
        // Intentionally omit Throwable/message/cause, provider payloads, account and recording identifiers.
        preferences.edit().putString("debug_last_failure_category", bounded).apply()
        Log.i("RunStateSpotify", "Connection failure category: $bounded")
    }

    private fun acceptCapabilities(next: Capabilities) { capabilitiesKnown = true; onDemand = next.canPlayOnDemand; publishReady() }
    private fun acceptPlayer(next: PlayerState) {
        player = next
        playerRevision++
        playerReceivedAt = SystemClock.elapsedRealtime()
        sessions.toList().forEach { it.observe(next) }
        updateArtwork(next)
        publishReady()
    }
    private fun publishReady() {
        if (remote?.isConnected == true && player != null && capabilitiesKnown)
            mutableState.value = SpotifyRemoteConnectionState(SpotifyRemoteConnectionStatus.READY, configured, onDemand)
        publishLivePlayer()
    }

    private fun publishLivePlayer() {
        val authorized = hasGrant()
        val linked = authorized && remote?.isConnected == true
        val status = state.value.status
        val ready = linked && status == SpotifyRemoteConnectionStatus.READY
        // The foreground observer reconnects automatically after a normal idle disconnect.
        val connecting = status == SpotifyRemoteConnectionStatus.CONNECTING ||
            (status == SpotifyRemoteConnectionStatus.DISCONNECTED && authorized && background)
        val current = player.takeIf { linked && (ready || connecting) }
        val track = current?.track
        val owned = sessions.isNotEmpty() || manualCommands.blocked
        val controls = ready && track != null && !owned && !manualCommands.busy
        val message = when {
            !configured -> "Spotify is not configured."
            state.value.status == SpotifyRemoteConnectionStatus.NEEDS_AUTH -> "Connect Spotify in Settings."
            state.value.status == SpotifyRemoteConnectionStatus.CONNECTING -> "Connecting to Spotify…"
            state.value.failureCategory == "NotLoggedInException" -> "Sign in to Spotify, then return to RunState."
            !ready -> "Open Spotify or reconnect in Settings."
            track == null -> "Choose a song in Spotify."
            owned -> "Music controls return after the announcement."
            else -> manualMessage
        }
        mutableLivePlayer.value = SpotifyLivePlayerState(
            connected = ready,
            connecting = connecting,
            canConnect = configured && !ready && !connecting && state.value.failureCategory != "NotLoggedInException",
            trackUri = track?.uri?.takeIf { ready },
            title = track?.name?.takeIf { it.isNotBlank() },
            artist = track?.artists?.mapNotNull { it.name?.takeIf(String::isNotBlank) }
                ?.joinToString(", ")?.takeIf(String::isNotBlank) ?: track?.artist?.name,
            album = track?.album?.name,
            artwork = artwork.takeIf { track != null },
            durationMillis = track?.duration?.coerceAtLeast(0L) ?: 0L,
            positionMillis = current?.playbackPosition ?: 0L,
            positionReceivedAtElapsedRealtime = if (current != null) playerReceivedAt else 0L,
            paused = current?.isPaused ?: true,
            playbackSpeed = current?.playbackSpeed ?: 0f,
            canSkipPrevious = controls && current?.playbackRestrictions?.canSkipPrev == true,
            canSkipNext = controls && current?.playbackRestrictions?.canSkipNext == true,
            // SDK 0.8.0 has no pause/resume restriction field; canPlayOnDemand applies to choosing a track.
            canTogglePlayback = controls,
            busy = manualCommands.busy || owned,
            unavailableMessage = message,
            loadingArtwork = track != null && loadingArtwork
        )
    }

    private fun updateArtwork(next: PlayerState) {
        val track = next.track
        val key = track?.uri to track?.imageUri?.raw
        if (artworkKey == key) return
        artworkKey = key
        artwork = null
        loadingArtwork = false
        val request = ++artworkRequest
        val connected = remote?.takeIf { it.isConnected } ?: return
        val imageUri = track?.imageUri?.takeIf { !it.raw.isNullOrBlank() } ?: return
        val attempt = generation
        loadingArtwork = true
        try {
            connected.imagesApi.getImage(imageUri, Image.Dimension.MEDIUM)
                .setResultCallback { image -> onMain {
                    if (generation == attempt && remote === connected && artworkRequest == request && artworkKey == key) {
                        artwork = image
                        loadingArtwork = false
                        publishLivePlayer()
                    }
                } }.setErrorCallback { onMain {
                    // Keep the honest empty-art fallback. Never reuse another song's picture.
                    if (generation == attempt && artworkRequest == request) {
                        loadingArtwork = false
                        publishLivePlayer()
                    }
                } }
        } catch (_: RuntimeException) { loadingArtwork = false }
    }

    /** Synchronous native audio boundary; each owner releases only its own lease. */
    fun tryAcquireAudioOwnership(owner: Any): Boolean {
        check(Looper.myLooper() == main.looper)
        return manualCommands.acquireAudio(owner).also { publishLivePlayer() }
    }

    fun releaseAudioOwnership(owner: Any) = onMain {
        manualCommands.releaseAudio(owner)
        publishLivePlayer()
    }

    /** Explicit user controls only; none of these runs when the player view merely opens. */
    fun previous() = manualCommand(ManualAction.PREVIOUS)
    fun next() = manualCommand(ManualAction.NEXT)
    fun togglePlayback() = manualCommand(ManualAction.TOGGLE)

    private enum class ManualAction { PREVIOUS, NEXT, TOGGLE }

    private fun manualCommand(action: ManualAction) = onMain {
        publishLivePlayer()
        val current = livePlayer.value
        val allowed = when (action) {
            ManualAction.PREVIOUS -> current.canSkipPrevious
            ManualAction.NEXT -> current.canSkipNext
            ManualAction.TOGGLE -> current.canTogglePlayback
        }
        val connected = remote?.takeIf { it.isConnected } ?: return@onMain
        val token = manualCommands.begin(allowed, sessions.isNotEmpty()) ?: return@onMain
        val attempt = generation
        manualMessage = null
        publishLivePlayer()
        fun stillOwned() = generation == attempt && remote === connected && manualCommands.owns(token)
        fun settleObsolete(): Boolean {
            if (stillOwned()) return false
            // Settlement proves only this earlier tap is done. Never apply its metadata to
            // a newer connection or clear a different command's gate.
            if (manualCommands.finish(token)) {
                publishLivePlayer()
                disconnectIfIdle()
            }
            return true
        }
        fun failedCommand(failure: Throwable) {
            if (settleObsolete()) return
            manualCommands.finish(token)
            // An unacknowledged toggle may already have reached Spotify. Discard its cached
            // paused flag and reconnect for fresh state; never replay the uncertain command.
            failed(attempt, failure)
        }
        fun failedObservation(failure: Throwable) {
            if (settleObsolete()) return
            // The command was acknowledged, but its resulting state is unknown. Do not
            // let the next toggle guess from the old paused flag.
            manualCommands.finish(token)
            failed(attempt, failure)
        }
        try {
            val result = when (action) {
                ManualAction.PREVIOUS -> connected.playerApi.skipPrevious()
                ManualAction.NEXT -> connected.playerApi.skipNext()
                ManualAction.TOGGLE -> if (current.paused) connected.playerApi.resume() else connected.playerApi.pause()
            }
            result.setResultCallback { onMain acknowledged@{
                if (settleObsolete()) return@acknowledged
                // Refresh after acknowledgement before another tap can decide pause versus resume.
                val queriedRevision = playerRevision
                try {
                    connected.playerApi.playerState.setResultCallback { observed -> onMain {
                        if (!settleObsolete()) {
                            if (queriedRevision == playerRevision) acceptPlayer(observed)
                            manualCommands.finish(token)
                            manualMessage = null
                            publishLivePlayer()
                            disconnectIfIdle()
                        }
                    } }.setErrorCallback { failure -> onMain { failedObservation(failure) } }
                } catch (failure: RuntimeException) { failedObservation(failure) }
            } }.setErrorCallback { failure -> onMain { failedCommand(failure) } }
        } catch (failure: RuntimeException) { failedCommand(failure) }
        main.postDelayed({
            if (manualCommands.owns(token)) {
                // Drop the remote and its cached player rather than leave core announcements
                // disabled indefinitely. Reconnection only reads state; no command is replayed.
                recordDebugFailure("PlaybackCommandTimeout")
                clearConnection(SpotifyRemoteConnectionStatus.ERROR, "PlaybackCommandTimeout")
                recoverIfIdle()
            }
        }, 5_000L)
    }
    private fun refreshPlayer(force: Boolean = false) {
        val connected = remote?.takeIf { it.isConnected } ?: return
        val now = SystemClock.elapsedRealtime()
        if (refreshPending || !force && now - lastRefreshAt < 250L) return
        val attempt = generation
        val request = ++refreshRequest
        val queriedRevision = playerRevision
        lastRefreshAt = now
        refreshPending = true
        try {
            connected.playerApi.playerState.setResultCallback { next -> onMain {
                if (generation == attempt && remote === connected && refreshRequest == request) {
                    refreshPending = false
                    // A reply to an older query must not overwrite a newer subscription event.
                    if (queriedRevision == playerRevision) acceptPlayer(next)
                }
            } }.setErrorCallback { failure -> onMain {
                if (generation == attempt && refreshRequest == request) { refreshPending = false; failed(attempt, failure) }
            } }
        } catch (failure: RuntimeException) { refreshPending = false; failed(attempt, failure) }
        main.postDelayed({
            if (generation == attempt && refreshRequest == request && refreshPending) {
                refreshPending = false
                // A newer subscription event already supplied the state this query sought.
                if (queriedRevision != playerRevision) return@postDelayed
                // A cached connected handle is insufficient when Spotify stops answering.
                recordDebugFailure("PlayerStateTimeout")
                clearConnection(SpotifyRemoteConnectionStatus.ERROR, "PlayerStateTimeout")
                recoverIfIdle()
            }
        }, 3_000L)
    }

    /** A lease freezes one transport/connection for the entire passage, including restoration. */
    fun newPassageSession(): SongPassageSession? {
        check(Looper.myLooper() == main.looper)
        if (state.value.status != SpotifyRemoteConnectionStatus.READY || !onDemand || remote?.isConnected != true ||
            sessions.isNotEmpty() || manualCommands.busy) return null
        return RemotePassageSession(generation, requireNotNull(remote)).also { sessions += it; publishLivePlayer() }
    }

    private inner class RemotePassageSession(private val epoch: Long, private val connected: SpotifyAppRemote) : SongPassageSession {
        private val native = AndroidSpotifyPassageSession(appContext)
        private var selected: SongPassageSnapshot? = null
        private var selectedAt = 0L
        private val metadata = mutableMapOf<String, Pair<String?, String?>>()
        private val admittedDurations = mutableMapOf<String, Long>()
        private var nativeSessionKey: Any? = null
        private var released = false
        private var pending: SpotifyPendingTrackLoad? = null
        private fun currentConnection() = !released && epoch == generation && remote === connected && connected.isConnected

        override fun expectTrack(request: SongPassageRequest) {
            canonicalSpotifyTrackUri(request.spotifyMediaId)?.let { uri ->
                // This is metadata previously observed for this canonical recording, not a
                // title-only guess. Keep SDK/native artist formatting from changing identity.
                metadata[uri] = request.trackTitle to request.artistName
                request.observedDurationMillis?.let { admittedDurations[uri] = it }
            }
        }

        override suspend fun prepareForPlayback() {
            val until = SystemClock.elapsedRealtime() + 3_000L
            refreshPlayer(force = true)
            while (currentConnection() && SystemClock.elapsedRealtime() < until) {
                if (player != null && SystemClock.elapsedRealtime() - playerReceivedAt <= 1_000L) return
                refreshPlayer()
                delay(100L)
            }
            check(false) { "Spotify playback state is unavailable." }
        }

        override fun snapshot(): SongPassageSnapshot? {
            // A disconnected SDK cannot authorize further play/seek/load. Its already-owned
            // audio may still be running, so expose only a verified native pause boundary.
            if (!currentConnection()) return nativeCleanupSnapshot()
            refreshPlayer()
            val current = player ?: return null
            val track = current.track ?: return null
            val uri = canonicalSpotifyTrackUri(track.uri) ?: return null
            val age = (SystemClock.elapsedRealtime() - playerReceivedAt).coerceAtLeast(0L)
            if (age > 5_000L) return null
            val nativeReport = try { native.snapshot() } catch (_: RuntimeException) { null }
            containEarlyNativeReport(nativeReport)
            val nativeState = nativeReport?.takeIf { it.mediaId == uri }
            if (nativeSessionKey == null && nativeState != null) nativeSessionKey = nativeState.sessionKey
            val stableMetadata = metadata.getOrPut(uri) { (nativeState?.title ?: track.name) to
                (nativeState?.artist ?: track.artists?.mapNotNull { it.name }?.joinToString(", ")?.takeIf { it.isNotBlank() }
                    ?: track.artist?.name) }
            val moving = !current.isPaused && current.playbackSpeed == 1f
            val duration = nativeState?.durationMillis?.takeIf { it > 0 } ?: track.duration
            admittedDurations.putIfAbsent(uri, duration)
            val awaitingPauseBarrier = current.isPaused && pending?.let {
                it.target == uri && (!it.loadAcknowledged || !it.pauseAcknowledged)
            } == true
            return SongPassageSnapshot(epoch, "com.spotify.music", uri,
                stableMetadata.first, stableMetadata.second,
                duration,
                if (current.playbackPosition < 0L) -1L else current.playbackPosition + if (moving) age else 0L,
                if (awaitingPauseBarrier) PassagePlayback.OTHER else if (current.isPaused) PassagePlayback.PAUSED
                else if (moving) PassagePlayback.PLAYING else PassagePlayback.OTHER,
                canPause = true, canPlay = onDemand, canSeek = current.playbackRestrictions?.canSeek == true,
                positionUpdateAgeMillis = age, canPrepareTrack = false, canPlayTrack = onDemand).also {
                selected = it; selectedAt = SystemClock.elapsedRealtime()
            }
        }

        private fun nativeCleanupSnapshot(): SongPassageSnapshot? {
            if (released || nativeSessionKey == null) return null
            val observed = try { native.snapshot() } catch (_: RuntimeException) { null } ?: return null
            val uri = canonicalSpotifyTrackUri(observed.mediaId) ?: return null
            val identity = metadata[uri] ?: return null
            val duration = admittedDurations[uri] ?: return null
            if (observed.sessionKey != nativeSessionKey ||
                !sameSpotifyRecordingDuration(duration, observed.durationMillis, uri)) return null
            return observed.copy(sessionKey = epoch, title = identity.first, artist = identity.second,
                canPlay = false, canSeek = false, canPrepareTrack = false, canPlayTrack = false).also {
                selected = it; selectedAt = SystemClock.elapsedRealtime()
            }
        }

        private fun pauseNativeCleanup(): Boolean {
            val expected = selected ?: return false
            val expectedAt = selectedAt
            val actual = nativeCleanupSnapshot() ?: return false
            if (!mayPauseNativeSpotifyCleanup(expected, actual, SystemClock.elapsedRealtime() - expectedAt)) return false
            native.pause()
            return true
        }

        private fun owned() {
            check(currentConnection())
            val expected = checkNotNull(selected)
            check(player?.track?.uri == expected.mediaId)
        }
        private fun command(action: () -> com.spotify.protocol.client.CallResult<com.spotify.protocol.types.Empty>) {
            owned()
            action().setResultCallback { onMain { if (currentConnection()) refreshPlayer(force = true) } }
                .setErrorCallback { onMain { if (currentConnection()) refreshPlayer(force = true) } }
        }
        override fun pause() {
            if (!currentConnection()) { pauseNativeCleanup(); return }
            val load = pending?.takeIf { player?.track?.uri == it.target }
            if (load == null) {
                command { connected.playerApi.pause() }
                return
            }
            owned()
            // An SDK event can contain the load before the controller's next poll.
            if (!load.pauseSent) pauseLoadingTrack(load)
        }

        private fun pauseLoadingTrack(load: SpotifyPendingTrackLoad) {
            load.pauseSent = true
            load.pauseAcknowledged = false
            load.pauseSentAfterLoadAcknowledgement = load.loadAcknowledged
            try {
                connected.playerApi.pause().setResultCallback { onMain {
                    if (currentConnection() && pending === load) {
                        load.pauseAcknowledged = true
                        player?.let(::observe)
                        refreshPlayer(force = true)
                    }
                } }.setErrorCallback { onMain { if (pending === load) load.pauseSent = false } }
            } catch (_: RuntimeException) {
                // A disconnect or rejected command on the subscription thread must not crash it.
                load.pauseSent = false
            }
        }
        override fun seekTo(positionMillis: Long) = command { connected.playerApi.seekTo(positionMillis) }
        override fun play() = command { connected.playerApi.resume() }
        override fun playFromTrackUri(uri: String): Boolean {
            owned()
            if (!onDemand || canonicalSpotifyTrackUri(uri) == null) return false
            val old = checkNotNull(selected)
            val load = SpotifyPendingTrackLoad(uri, old.mediaId, old.positionMillis, SystemClock.elapsedRealtime())
            pending = load
            connected.playerApi.play(uri).setResultCallback { onMain {
                if (currentConnection() && pending === load) {
                    load.loadAcknowledged = true
                    player?.let(::observe)
                    if (pending === load && !load.pauseSent && !load.cancelled) {
                        // The SDK can acknowledge play before delivering updated track metadata.
                        val observed = try { native.snapshot() } catch (_: RuntimeException) { null }
                        containEarlyNativeReport(observed)
                    }
                    refreshPlayer(force = true)
                }
            } }.setErrorCallback { onMain {
                if (currentConnection() && pending === load) {
                    load.loadAcknowledged = true
                    if (player?.track?.uri == load.previous && player?.isPaused == true) pending = null
                    else player?.let(::observe)
                }
            } }
            return true
        }
        override fun playFromTrackUriAtPosition(uri: String, positionMillis: Long): Boolean {
            owned()
            if (!onDemand || canonicalSpotifyTrackUri(uri) == null || positionMillis < 0L) return false
            val old = checkNotNull(selected)
            val load = SpotifyPendingTrackLoad(uri, old.mediaId, old.positionMillis,
                SystemClock.elapsedRealtime(), targetPosition = positionMillis, keepPlaying = true)
            pending = load
            connected.playerApi.play(uri).setResultCallback { onMain {
                if (currentConnection() && pending === load) {
                    load.loadAcknowledged = true
                    player?.let(::observe)
                    refreshPlayer(force = true)
                }
            } }.setErrorCallback { onMain {
                if (currentConnection() && pending === load) {
                    load.loadAcknowledged = true
                    player?.let(::observe)
                }
            } }
            // App Remote has no play-at-offset call. Dispatching both commands together avoids
            // the audible load-pause-play cycle; the controller confirms the resulting identity,
            // position and continuous playback before it owns the excerpt.
            connected.playerApi.seekTo(positionMillis).setResultCallback { onMain {
                if (currentConnection()) refreshPlayer(force = true)
            } }.setErrorCallback { onMain {
                if (currentConnection()) refreshPlayer(force = true)
            } }
            return true
        }
        override fun cancelPendingTrackLoad() {
            pending?.let { it.cancelled = true }
            if (currentConnection()) player?.let(::observe) else containDisconnectedLoad()
        }

        private fun containDisconnectedLoad() {
            val load = pending ?: return
            val actual = nativeCleanupSnapshot() ?: return
            if (load.pauseSent && actual.playback == PassagePlayback.PAUSED) load.pauseAcknowledged = true
            when (load.observe(actual.mediaId, actual.playback == PassagePlayback.PAUSED,
                actual.positionMillis, SystemClock.elapsedRealtime())) {
                SpotifyLoadAction.RELEASE -> pending = null
                SpotifyLoadAction.PAUSE_TARGET -> {
                    val sent = pauseNativeCleanup()
                    // The native command is only a request. Keep observing rather than claim
                    // SDK acknowledgement or restore success after the connection was lost.
                    load.pauseSent = sent
                    if (sent) load.pauseAcknowledged = false
                }
                SpotifyLoadAction.WAIT -> Unit
            }
        }
        private fun containEarlyNativeReport(report: SongPassageSnapshot?) {
            val load = pending ?: return
            val lastSdkState = player ?: return
            val duration = admittedDurations[load.target] ?: return
            if (load.shouldPauseFromNative(report, nativeSessionKey, duration, lastSdkState.track?.uri,
                    lastSdkState.isPaused, lastSdkState.playbackPosition, SystemClock.elapsedRealtime())) {
                // Only the evidence is native. All commands stay on our live, leased SDK connection.
                pauseLoadingTrack(load)
            }
        }

        fun observe(next: PlayerState) {
            val load = pending ?: return
            if (!currentConnection()) { pending = null; return }
            val track = next.track
            val duration = admittedDurations[load.target]
            val verified = track != null && track.uri == load.target && duration != null &&
                sameSpotifyRecordingDuration(duration, track.duration, track.uri) && next.playbackSpeed == 1f
            when (load.observe(track?.uri, next.isPaused, next.playbackPosition, SystemClock.elapsedRealtime(), verified)) {
                SpotifyLoadAction.RELEASE -> pending = null
                SpotifyLoadAction.PAUSE_TARGET -> pauseLoadingTrack(load)
                SpotifyLoadAction.WAIT -> Unit
            }
        }
        override suspend fun release() = withContext(NonCancellable) {
            if (released) return@withContext
            pending?.let { it.cancelled = true }
            val until = SystemClock.elapsedRealtime() + 10_000L
            while (pending != null && SystemClock.elapsedRealtime() < until) {
                if (currentConnection()) { player?.let(::observe); refreshPlayer(force = true) }
                else containDisconnectedLoad()
                delay(100L)
            }
            pending = null
            released = true
            sessions -= this@RemotePassageSession
            publishLivePlayer()
            disconnectIfIdle()
            recoverIfIdle()
        }
    }

    companion object {
        @Volatile private var instance: SpotifyAppRemoteConnection? = null
        fun get(context: Context): SpotifyAppRemoteConnection = instance ?: synchronized(this) {
            instance ?: SpotifyAppRemoteConnection(context).also { instance = it }
        }
    }
}

/** The official SDK remains the production connector; isolated tests supply only its interface. */
private object SpotifySdkConnector : Connector {
    override fun connect(context: Context, params: ConnectionParams, listener: Connector.ConnectionListener) {
        SpotifyAppRemote.setDebugMode(false)
        SpotifyAppRemote.connect(context, params, listener)
    }

    override fun disconnect(remote: SpotifyAppRemote) = SpotifyAppRemote.disconnect(remote)
}

internal enum class SpotifyLoadAction { WAIT, PAUSE_TARGET, RELEASE }

/** Spotify's OAuth error code, bounded to a safe diagnostic word. It never contains a code or token. */
internal fun spotifyAuthorizationErrorCategory(error: String?): String {
    val cleaned = error?.replace(Regex("[^A-Za-z0-9]+"), "_")?.trim('_')?.take(60).orEmpty()
    return if (cleaned.isEmpty()) "AuthorizationError" else "AuthorizationError_$cleaned"
}

internal fun spotifyRemoteFailureCategory(failure: Throwable): String = failure.javaClass.simpleName
    .takeIf { it.matches(Regex("[A-Za-z][A-Za-z0-9_]{0,79}")) } ?: "UnknownFailure"

/** Native access after SDK loss is containment only, never authority to continue or restore playback. */
internal fun mayPauseNativeSpotifyCleanup(expected: SongPassageSnapshot, actual: SongPassageSnapshot,
    elapsedMillis: Long): Boolean = expected.sessionKey == actual.sessionKey &&
    expected.sourcePackage == "com.spotify.music" && actual.sourcePackage == "com.spotify.music" &&
    canonicalSpotifyTrackUri(expected.mediaId) != null && expected.mediaId == actual.mediaId &&
    expected.title == actual.title && expected.artist == actual.artist &&
    sameSpotifyRecordingDuration(expected.durationMillis, actual.durationMillis, expected.mediaId) &&
    expected.playback == PassagePlayback.PLAYING && actual.playback == PassagePlayback.PLAYING &&
    expected.positionMillis in 0..expected.durationMillis && actual.positionMillis in 0..actual.durationMillis &&
    elapsedMillis in 0..3_000L && abs(actual.positionMillis - expected.positionMillis - elapsedMillis) <= 1_500L

/** No SDK/Android dependency: late-load containment must yield to any observed user intervention. */
internal class SpotifyPendingTrackLoad(val target: String, val previous: String?, val previousPosition: Long,
    val started: Long, val targetPosition: Long = 0L, val keepPlaying: Boolean = false) {
    var cancelled = false
    var pauseSent = false
    var pauseAcknowledged = false
    var loadAcknowledged = false
    var pauseSentAfterLoadAcknowledgement = false

    /** A fresh Android observation may arrive first, while the SDK still shows the original paused song. */
    fun shouldPauseFromNative(report: SongPassageSnapshot?, sessionKey: Any?, expectedDuration: Long,
        sdkUri: String?, sdkPaused: Boolean, sdkPosition: Long, now: Long): Boolean {
        if (cancelled && !keepPlaying || keepPlaying && !cancelled || pauseSent ||
            report == null || sessionKey == null || sdkUri != previous ||
            !sdkPaused || abs(sdkPosition - previousPosition) > 1_500L) return false
        val age = report.positionUpdateAgeMillis ?: return false
        return report.sessionKey == sessionKey && report.sourcePackage == "com.spotify.music" &&
            report.mediaId == target && report.playback == PassagePlayback.PLAYING &&
            sameSpotifyRecordingDuration(expectedDuration, report.durationMillis, target) &&
            age in 0..(now - started).coerceAtLeast(0L) &&
            observe(target, false, report.positionMillis, now, verifiedEntrance = true) == SpotifyLoadAction.PAUSE_TARGET
    }

    fun observe(uri: String?, paused: Boolean, position: Long, now: Long,
        verifiedEntrance: Boolean = false): SpotifyLoadAction {
        if (uri == target) {
            val elapsed = (now - started).coerceAtLeast(0L)
            val nearTarget = abs(position - targetPosition - elapsed) <= 1_500L ||
                abs(position - targetPosition) <= 1_500L
            val ownedEntrance = nearTarget || position in 0..(elapsed + 1_500L)
            if (keepPlaying) {
                if (!cancelled) {
                    if (paused) return SpotifyLoadAction.RELEASE
                    return if (verifiedEntrance && nearTarget) SpotifyLoadAction.RELEASE else SpotifyLoadAction.WAIT
                }
                if (paused && pauseAcknowledged) return SpotifyLoadAction.RELEASE
                return if (!paused && ownedEntrance && (!pauseSent || pauseAcknowledged))
                    SpotifyLoadAction.PAUSE_TARGET else SpotifyLoadAction.RELEASE
            }
            if (paused && loadAcknowledged && pauseAcknowledged) return SpotifyLoadAction.RELEASE
            if (!cancelled) {
                val nearStart = position in 0..(elapsed + 1_500L)
                // Contain the very first verified PLAYING report, without waiting for a polling tick.
                // If play completed after that first pause, allow one pause against the completed load.
                val needsPause = !pauseSent || loadAcknowledged && pauseAcknowledged && !pauseSentAfterLoadAcknowledgement
                return if (verifiedEntrance && nearStart && !paused && needsPause) SpotifyLoadAction.PAUSE_TARGET
                    else SpotifyLoadAction.WAIT
            }
            if (position >= 0L && position > (now - started).coerceAtLeast(0L) + 1_500L) return SpotifyLoadAction.RELEASE
            // A delayed play may follow an earlier acknowledged pause. Re-contain that
            // exact owned entrance once, then wait for the new pause acknowledgement.
            return if (!pauseSent || pauseAcknowledged && !paused) SpotifyLoadAction.PAUSE_TARGET else SpotifyLoadAction.WAIT
        }
        return if (uri == previous && paused && abs(position - previousPosition) <= 1_500L) SpotifyLoadAction.WAIT
        else SpotifyLoadAction.RELEASE
    }
}
