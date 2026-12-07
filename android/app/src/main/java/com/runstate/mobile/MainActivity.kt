package com.runstate.mobile

import android.Manifest
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.runstate.mobile.reflection.RunReflectionCoordinator
import com.runstate.mobile.reflection.RunReflectionState
import com.runstate.mobile.reflection.ReflectionVoicePreparation
import com.runstate.mobile.reflection.COUNTDOWN_VOICE_LINES
import com.runstate.mobile.reflection.COUNTDOWN_INTRO_TEXT
import com.runstate.mobile.reflection.COUNTDOWN_FINISH_TEXT
import com.runstate.mobile.reflection.ENERGY_QUESTION_TEXT
import com.runstate.mobile.reflection.RUN_VOICE_PREPARED_LINES
import com.runstate.mobile.reflection.ReflectionTier
import com.runstate.mobile.reflection.countdownCueText
import com.runstate.mobile.reflection.PreparedCountdownVoice
import com.runstate.mobile.data.local.ReflectionBranch
import com.runstate.mobile.data.local.PreRunEnergy
import com.runstate.mobile.data.local.PostRunEffort
import com.runstate.mobile.data.local.RunEntity
import com.runstate.mobile.data.local.RunIntention
import com.runstate.mobile.data.local.RunCompany
import com.runstate.mobile.run.RunGoal
import com.runstate.mobile.data.local.effortScaleForEditing
import com.runstate.mobile.data.local.RunTrackingMode
import com.runstate.mobile.data.local.RunStateDatabase
import com.runstate.mobile.data.local.ShoePairEntity
import com.runstate.mobile.data.local.ShoeWithMileage
import com.runstate.mobile.data.local.ShoeArchiveUndo
import com.runstate.mobile.run.RunActionKind
import com.runstate.mobile.run.RunAdmission
import com.runstate.mobile.run.RunSessionCoordinator
import com.runstate.mobile.run.RunCountdownOwner
import com.runstate.mobile.location.RunTrackingService
import com.runstate.mobile.location.RunTrackingServiceState
import com.runstate.mobile.location.GpsSignalStatus
import com.runstate.mobile.location.GpsMapEvidence
import com.runstate.mobile.location.rememberForegroundGpsPreview
import com.runstate.mobile.location.ForegroundGpsPreviewStatus
import com.runstate.mobile.location.ForegroundGpsPreviewSource
import com.runstate.mobile.music.RunMusicNotificationListener
import com.runstate.mobile.music.SpotifyAppRemoteConnection
import com.runstate.mobile.music.SpotifyRemoteConnectionStatus
import com.runstate.mobile.ui.RunMetricsDisplay
import com.runstate.mobile.ui.RunMetricsTicker
import com.runstate.mobile.ui.RunCompleteReflectionDisplay
import com.runstate.mobile.ui.AndroidReflectionSpeaker
import com.runstate.mobile.ui.AndroidMusicReflectionDemoAudio
import com.runstate.mobile.ui.MusicReflectionDemoAudio
import com.runstate.mobile.ui.MusicReflectionDemoScreen
import com.runstate.mobile.ui.ReflectionSpeaker
import com.runstate.mobile.ui.completionAudioSessionFor
import com.runstate.mobile.ui.CompletionAudioSession
import com.runstate.mobile.ui.RunHistoryItem
import com.runstate.mobile.ui.GpsRoutePreviewData
import com.runstate.mobile.ui.RunHistoryScreen
import com.runstate.mobile.ui.RunActivityRecapScreen
import com.runstate.mobile.ui.HistoryRouteDisplay
import com.runstate.mobile.ui.HistorySplitDisplay
import com.runstate.mobile.ui.RunStateScreen
import com.runstate.mobile.ui.StartNavigationBackground
import com.runstate.mobile.ui.OpeningScreen
import com.runstate.mobile.ui.OpeningRecoveryBackdrop
import com.runstate.mobile.ui.ShoeSelectionSheet
import com.runstate.mobile.ui.ShoePairDisplay
import com.runstate.mobile.ui.ShortRunDecisionDialog
import com.runstate.mobile.ui.RunSettingsDialog
import com.runstate.mobile.settings.RunPreferences
import com.runstate.mobile.settings.StartBackground
import com.runstate.mobile.ui.ReflectionConnectionDialog
import com.runstate.mobile.ui.RunUiModel
import com.runstate.mobile.ui.RunUiState
import com.runstate.mobile.ui.rememberLifecycleCountdown
import com.runstate.mobile.ui.runMetricsDisplayFor
import com.runstate.mobile.ui.historyItemFor
import com.runstate.mobile.ui.weatherSummaryFor
import com.runstate.mobile.ui.completionDateLabelFor
import com.runstate.mobile.ui.savedRunReceiptFor
import com.runstate.mobile.ui.recordedRouteDetailsFor
import com.runstate.mobile.ui.historySplitsFor
import com.runstate.mobile.ui.runUiModelFor
import com.runstate.mobile.ui.theme.RunStateTheme
import com.runstate.mobile.trails.RecordedRouteAnalyzer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

/**
 * The app's one screen, wired to the process-scoped coordinator.
 *
 * The coordinator is taken from [RunStateApplication] rather than built here. An Activity
 * is recreated on every rotation and can exist more than once, so a coordinator owned by
 * one would be a new gate each time — and a second gate guards nothing. Taking the
 * process-scoped one is what makes a run survive rotation: the Activity's memory is
 * thrown away, the coordinator's is not.
 */
private fun preciseGpsLocationReady(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED &&
        context.getSystemService(LocationManager::class.java)
            ?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true

class MainActivity : ComponentActivity() {
    // A launcher tap is an entrance; returning from Spotify or permission UI is not.
    // Retain the serial on recreation so a rotation cannot create another entrance.
    private var openingRequestId by mutableIntStateOf(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            openingRequestId++
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("runstate.openingRequestId", openingRequestId)
        super.onSaveInstanceState(outState)
    }

    // Spotify's approval screen returns here. The approval is then used to connect App Remote;
    // no Spotify code or token is kept.
    private val spotifyAuthorization = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result -> SpotifyAppRemoteConnection.get(this).onAuthorizationResult(result.resultCode, result.data) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            // Reveal the first Compose frame immediately instead of fading the system splash over it.
            splashScreen.setOnExitAnimationListener { it.remove() }
        }

        enableEdgeToEdge()

        // The existing process-scoped instance. Nothing new is constructed, and no second
        // database is opened.
        val runStateApplication = application as RunStateApplication
        openingRequestId = savedInstanceState?.getInt("runstate.openingRequestId")
            ?: if (intent?.action == Intent.ACTION_MAIN &&
                intent?.hasCategory(Intent.CATEGORY_LAUNCHER) == true) 1 else 0
        val coordinator = runStateApplication.runSessionCoordinator
        val database = runStateApplication.database
        runStateApplication.initializeReflectionConnection()
        runStateApplication.initializeRunPreferences()
        runStateApplication.initializeRunSplits()
        val spotifyConnection = SpotifyAppRemoteConnection.get(this)

        setContent {
            RunStateTheme {
                val connection by runStateApplication.reflectionConnection.collectAsState()
                val connectionSaving by runStateApplication.reflectionConnectionSaving.collectAsState()
                val runPreferences by runStateApplication.runPreferences.collectAsState()
                val preferencesSaving by runStateApplication.runPreferencesSaving.collectAsState()
                val preferencesError by runStateApplication.runPreferencesError.collectAsState()
                val reflectionCoordinator = runStateApplication.runReflectionCoordinator
                val spotify by spotifyConnection.state.collectAsState()
                val spotifyPlayer by spotifyConnection.livePlayer.collectAsState()
                var runSurfaceDay by remember { mutableStateOf<Boolean?>(null) }
                var startNavigationVisible by remember { mutableStateOf(false) }
                val ordinaryDark = androidx.compose.foundation.isSystemInDarkTheme()
                val navigationBottom = WindowInsets.navigationBars.getBottom(LocalDensity.current).toFloat()
                val ordinaryNavigationContrast = remember {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced else false
                }
                @Suppress("DEPRECATION")
                val ordinaryNavigationColor = remember {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) window.navigationBarColor else 0
                }
                SideEffect {
                    androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = runSurfaceDay ?: !ordinaryDark
                        isAppearanceLightNavigationBars = if (startNavigationVisible) true else runSurfaceDay ?: !ordinaryDark
                    }
                    // Start supplies an opaque, light background beneath the system buttons.
                    // Remove Android's extra tint there; restore normal protection on other screens.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        window.isNavigationBarContrastEnforced = if (startNavigationVisible) false else ordinaryNavigationContrast
                    } else {
                        @Suppress("DEPRECATION")
                        window.navigationBarColor = if (startNavigationVisible) android.graphics.Color.TRANSPARENT else ordinaryNavigationColor
                    }
                }
                // Only an explicit Connect Spotify action may open account authorization.
                // Foreground reconnection uses the grant already remembered by that action.
                DisposableEffect(spotifyConnection, lifecycle) {
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_START -> spotifyConnection.onForeground()
                            Lifecycle.Event.ON_STOP -> spotifyConnection.onBackground()
                            else -> Unit
                        }
                    }
                    lifecycle.addObserver(observer)
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
                        spotifyConnection.onForeground()
                    onDispose {
                        lifecycle.removeObserver(observer)
                        spotifyConnection.onBackground()
                    }
                }
                Scaffold(modifier = Modifier.fillMaxSize().drawWithContent {
                    drawContent()
                    // Paint only the reserved system-button area; controls retain their safe padding.
                    if (startNavigationVisible && navigationBottom > 0f) {
                        drawRect(StartNavigationBackground,
                            topLeft = Offset(0f, size.height - navigationBottom),
                            size = Size(size.width, navigationBottom))
                    }
                }, containerColor = when (runSurfaceDay) {
                    true -> androidx.compose.ui.graphics.Color(0xFFF5FCFF)
                    false -> androidx.compose.ui.graphics.Color(0xFF101113)
                    null -> androidx.compose.material3.MaterialTheme.colorScheme.background
                }) { innerPadding ->
                    RunJourneyRoot(
                        onRunSurfaceChanged = { runSurfaceDay = it },
                        onStartNavigationVisible = { startNavigationVisible = it },
                        coordinator = coordinator,
                        reflectionCoordinator = reflectionCoordinator,
                        database = database,
                        trackingFlow = runStateApplication.trackingServiceState,
                        reflectionConnection = connection,
                        reflectionConnectionSaving = connectionSaving,
                        onSaveReflectionConnection = runStateApplication::saveReflectionConnection,
                        onClearReflectionConnection = { runStateApplication.clearReflectionConnection() },
                        runPreferences = runPreferences,
                        runPreferencesSaving = preferencesSaving,
                        runPreferencesError = preferencesError,
                        onSaveRunPreferences = runStateApplication::saveRunPreferences,
                        onRetryRunPreferences = runStateApplication::initializeRunPreferences,
                        runSettingsSessionId = runStateApplication.runSettingsSessionId,
                        nativeMapsEnabled = true,
                        onRetrySplits = runStateApplication::retryRunSplits,
                        countdownSpeakerFactory = { AndroidReflectionSpeaker(it) },
                        preparedCountdownVoice = runStateApplication.preparedCountdownVoice,
                        runCountdown = runStateApplication.runCountdown,
                        spotifyConnectionLabel = when {
                            !spotify.configured -> "Spotify setup not finished"
                            spotify.status == SpotifyRemoteConnectionStatus.CONNECTING -> "Connecting to Spotify…"
                            spotify.status == SpotifyRemoteConnectionStatus.READY && spotify.canPlayOnDemand -> "Spotify connected"
                            spotify.status == SpotifyRemoteConnectionStatus.READY -> "Spotify Premium needed for selected songs"
                            spotify.status == SpotifyRemoteConnectionStatus.NEEDS_AUTH -> when (spotify.failureCategory) {
                                "AuthenticationFailedException" -> "Spotify could not verify RunState's connection setup."
                                "UserNotAuthorizedException" -> "Spotify authorization wasn't completed."
                                "AuthorizationCancelled" -> "Spotify approval was cancelled. Connect again when ready."
                                null -> "Connect Spotify for automatic snippets"
                                else -> "Spotify authorization wasn't completed. Try connecting again."
                            }
                            spotify.status == SpotifyRemoteConnectionStatus.ERROR -> when (spotify.failureCategory) {
                                "NotLoggedInException" -> "Sign in to Spotify, then return to RunState."
                                else -> "Spotify connection unavailable. Try connecting again."
                            }
                            else -> "Spotify not connected"
                        },
                        spotifyConnectEnabled = spotify.configured &&
                            spotify.status != SpotifyRemoteConnectionStatus.CONNECTING &&
                            spotify.status != SpotifyRemoteConnectionStatus.READY,
                        spotifyDisconnectEnabled = spotifyConnection.hasRememberedAuthorization ||
                            spotify.status == SpotifyRemoteConnectionStatus.READY ||
                            spotify.status == SpotifyRemoteConnectionStatus.CONNECTING,
                        onConnectSpotify = {
                            spotifyConnection.connectFromUserAction(this@MainActivity)?.let { intent ->
                                try { spotifyAuthorization.launch(intent) }
                                catch (_: ActivityNotFoundException) {
                                    spotifyConnection.onAuthorizationResult(RESULT_CANCELED, null)
                                }
                            }
                        },
                        onDisconnectSpotify = spotifyConnection::disconnect,
                        onOpenMusicPlayer = spotifyConnection::connectSilently,
                        musicPlayer = spotifyPlayer,
                        onPreviousTrack = spotifyConnection::previous,
                        onNextTrack = spotifyConnection::next,
                        onToggleMusicPlayback = spotifyConnection::togglePlayback,

                        // The service owns the accepted GPS countdown across app switching.
                        lifecycle = lifecycle,
                        openingRequestId = openingRequestId,
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
    }
}

/**
 * Asks the coordinator what is true, and hands the answer to a screen that only draws.
 *
 * This is the stateful half of the split. It owns the coroutine work and the presentation
 * state; [RunStateScreen] owns neither and decides nothing. What it deliberately does not
 * own is the truth about the run — every answer below comes from the coordinator — nor any
 * durable write: starts and lifecycle actions run in the application scope, and this only
 * waits for them.
 *
 * ## Why nothing is saved across recreation
 *
 * The [RunUiModel] is never saved with `rememberSaveable`. Saving that model would keep
 * a copy of a decision the coordinator made earlier, restored without asking whether it is
 * still true. On recreation this starts at [RunUiState.Initializing] and asks again. That
 * costs nothing, because [RunSessionCoordinator.initialize] returns immediately after a
 * completed attempt without touching Room.
 *
 * ## Waiting without owning
 *
 * Every durable request follows one shape: ask, refresh at once so the busy state is
 * visible, await the returned work, then refresh again. The await belongs to this
 * composition and is cancelled with it; the work does not and is not. If this composition
 * arrives while work is already underway — a rotation mid-save — it waits for that work
 * through [RunSessionCoordinator.awaitReservedWork] rather than asking for it again.
 */
@Composable
internal fun RunJourneyRoot(
    coordinator: RunSessionCoordinator,
    reflectionCoordinator: RunReflectionCoordinator?,
    database: RunStateDatabase,
    trackingFlow: StateFlow<RunTrackingServiceState>,
    lifecycle: Lifecycle,
    modifier: Modifier = Modifier,
    completionSpeakerFactory: (Context) -> ReflectionSpeaker = { AndroidReflectionSpeaker(it) },
    reflectionConnection: ReflectionConnectionState = ReflectionConnectionState.Loading,
    reflectionConnectionSaving: Boolean = false,
    onSaveReflectionConnection: suspend (String, String) -> Unit = { _, _ -> },
    onClearReflectionConnection: suspend () -> Unit = {},
    runPreferences: RunPreferences? = RunPreferences(musicSetupComplete = true),
    runPreferencesSaving: Boolean = false,
    runPreferencesError: String? = null,
    onSaveRunPreferences: suspend (RunPreferences) -> Unit = {},
    onRetryRunPreferences: () -> Unit = {},
    runSettingsSessionId: String = "isolated-preview",
    musicAccessProvider: (Context) -> Boolean = ::hasMusicAccess,
    nativeMapsEnabled: Boolean = false,
    onRetrySplits: suspend (String) -> Unit = {},
    gpsPreviewSourceOverride: ForegroundGpsPreviewSource? = null,
    gpsLocationReady: (Context) -> Boolean = ::preciseGpsLocationReady,
    startGpsRun: (Context, PreRunEnergy?, Boolean, Boolean, Boolean,
        RunIntention?, String?, Long?, RunGoal?, RunCompany?) -> Unit = RunTrackingService::startNew,
    countdownSpeakerFactory: ((Context) -> ReflectionSpeaker)? = null,
    preparedCountdownVoice: PreparedCountdownVoice<ReflectionSpeaker>? = null,
    spotifyConnectionLabel: String? = null,
    spotifyConnectEnabled: Boolean = false,
    spotifyDisconnectEnabled: Boolean = false,
    onConnectSpotify: () -> Unit = {},
    onDisconnectSpotify: () -> Unit = {},
    onOpenMusicPlayer: () -> Unit = {},
    musicPlayer: com.runstate.mobile.music.SpotifyLivePlayerState = com.runstate.mobile.music.SpotifyLivePlayerState(),
    onPreviousTrack: () -> Unit = {},
    onNextTrack: () -> Unit = {},
    onToggleMusicPlayback: () -> Unit = {},
    openingRequestId: Int = 0,
    runCountdown: RunCountdownOwner? = null,
    dispatchGpsCountdown: (Context, Long, PreRunEnergy?, Boolean, Boolean, Boolean,
        RunIntention?, String?, Long?, RunGoal?, RunCompany?) -> Unit = RunTrackingService::startCountdown,
    onRunSurfaceChanged: (Boolean?) -> Unit = {},
    onStartNavigationVisible: (Boolean) -> Unit = {},
    musicReflectionDemoAudioFactory: (Context) -> MusicReflectionDemoAudio = { AndroidMusicReflectionDemoAudio(it) },
    ownerToolsEnabled: Boolean = BuildConfig.OWNER_TOOLS_ENABLED
) {
    // A preview/test may turn tools off, but no caller can enable them in a public build.
    val ownerToolsAvailable = BuildConfig.OWNER_TOOLS_ENABLED && ownerToolsEnabled
    val recordedRouteLoader = rememberRecordedRouteLoader(database, ownerToolsAvailable)

    val hostedAccess = (reflectionConnection as? ReflectionConnectionState.Hosted)?.access
    val accessInfo = hostedAccess?.state?.collectAsState()?.value
    val cloudEnabled = runPreferences?.cloudReflectionsEnabled == true
    val localReflections = reflectionConnection == ReflectionConnectionState.Local
    val reflectionRequestsAvailable = cloudEnabled && (localReflections || accessInfo?.allowsNewRun == true)
    // A run may already own the final slot through song preparation even when remaining reads zero.
    val canFinishReflection = reflectionRequestsAvailable || (cloudEnabled && accessInfo?.active == true)
    // A runner can Start before a sleeping server answers. Keep their existing sharing choice
    // for the local snapshot. The service still checks access before sending a song or run.
    val canKeepMusicSharingChoice = reflectionRequestsAvailable ||
        (cloudEnabled && hostedAccess != null && accessInfo == null)
    var accessChecked by remember(hostedAccess, cloudEnabled) { mutableStateOf(false) }

    // The last answer the coordinator gave, and nothing more. `remember` rather than
    // `rememberSaveable` for the reason above.
    var model by remember { mutableStateOf(RunUiModel(RunUiState.Initializing)) }
    // A separate, foreground-only presentation. Recreation returns to the real journey;
    // it never restores permission to restart demo music or save demonstration metrics.
    var musicReflectionDemoRequested by remember { mutableStateOf(false) }
    val musicReflectionDemoVisible = ownerToolsAvailable && musicReflectionDemoRequested
    // Appearance is presentation state, not a second run owner. Hold Auto through a session,
    // including recreation, and resolve it again only for a new countdown.
    var latchedRunDay by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val inRunSurface = model.state in setOf(RunUiState.Countdown, RunUiState.StartingRun,
        RunUiState.ActiveRunning, RunUiState.ActivePaused)
    val resolvedRunDay = latchedRunDay ?: (runPreferences?.appearance
        ?: com.runstate.mobile.settings.RunAppearance.NIGHT).isDay(java.time.LocalTime.now().hour)
    LaunchedEffect(model.state, resolvedRunDay, runPreferences?.appearance, musicReflectionDemoVisible) {
        if (inRunSurface && latchedRunDay == null && runPreferences != null) latchedRunDay = resolvedRunDay
        if (model.state == RunUiState.ReadyToStart || model.state == RunUiState.Saved) latchedRunDay = null
        if (!musicReflectionDemoVisible) onRunSurfaceChanged(if (inRunSurface) resolvedRunDay else null)
    }
    var openingPending by rememberSaveable(openingRequestId) { mutableStateOf(openingRequestId > 0) }
    // Recovery always runs first. Returning to any live/pending run or recovery error
    // bypasses the entrance permanently for this launch, even after a later retry.
    LaunchedEffect(model.state, openingRequestId) {
        if (model.state != RunUiState.Initializing && model.state != RunUiState.ReadyToStart) {
            openingPending = false
        }
    }

    // A formatted answer, not a timer or a run owner. Rotation discards it and asks the
    // process coordinator again, just as it does for the journey model.
    var metrics by remember { mutableStateOf<RunMetricsDisplay?>(null) }

    // Kept only in this stateful adapter. The stateless screen never receives a run UUID.
    var completedRunId by remember { mutableStateOf<String?>(null) }
    var activeRunId by remember { mutableStateOf<String?>(null) }
    var activeTrackingMode by remember { mutableStateOf<RunTrackingMode?>(null) }
    var mapRunId by rememberSaveable { mutableStateOf<String?>(null) }
    var mapEvidence by remember { mutableStateOf<GpsMapEvidence?>(null) }

    // Navigation survives rotation; every saved value still comes from Room.
    var historyVisible by rememberSaveable { mutableStateOf(false) }
    var historyRecordingSources by rememberSaveable { mutableStateOf(false) }
    var recapRunId by rememberSaveable { mutableStateOf<String?>(null) }
    var recapItem by remember { mutableStateOf<RunHistoryItem?>(null) }
    var recapLoadError by remember { mutableStateOf<String?>(null) }
    var recapRoute by remember { mutableStateOf<HistoryRouteDisplay?>(null) }
    var recapSplits by remember { mutableStateOf<HistorySplitDisplay?>(null) }
    var recapReload by remember { mutableStateOf(0) }
    var activitySaving by remember { mutableStateOf(false) }
    var activitySaveError by remember { mutableStateOf<String?>(null) }
    var noteSavingRunId by remember { mutableStateOf<String?>(null) }
    var noteError by remember { mutableStateOf<Pair<String, String>?>(null) }
    var energyAnsweredRunId by rememberSaveable { mutableStateOf<String?>(null) }
    var startNowRequested by remember { mutableStateOf(false) }
    var shortRunDecisionId by rememberSaveable { mutableStateOf<String?>(null) }
    var shortRunDecisionError by rememberSaveable { mutableStateOf<String?>(null) }
    // Only a completion performed in this UI (or its explicit retry) earns arrival speech.
    // Reopening an older Saved run never speaks merely because Room restored READY text.
    var completionSpeechEligibleRunId by rememberSaveable { mutableStateOf<String?>(null) }
    var completionSpeechSpokenRunId by rememberSaveable { mutableStateOf<String?>(null) }
    var completionAudioActive by remember { mutableStateOf(false) }
    var completionAudioAttempt by remember { mutableStateOf(0) }
    var completionPresentationHeldRunId by remember { mutableStateOf<String?>(null) }
    var stopCompletionAudio by remember { mutableStateOf<(() -> Unit)?>(null) }
    var completionReceiptRunId by rememberSaveable { mutableStateOf<String?>(null) }
    var completionReceiptText by rememberSaveable { mutableStateOf<String?>(null) }
    var completionReceiptStartedRunId by rememberSaveable { mutableStateOf<String?>(null) }
    var completionReceiptFinishedRunId by rememberSaveable { mutableStateOf<String?>(null) }
    // Retain the sheet's run ID so disposal can release its reflection hold even after
    // navigation has changed completedRunId to null or a different run.
    var effortSheetRunId by remember { mutableStateOf<String?>(null) }
    var effortSavingRunId by remember { mutableStateOf<String?>(null) }
    var effortError by remember { mutableStateOf<Pair<String, String>?>(null) }
    var energySavingRunId by remember { mutableStateOf<String?>(null) }
    var energyError by remember { mutableStateOf<Pair<String, String>?>(null) }
    var companySavingRunId by remember { mutableStateOf<String?>(null) }
    var companyError by remember { mutableStateOf<Pair<String, String>?>(null) }
    // This is still a draft choice until the official start writes it on the run row.
    var preRunEnergy by rememberSaveable { mutableStateOf<PreRunEnergy?>(null) }
    var preRunEnergyRecordedAt by rememberSaveable { mutableStateOf<Long?>(null) }
    var runIntention by rememberSaveable {
        mutableStateOf<RunIntention?>(null)
    }
    var routeLabel by rememberSaveable { mutableStateOf<String?>(null) }
    var runCompany by rememberSaveable { mutableStateOf<RunCompany?>(null) }
    var goalDistanceMeters by rememberSaveable { mutableStateOf<Double?>(null) }
    var goalActiveMillis by rememberSaveable { mutableStateOf<Long?>(null) }
    val runGoal: RunGoal? = when {
        goalActiveMillis == null && goalDistanceMeters?.let { it.isFinite() && it > 0.0 } == true ->
            RunGoal.Distance(requireNotNull(goalDistanceMeters))
        goalDistanceMeters == null && goalActiveMillis?.let { it > 0L } == true ->
            RunGoal.Time(requireNotNull(goalActiveMillis))
        else -> null
    }
    fun changeRunGoal(goal: RunGoal?) {
        goalDistanceMeters = (goal as? RunGoal.Distance)?.meters
        goalActiveMillis = (goal as? RunGoal.Time)?.activeMillis
    }
    // Public Goal navigation must not silently apply an unseen former Plan draft. Owner builds
    // expose this state through RunStyle context, so configuration restoration remains honest.
    LaunchedEffect(ownerToolsAvailable) {
        if (!ownerToolsAvailable) { runIntention = null; routeLabel = null }
    }
    // GPS is the normal path. An explicit Sample demo is a temporary draft, never a saved default.
    val gpsModeSaver = remember(runSettingsSessionId, ownerToolsAvailable) {
        Saver<Boolean, Any>(
            save = { listOf(runSettingsSessionId, it) },
            restore = { raw ->
                val draft = raw as? List<*>
                if (ownerToolsAvailable && draft?.getOrNull(0) == runSettingsSessionId)
                    draft.getOrNull(1) as? Boolean ?: true
                else true
            }
        )
    }
    var gpsDraftSelected by rememberSaveable(runSettingsSessionId, stateSaver = gpsModeSaver) {
        mutableStateOf(true)
    }
    // Enforce at every read too: stale restored drafts cannot dispatch a Sample start or retry.
    val gpsSelected = !ownerToolsAvailable || gpsDraftSelected
    var gpsMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingGpsResumeId by rememberSaveable { mutableStateOf<String?>(null) }
    // An unsaved, foreground-only intention. Recreation must never restore permission to start.
    var gpsStartRequested by remember { mutableStateOf(false) }
    // This remembers only an already dispatched service handoff across Activity recreation.
    // It cannot authorize a new start, and a different application process discards it.
    val gpsDispatchSaver = remember(runSettingsSessionId) {
        Saver<Boolean, Any>(save = { listOf(runSettingsSessionId, it) }, restore = { raw ->
            val saved = raw as? List<*>
            if (saved?.getOrNull(0) == runSettingsSessionId) saved.getOrNull(1) as? Boolean ?: false
            else false
        })
    }
    var gpsStartDispatched by rememberSaveable(runSettingsSessionId, stateSaver = gpsDispatchSaver) {
        mutableStateOf(false)
    }
    var gpsStartAttempt by remember { mutableStateOf(0L) }
    var gpsPreviewRestart by remember { mutableStateOf(0L) }
    val musicSelected = runPreferences?.observeMusic == true
    val musicReflectionSharingSelected = runPreferences?.shareMusicInReflection == true
    var runSettingsVisible by rememberSaveable { mutableStateOf(false) }
    var shoesVisible by rememberSaveable { mutableStateOf(false) }
    var shoeRows by remember(database) { mutableStateOf<List<ShoeWithMileage>>(emptyList()) }
    var selectedShoeId by remember(database) { mutableStateOf<String?>(null) }
    var shoeLoading by remember(database) { mutableStateOf(true) }
    var shoeLoadError by remember(database) { mutableStateOf<String?>(null) }
    var shoeWriteError by remember { mutableStateOf<String?>(null) }
    var shoeWritePending by remember { mutableStateOf(false) }
    var shoeReload by remember { mutableIntStateOf(0) }
    var pendingShoeAddId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingShoeAddKey by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingShoeAddCreatedAt by rememberSaveable { mutableStateOf(0L) }
    var archivedShoeId by rememberSaveable { mutableStateOf<String?>(null) }
    var archivedShoeWasSelected by rememberSaveable { mutableStateOf(false) }
    var archivedShoeSelectionRevision by rememberSaveable { mutableStateOf(0L) }
    var archivedShoeLabel by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(database, shoeReload) {
        shoeLoading = true
        shoeLoadError = null
        try {
            combine(database.shoeDao().observeShoes(), database.shoeDao().observeSelectedPairId()) {
                pairs, selected -> pairs to selected
            }.collect { (pairs, selected) ->
                shoeRows = pairs
                selectedShoeId = selected
                shoeLoading = false
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            shoeLoading = false
            shoeLoadError = "Your shoes couldn't load. Try again."
        }
    }
    val shoeDisplays = remember(shoeRows) {
        shoeRows.map { row ->
            ShoePairDisplay(row.pair.shoePairId, row.pair.brand, row.pair.model, row.pair.nickname,
                String.format(Locale.US, "%.1f MI", row.totalDistanceMeters / 1609.344), row.pair.archived,
                row.pair.goalDistanceMeters)
        }
    }
    val shoesById = remember(shoeDisplays) { shoeDisplays.associateBy { it.id } }
    val selectedShoe = shoesById[selectedShoeId]?.takeUnless { it.archived }
    var preferenceWritePending by remember { mutableStateOf(false) }
    var preferenceWriteError by remember { mutableStateOf<String?>(null) }
    var historyItems by remember { mutableStateOf<List<RunHistoryItem>>(emptyList()) }
    var historyError by remember { mutableStateOf<String?>(null) }
    var connectionDialogVisible by remember { mutableStateOf(false) }
    var connectionSaving by remember { mutableStateOf(false) }
    var connectionError by remember { mutableStateOf<String?>(null) }
    fun closeHistory() {
        historyVisible = false
        if (ownerToolsAvailable && historyRecordingSources) runSettingsVisible = true
        historyRecordingSources = false
    }
    BackHandler(historyVisible) { closeHistory() }

    val completedRuns by remember(database) { database.runDao().observeCompletedRuns() }
        .collectAsState(initial = null)
    val storedReflections by remember(database) { database.reflectionDao().observeAll() }
        .collectAsState(initial = null)
    val storedWeather by remember(database) {
        database.weatherDao().observeAll().catch { emit(emptyList()) }
    }.collectAsState(initial = emptyList())
    val weatherByRun = remember(storedWeather) { storedWeather.associateBy { it.runId } }
    val storedSplits by remember(database) {
        database.splitDao().observeAllSnapshots().catch { emit(emptyList()) }
    }.collectAsState(initial = emptyList())
    val splitsByRun = remember(storedSplits) { storedSplits.associateBy { it.runId } }

    LaunchedEffect(historyVisible, completedRuns, storedReflections, storedWeather, storedSplits, reflectionCoordinator, shoesById) {
        if (!historyVisible || completedRuns == null || storedReflections == null) return@LaunchedEffect
        try {
            // Repair older pending rows locally even when Run Complete is no longer visible.
            // This never starts a new provider request after a process restart.
            reflectionCoordinator?.initialize()
            val reflectionsByRun = storedReflections.orEmpty().associateBy { it.runId }
            historyItems = completedRuns.orEmpty().filter { it.activityFinalized }.map { run ->
                historyItemFor(
                    run,
                    database.runDao().transitionsFor(run.runId),
                    reflectionsByRun[run.runId]
                )
                    .copy(weatherSummary = weatherSummaryFor(run, weatherByRun[run.runId]),
                        splitStatus = splitsByRun[run.runId]?.status,
                        shoeLabel = shoesById[run.shoePairId]?.let { "${it.brand} ${it.model}" +
                            (it.nickname?.let { name -> " · $name" } ?: "") })
            }
            historyError = null
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            historyItems = emptyList()
            historyError = "Log History couldn't load. Try opening it again."
        }
    }

    LaunchedEffect(recapRunId, completedRuns, storedReflections, storedWeather, storedSplits, shoesById) {
        recapLoadError = null
        val id = recapRunId
        val run = completedRuns?.firstOrNull { it.runId == id && it.activityFinalized }
        if (id == null || run == null) { recapItem = null; return@LaunchedEffect }
        try {
            recapItem = historyItemFor(run, database.runDao().transitionsFor(id),
                storedReflections?.firstOrNull { it.runId == id }).copy(
                weatherSummary = weatherSummaryFor(run, weatherByRun[id]),
                splitStatus = splitsByRun[id]?.status,
                shoeLabel = shoesById[run.shoePairId]?.let { "${it.brand} ${it.model}" +
                    (it.nickname?.let { name -> " · $name" } ?: "") })
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            recapItem = null
            recapLoadError = "Activity details couldn’t load. Your saved activity is available in Log History."
        }
    }
    LaunchedEffect(recapRunId, recapReload, storedSplits) {
        val id = recapRunId
        recapRoute = null
        recapSplits = null
        if (id == null) return@LaunchedEffect
        recapRoute = HistoryRouteDisplay.Loading
        recapSplits = HistorySplitDisplay.Loading
        try {
            recapRoute = HistoryRouteDisplay.Ready(recordedRouteLoader(id))
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { recapRoute = HistoryRouteDisplay.Failed }
        try {
            val snapshot = database.splitDao().snapshotFor(id)
            val rows = database.splitDao().rowsFor(id)
            recapSplits = withContext(Dispatchers.Default) { historySplitsFor(snapshot, rows) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { recapSplits = HistorySplitDisplay.Failed }
    }

    val reflectionState = reflectionCoordinator?.let { activeCoordinator ->
        activeCoordinator.state.collectAsState().value
    }
    val voicePreparation = reflectionCoordinator?.let { activeCoordinator ->
        activeCoordinator.voicePreparation.collectAsState().value
    }
    val trackingState by trackingFlow.collectAsState()
    val ownedCountdown = runCountdown?.state?.collectAsState()?.value
    val activeMapAvailable = !historyVisible && activeTrackingMode == RunTrackingMode.GPS &&
        (model.state == RunUiState.ActiveRunning || model.state == RunUiState.ActivePaused)
    val mapVisible = mapRunId != null && (mapRunId == activeRunId && activeMapAvailable ||
        mapRunId == "foreground-gps-preview" && !historyVisible && gpsSelected &&
        model.state == RunUiState.ReadyToStart)
    val activeMapVisible = mapVisible && activeMapAvailable
    val mapSignal = (trackingState as? RunTrackingServiceState.Tracking)
        ?.takeIf { it.runId == activeRunId }?.signalStatus
    LaunchedEffect(activeMapVisible, activeRunId, model.state, mapSignal) {
        if (!activeMapVisible) mapEvidence = null
        else {
            val requestedId = activeRunId
            mapEvidence = coordinator.runMapEvidence(mapSignal)?.takeIf { it.runId == requestedId }
        }
    }
    val previewEnabled = !musicReflectionDemoVisible && gpsSelected && !gpsStartDispatched && activeRunId == null &&
        ownedCountdown?.active != true &&
        !historyVisible && recapRunId == null && !runSettingsVisible && !shoesVisible && !connectionDialogVisible &&
        (model.state == RunUiState.ReadyToStart || model.state == RunUiState.Countdown)
    // Warm GPS while Start is visible, independent of map tiles. Retain this same listener
    // through countdown/cancel; the service remains the only durable run recorder.
    val previewController = rememberForegroundGpsPreview(previewEnabled, lifecycle,
        gpsPreviewRestart, gpsPreviewSourceOverride)
    val gpsPreview by previewController
    val context = LocalContext.current
    val completionAudioSession = remember(context, completedRunId, completionAudioAttempt) {
        completionAudioSessionFor(context, holdMusicUntilSave = true) {
            completionSpeechEligibleRunId = null
            stopCompletionAudio?.invoke()
        }
    }
    DisposableEffect(completionAudioSession) {
        onDispose { completionAudioSession.cancel() }
    }
    val completionSequenceSpeakerFactory: (Context) -> ReflectionSpeaker =
        remember(completionSpeakerFactory, completionAudioSession) {
            { speakerContext -> completionSpeakerFactory(speakerContext).also {
                it.attachCompletionAudio(completionAudioSession)
            } }
        }
    fun preciseLocationReady(): Boolean = gpsLocationReady(context)
    var gpsReady by remember(context) { mutableStateOf(preciseLocationReady()) }
    var voiceForeground by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    // Resolve access on ordinary launches, including runners who never open Settings.
    LaunchedEffect(hostedAccess, cloudEnabled, voiceForeground) {
        if (hostedAccess != null && cloudEnabled && voiceForeground) {
            hostedAccess.current()
            accessChecked = true
        }
    }
    var countdownSpeaker by remember { mutableStateOf<ReflectionSpeaker?>(null) }
    var sampleStartSpeaker by remember { mutableStateOf<ReflectionSpeaker?>(null) }
    // Chosen once per countdown from fully prepared lines, so one countdown never mixes voices.
    var countdownRunVoice by remember { mutableStateOf<Boolean?>(null) }
    val runVoiceCues = remember(context) { (context.applicationContext as? RunStateApplication)?.runVoiceCues }
    fun stopCountdownVoice() {
        val owned = countdownSpeaker
        countdownSpeaker = null
        countdownRunVoice = null
        try { owned?.close() } catch (_: RuntimeException) { }
    }
    fun stopSampleStartVoice() {
        val voice = sampleStartSpeaker
        sampleStartSpeaker = null
        try { voice?.close() } catch (_: RuntimeException) { }
    }
    DisposableEffect(context) { onDispose { stopCountdownVoice(); stopSampleStartVoice() } }
    LaunchedEffect(voiceForeground) {
        if (!voiceForeground) { stopCountdownVoice(); stopSampleStartVoice() }
    }
    fun speakCountdownCue(step: Int?) {
        if (step == null || !voiceForeground) { stopCountdownVoice(); return }
        if (step == 10) return // Already spoken in the uninterrupted opening line.
        val factory = countdownSpeakerFactory ?: return
        try {
            val voice = countdownSpeaker
                ?: (preparedCountdownVoice?.take() ?: factory(context)).also { countdownSpeaker = it }
            val useRunVoice = countdownRunVoice
                ?: (runVoiceCues?.hasAll(COUNTDOWN_VOICE_LINES) == true).also { countdownRunVoice = it }
            voice.stop()
            voice.speakTimedCue(countdownCueText(step), useRunVoice)
        } catch (_: RuntimeException) { stopCountdownVoice() }
    }
    suspend fun speakCountdownIntroduction() {
        if (!voiceForeground) return
        val factory = countdownSpeakerFactory ?: return
        // Start kept a rehearsed voice awake, so this opening line skips the engine's cold start.
        val voice = try {
            countdownSpeaker ?: (preparedCountdownVoice?.take() ?: factory(context)).also { countdownSpeaker = it }
        } catch (_: RuntimeException) { return }
        val useRunVoice = (runVoiceCues?.hasAll(COUNTDOWN_VOICE_LINES) == true).also { countdownRunVoice = it }
        suspendCancellableCoroutine<Unit> { continuation ->
            continuation.invokeOnCancellation { try { voice.stop() } catch (_: RuntimeException) { } }
            try {
                voice.speakTimedCue(COUNTDOWN_INTRO_TEXT, useRunVoice) {
                    if (continuation.isActive) continuation.resume(Unit)
                }
            } catch (_: RuntimeException) {
                if (continuation.isActive) continuation.resume(Unit)
            }
        }
    }
    fun speakSampleStarted() {
        if (!voiceForeground) return
        val factory = countdownSpeakerFactory ?: return
        try {
            stopSampleStartVoice()
            val voice = factory(context).also { sampleStartSpeaker = it }
            voice.speakTimedCue(COUNTDOWN_FINISH_TEXT, runVoiceCues?.hasAll(COUNTDOWN_VOICE_LINES) == true) {
                if (sampleStartSpeaker === voice) stopSampleStartVoice()
            }
        } catch (_: RuntimeException) { stopSampleStartVoice() }
    }
    // Prepare the fixed run-voice lines while Start is on screen. Retry briefly while a sleeping
    // server wakes, but never keep polling in the background or for an unsupported server.
    val hasVoiceDestination = reflectionConnection is ReflectionConnectionState.Hosted || reflectionConnection == ReflectionConnectionState.Local
    val prepareRunVoice = hasVoiceDestination && !reflectionConnectionSaving && !musicReflectionDemoVisible &&
        !historyVisible && recapRunId == null && !runSettingsVisible && !shoesVisible && !connectionDialogVisible &&
        voiceForeground && activeRunId == null &&
        (model.state == RunUiState.ReadyToStart || model.state == RunUiState.Countdown)
    val mayFetchFixedVoice = cloudEnabled && (localReflections || accessInfo?.tier == ReflectionTier.OWNER)
    // Keep one rehearsed phone voice awake while Start is visible. The sleeping speech engine
    // otherwise delayed "Starting in ten" by about 3.2 seconds after the tap (October 24 log).
    // The countdown takes this voice at the tap, so it is kept, never closed, while counting.
    val startVoiceVisible = !musicReflectionDemoVisible && voiceForeground && activeRunId == null && !historyVisible &&
        recapRunId == null && model.state == RunUiState.ReadyToStart
    val countdownTakingVoice = voiceForeground && model.state == RunUiState.Countdown
    RunVoicePreparationEffects(prepareRunVoice, runVoiceCues, reflectionConnection, mayFetchFixedVoice,
        startVoiceVisible, countdownTakingVoice, preparedCountdownVoice)

    var musicAccessGranted by remember(context) { mutableStateOf(musicAccessProvider(context)) }

    // Permissions are separate from saved choices. Recheck on return; effective capture
    // still requires current access at the official start, without rewriting consent.
    DisposableEffect(lifecycle, context, completionAudioSession) {
        val observer = LifecycleEventObserver { _, event ->
            voiceForeground = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (event == Lifecycle.Event.ON_PAUSE) {
                completionSpeechEligibleRunId = null
                completionAudioSession.cancel()
                stopCompletionAudio?.invoke()
                effortSheetRunId?.let { reflectionCoordinator?.setEffortSheetOpen(it, false) }
            }
            if (event == Lifecycle.Event.ON_RESUME) {
                effortSheetRunId?.let { reflectionCoordinator?.setEffortSheetOpen(it, true) }
            }
            if (event == Lifecycle.Event.ON_RESUME) {
                musicAccessGranted = musicAccessProvider(context)
                gpsReady = preciseLocationReady()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var permissionRunId by rememberSaveable { mutableStateOf<String?>(null) }
    var permissionForRetry by rememberSaveable { mutableStateOf(false) }
    val pendingPermissionRunId by rememberUpdatedState(permissionRunId)
    val pendingPermissionForRetry by rememberUpdatedState(permissionForRetry)

    fun localBridgePermissionGranted(): Boolean =
        reflectionConnection != ReflectionConnectionState.Local ||
            Build.VERSION.SDK_INT < 37 ||
            ContextCompat.checkSelfPermission(
                context,
                LOCAL_NETWORK_PERMISSION
            ) == PackageManager.PERMISSION_GRANTED

    val localNetworkPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        pendingPermissionRunId?.let { runId ->
            if (granted) {
                if (pendingPermissionForRetry) reflectionCoordinator?.retry(runId)
                else reflectionCoordinator?.onSavedVisible(runId, bridgeReady = true)
            } else if (!pendingPermissionForRetry) {
                reflectionCoordinator?.onBridgeUnavailable(runId)
            }
        }
        permissionRunId = null
        permissionForRetry = false
    }

    val gpsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        gpsReady = preciseLocationReady()
        if (preciseLocationReady()) {
            val resumeId = pendingGpsResumeId
            if (resumeId == null) {
                gpsDraftSelected = true
                gpsMessage = null
            } else {
                try {
                    RunTrackingService.resumeExisting(context, resumeId)
                    gpsMessage = null
                } catch (_: RuntimeException) {
                    gpsMessage = "Android could not restart GPS tracking. Try again while the app is open."
                }
            }
        } else {
            gpsMessage = "Precise GPS is unavailable. Enable precise location and phone Location, then try again."
        }
        pendingGpsResumeId = null
    }

    fun requestGpsPermissions() {
        val fineLocationGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (fineLocationGranted && !preciseLocationReady()) {
            try {
                context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            } catch (_: RuntimeException) {
                gpsMessage = "Enable phone Location in Android Settings, then return to Start."
            }
            return
        }
        val permissions = mutableListOf(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= 33) {
            permissions += Manifest.permission.POST_NOTIFICATIONS
        }
        gpsPermissionLauncher.launch(permissions.toTypedArray())
    }

    var reflectionRetryError by remember { mutableStateOf<String?>(null) }

    fun retryReflection(runId: String) {
        if (reflectionCoordinator == null) return
        // An explicit retry can recover a stored server answer after a preview ends.
        if (!cloudEnabled || (hostedAccess == null && !localReflections)) {
            reflectionRetryError = if (!cloudEnabled) "Turn on cloud reflections in Run Settings, then retry."
                else "Set up your reflection connection in Run Settings, then retry."
            historyError = reflectionRetryError
            return
        }
        reflectionRetryError = null
        if (!historyVisible && recapRunId == null && model.state == RunUiState.Saved && completedRunId == runId &&
            (reflectionState as? RunReflectionState.Failed)?.runId == runId) {
            completionSpeechEligibleRunId = runId
            completionSpeechSpokenRunId = null
            // Failed writing can recover inside the same music pause. A pending "Check
            // again" only joins its existing request and never earns another audio attempt.
            if (!completionAudioSession.canContinue) completionAudioAttempt++
        }
        if (localBridgePermissionGranted()) reflectionCoordinator.retry(runId)
        else {
            permissionRunId = runId
            permissionForRetry = true
            localNetworkPermissionLauncher.launch(LOCAL_NETWORK_PERMISSION)
        }
    }

    // Presentation-only, and not a run state. It exists so a double tap, or a Cancel raced
    // with the countdown reaching zero, cannot become two requests from this screen. The
    // coordinator remains the final backstop against duplicates.
    var actionInFlight by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    fun changeShoes(closeAfterSave: Boolean = false, afterSuccess: () -> Unit = {}, operation: suspend () -> Unit) {
        if (shoeWritePending || shoeLoading || shoeLoadError != null ||
            actionInFlight || model.state != RunUiState.ReadyToStart) return
        shoeWritePending = true
        shoeWriteError = null
        scope.launch {
            try {
                operation()
                // Confirm current storage before dismissing; a database commit alone is not
                // permission to show a guessed selection while the observation catches up.
                selectedShoeId = database.shoeDao().selectedActivePairId()
                shoeRows = database.shoeDao().observeShoes().first()
                afterSuccess()
                if (closeAfterSave) shoesVisible = false
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { shoeWriteError = "That shoe change didn't finish. Try again." }
            finally { shoeWritePending = false }
        }
    }

    fun savePreferences(next: RunPreferences, afterSave: () -> Unit = {}) {
        if (preferenceWritePending || runPreferencesSaving) return
        preferenceWritePending = true
        preferenceWriteError = null
        scope.launch {
            try {
                onSaveRunPreferences(next)
                afterSave()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                preferenceWriteError = "Preferences couldn't save. Try again before starting a run."
            } finally { preferenceWritePending = false }
        }
    }

    LaunchedEffect(model.state, runPreferences?.musicSetupComplete) {
        if (model.state == RunUiState.ReadyToStart && runPreferences?.musicSetupComplete == false) {
            runSettingsVisible = true
        }
    }

    fun saveEffort(runId: String, effort: PostRunEffort?) {
        if (effortSavingRunId != null) return
        effortSavingRunId = runId
        effortError = null
        scope.launch {
            try {
                if (!database.runDao().setPostRunEffort(runId, effort)) {
                    effortError = runId to "Effort couldn't save. Try again."
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                effortError = runId to "Effort couldn't save. Try again."
            } finally {
                effortSavingRunId = null
            }
        }
    }

    fun saveEffortRating(runId: String, rating: Int?) {
        if (effortSavingRunId != null) return
        effortSavingRunId = runId
        effortError = null
        scope.launch {
            try {
                if (!database.runDao().recordEffortRating(runId, rating, System.currentTimeMillis())) {
                    effortError = runId to "Effort couldn't save. Try again."
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { effortError = runId to "Effort couldn't save. Try again." }
            finally { effortSavingRunId = null }
        }
    }

    fun saveRunCompany(runId: String, company: RunCompany?) {
        if (companySavingRunId != null) return
        companySavingRunId = runId
        companyError = null
        scope.launch {
            try {
                if (!coordinator.updateRunCompany(runId, company)) {
                    companyError = runId to "Running company couldn't save. Try again."
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                companyError = runId to "Running company couldn't save. Try again."
            } finally { companySavingRunId = null }
        }
    }

    fun saveLocalNote(runId: String, note: String?) {
        if (noteSavingRunId != null) return
        noteSavingRunId = runId
        noteError = null
        scope.launch {
            try {
                if (!coordinator.updatePostRunNote(runId, note)) {
                    noteError = runId to "Note couldn’t save. Try again, or cancel your note changes."
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                noteError = runId to "Note couldn’t save. Try again, or cancel your note changes."
            } finally { noteSavingRunId = null }
        }
    }

    fun saveHistoryEnergy(runId: String, branch: ReflectionBranch) {
        val owner = reflectionCoordinator
        if (energySavingRunId != null) return
        energySavingRunId = runId
        energyError = null
        scope.launch {
            try {
                if (owner != null) owner.saveEnergy(runId, branch)
                else if (branch == ReflectionBranch.NO_SELECTION) {
                    database.reflectionDao().recordNotSure(runId, System.currentTimeMillis(),
                        questionVersion = RunEntity.CURRENT_ENERGY_QUESTION_VERSION)
                } else database.reflectionDao().recordEnergy(runId, branch, System.currentTimeMillis(),
                    questionVersion = RunEntity.CURRENT_ENERGY_QUESTION_VERSION)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { energyError = runId to "Energy couldn't save. Try again." }
            finally { energySavingRunId = null }
        }
    }

    suspend fun refresh() {
        val snapshot = coordinator.journeySnapshot()
        model = runUiModelFor(snapshot)
        activeRunId = (snapshot.admission as? RunAdmission.RunInProgress)?.session?.runId
        completedRunId = (snapshot.admission as? RunAdmission.RunCompleted)?.session?.runId
        activeTrackingMode = coordinator.trackingMode()
        metrics = coordinator.runMetrics()?.let(::runMetricsDisplayFor)
    }

    // Rotation can finish while an application-owned deletion is committing. Reconcile
    // this composition's restored navigation from Room, not the old screen's callbacks.
    LaunchedEffect(completedRuns, recapRunId, completedRunId) {
        val savedRows = completedRuns ?: return@LaunchedEffect
        // A just-completed run can precede Room's next list emission; confirm absence in
        // storage before stopping audio or clearing any navigation for that run.
        val missingIds = try {
            listOfNotNull(recapRunId, completedRunId).distinct().filter { id ->
                savedRows.none { it.runId == id } && database.runDao().findById(id) == null
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return@LaunchedEffect }
        val missingRecap = recapRunId in missingIds
        val missingCompletion = completedRunId in missingIds
        if (missingRecap || missingCompletion) {
            stopCompletionAudio?.invoke()
            if (missingRecap) {
                recapRunId = null
                recapItem = null
                recapRoute = null
                recapSplits = null
            }
            refresh()
            if (model.state == RunUiState.ReadyToStart) {
                preRunEnergy = null
                preRunEnergyRecordedAt = null
                runIntention = null
                routeLabel = null
                changeRunGoal(null)
                runCompany = null
                gpsMessage = null
                gpsDraftSelected = true
            }
        }
    }

    LaunchedEffect(ownedCountdown) {
        if (ownedCountdown != null) refresh()
    }

    // Keyed on the coordinator, so this runs once per composition of this screen and
    // re-runs only if it were ever given a different one. Cancellation when the Activity
    // goes away propagates normally; nothing here is made uncancellable.
    LaunchedEffect(coordinator) {
        val snapshot = coordinator.initialize()
        model = runUiModelFor(snapshot)
        activeRunId = (snapshot.admission as? RunAdmission.RunInProgress)?.session?.runId
        completedRunId = (snapshot.admission as? RunAdmission.RunCompleted)?.session?.runId
        activeTrackingMode = coordinator.trackingMode()
        metrics = coordinator.runMetrics()?.let(::runMetricsDisplayFor)
    }

    // Service progress survives Activity rotation. Its result prompts a fresh coordinator
    // read; the service state itself never stands in for the durable run row.
    LaunchedEffect(trackingState) {
        when (val service = trackingState) {
            RunTrackingServiceState.Idle -> {
                if (runCountdown != null && runCountdown.state.value.active.not()) {
                    gpsStartDispatched = false
                    refresh()
                }
            }
            RunTrackingServiceState.Countdown,
            RunTrackingServiceState.Starting -> Unit

            is RunTrackingServiceState.Tracking,
            is RunTrackingServiceState.Paused -> {
                gpsMessage = null
                refresh()
            }

            is RunTrackingServiceState.Failed -> {
                gpsStartRequested = false
                gpsStartDispatched = false
                previewController.stopBeforeRun()
                gpsPreviewRestart++
                gpsMessage = service.reason
                refresh()
                val snapshot = coordinator.journeySnapshot()
                if (snapshot.admission == RunAdmission.CountdownInProgress &&
                    snapshot.startAttemptPhase == com.runstate.mobile.run.StartAttemptPhase.None) {
                    coordinator.cancelCountdown()
                    refresh()
                }
            }
        }
    }

    // This reports visibility; the process coordinator owns the delay, Room read and call.
    val preferencesRead = runPreferences != null || runPreferencesError != null
    LaunchedEffect(model.state, completedRunId, reflectionCoordinator, reflectionConnection, canFinishReflection,
        preferencesRead, accessChecked, cloudEnabled) {
        val activeReflectionCoordinator = reflectionCoordinator ?: return@LaunchedEffect
        if (!preferencesRead || reflectionConnection == ReflectionConnectionState.Loading) return@LaunchedEffect
        if (cloudEnabled && hostedAccess != null && accessInfo == null && !accessChecked) return@LaunchedEffect
        if (model.state == RunUiState.Saved) {
            completedRunId?.let { runId ->
                val bridgeReady = canFinishReflection && localBridgePermissionGranted()
                activeReflectionCoordinator.onSavedVisible(runId, bridgeReady,
                    awaitingReceipt = completionReceiptRunId == runId &&
                        completionReceiptFinishedRunId != runId,
                    bridgeUnavailable = !canFinishReflection)
                if (canFinishReflection && !bridgeReady) {
                    permissionRunId = runId
                    permissionForRetry = false
                    localNetworkPermissionLauncher.launch(LOCAL_NETWORK_PERMISSION)
                }
            }
        }
    }

    // Reattaches to durable work this composition did not ask for, such as a start that was
    // still saving when the phone rotated. Harmless when this composition did ask: both
    // waiters simply refresh once the work reports.
    val waitingOnReservedWork = model.state == RunUiState.StartingRun || model.actionInProgress
    LaunchedEffect(waitingOnReservedWork) {
        if (waitingOnReservedWork) {
            coordinator.awaitReservedWork()
            refresh()
        }
    }

    // Live fixture values refresh once per second only while this screen is visible and a
    // run state is settled. During Paused, elapsed keeps growing while active time and
    // distance stay frozen. Saved no longer ticks, and a pending action freezes the last
    // truthful display until storage reports back.
    val metricsTicking = (
        model.state == RunUiState.ActiveRunning || model.state == RunUiState.ActivePaused
    ) && !model.actionInProgress
    RunMetricsTicker(active = metricsTicking, lifecycle = lifecycle) {
        metrics = coordinator.runMetrics()?.let(::runMetricsDisplayFor)
        if (activeMapVisible) {
            val requestedId = activeRunId
            mapEvidence = coordinator.runMapEvidence(mapSignal)?.takeIf { it.runId == requestedId }
        }
    }

    // Refuse to overlap, run the request, and always release the guard — even if the call
    // throws or this composition is cancelled mid-flight.
    val runGuarded: (suspend () -> Unit) -> Unit = { action ->
        if (!actionInFlight) {
            actionInFlight = true
            scope.launch {
                try {
                    action()
                } finally {
                    actionInFlight = false
                }
            }
        }
    }

    // The one shape every durable request takes. Ordinary failures are not thrown on,
    // because the coordinator already records them and the refreshed snapshot shows them;
    // cancellation is rethrown, because it is this composition going away, not a result.
    suspend fun awaitDurable(
        onSuccess: suspend () -> Unit = {},
        request: suspend () -> Deferred<*>
    ) {
        try {
            val work = request()
            refresh()
            work.await()
            onSuccess()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (reportedBySnapshot: Exception) {
            // Deliberately not rethrown: the refresh below shows what the coordinator recorded.
        }
        refresh()
    }

    // An undispatched tap cannot gain background permission later. Once a foreground service
    // owns the countdown, switching apps or recreating this screen leaves that owner alone.
    DisposableEffect(lifecycle, coordinator, previewController) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && gpsStartRequested && runCountdown?.state?.value?.active != true) {
                gpsStartRequested = false
                // The RESUMED preview lifecycle independently releases its listener here.
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(model.state, gpsStartRequested, gpsStartDispatched, gpsSelected, actionInFlight, trackingState) {
        if (gpsSelected && !gpsStartRequested && !gpsStartDispatched &&
            runCountdown?.state?.value?.active != true &&
            trackingState != RunTrackingServiceState.Starting &&
            model.state == RunUiState.Countdown && !actionInFlight) {
            runGuarded {
                val current = coordinator.journeySnapshot()
                if (current.admission == RunAdmission.CountdownInProgress &&
                    current.startAttemptPhase == com.runstate.mobile.run.StartAttemptPhase.None) {
                    coordinator.cancelCountdown()
                }
                refresh()
            }
        }
    }
    LaunchedEffect(model.state) {
        if (model.state != RunUiState.Countdown) startNowRequested = false
        if (model.state != RunUiState.Initializing && model.state != RunUiState.Countdown &&
            (model.state != RunUiState.ReadyToStart || !gpsStartRequested)) {
            gpsStartRequested = false
            gpsStartDispatched = false
        }
    }
    LaunchedEffect(gpsStartRequested, model.state, actionInFlight, voiceForeground) {
        if (gpsStartRequested && model.state == RunUiState.ReadyToStart && !actionInFlight &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            runGuarded {
                val attempt = gpsStartAttempt
                if (gpsStartRequested && preciseLocationReady() &&
                    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    coordinator.beginCountdown()
                    // A lifecycle interruption can arrive while coordinator admission suspends.
                    if (!gpsStartRequested || gpsStartAttempt != attempt ||
                        !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        coordinator.cancelCountdown()
                    } else if (runCountdown != null) {
                        // Admission can suspend; recheck visibility immediately before Android's
                        // location foreground-service launch. Nothing resumes this dispatch later.
                        val token = runCountdown.reserve()
                        try {
                            val observe = musicSelected && musicAccessProvider(context)
                            val share = observe && canKeepMusicSharingChoice && musicReflectionSharingSelected
                            previewController.stopBeforeRun()
                            dispatchGpsCountdown(context, token, preRunEnergy, observe, share,
                                share && runPreferences?.findSongSnippets == true,
                                null, null, preRunEnergyRecordedAt, runGoal, runCompany)
                            gpsStartDispatched = true
                            gpsStartRequested = false
                        } catch (_: RuntimeException) {
                            runCountdown.retire(token)
                            gpsStartRequested = false
                            gpsStartDispatched = false
                            gpsPreviewRestart++
                            gpsMessage = "Android could not start the countdown. Try again while the app is open."
                            coordinator.cancelCountdown()
                        }
                    }
                    refresh()
                } else if (gpsStartRequested && !preciseLocationReady()) {
                    // Permission/provider can change between the tap and admission.
                    // Return control to Start instead of leaving an invisible pending request.
                    gpsStartRequested = false
                    gpsReady = false
                    gpsMessage = "Precise GPS is unavailable. Enable phone Location before starting."
                }
            }
        }
    }

    var localCountdownCadenceActive by remember { mutableStateOf(false) }
    var localCountdownTick by remember { mutableStateOf(0L) }
    val localCountdownDigit = rememberLifecycleCountdown(
        active = model.state == RunUiState.Countdown &&
            (!gpsSelected || runCountdown == null) &&
            (!gpsSelected || gpsStartRequested && !gpsStartDispatched),
        lifecycle = lifecycle,
        startNowRequested = startNowRequested,
        onCountdownCue = { step ->
            localCountdownCadenceActive = step != null
            if (step != null) localCountdownTick++
            speakCountdownCue(step)
        },
        onIntroduction = ::speakCountdownIntroduction,
        onFinished = {

            // The countdown only reaches here while the Activity is STARTED. If a Cancel is
            // already in flight, the guard drops this start, and the cancel wins.
            val observeMusicForRun = musicSelected && musicAccessProvider(context)
            if (musicSelected && !observeMusicForRun) {
                musicAccessGranted = false
            }
            val shareMusicForRun = observeMusicForRun && canKeepMusicSharingChoice &&
                musicReflectionSharingSelected
            if (gpsSelected) {
                if (!gpsStartRequested || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    runGuarded {
                        coordinator.cancelCountdown()
                        refresh()
                    }
                } else if (!preciseLocationReady()) {
                    gpsStartRequested = false
                    gpsMessage = "Precise GPS is unavailable. Enable phone Location before starting."
                    runGuarded {
                        coordinator.cancelCountdown()
                        refresh()
                    }
                } else {
                    try {
                        // The visible Activity launches the foreground service before any
                        // asynchronous Room insert; that service owns this GPS start.
                        previewController.stopBeforeRun()
                        gpsStartDispatched = true
                        gpsStartRequested = false
                        startGpsRun(context, preRunEnergy, observeMusicForRun,
                            shareMusicForRun, shareMusicForRun && runPreferences?.findSongSnippets == true,
                            runIntention, routeLabel, preRunEnergyRecordedAt, runGoal, runCompany)
                    } catch (_: RuntimeException) {
                        gpsStartDispatched = false
                        gpsPreviewRestart++ // Retry even if dispatch failed within one frame.
                        gpsMessage = "Android could not start GPS tracking. Try again while the app is open."
                        runGuarded {
                            coordinator.cancelCountdown()
                            refresh()
                        }
                    }
                }
            } else {
                runGuarded {
                    awaitDurable(onSuccess = ::speakSampleStarted) {
                        coordinator.requestStart(
                            preRunEnergy,
                            musicObservationRequested = observeMusicForRun,
                            musicReflectionSharingAllowed = shareMusicForRun,
                            songSnippetLookupAllowed = shareMusicForRun && runPreferences?.findSongSnippets == true,
                            runIntention = runIntention,
                            routeLabel = routeLabel,
                            preRunEnergyRecordedAtEpochMillis = preRunEnergyRecordedAt,
                            goal = runGoal, company = runCompany
                        )
                    }
                }
            }
        }
    )
    val countdownDigit = if (gpsSelected && runCountdown != null) ownedCountdown?.digit else localCountdownDigit
    val countdownCadenceActive = if (gpsSelected && runCountdown != null)
        ownedCountdown?.phase == com.runstate.mobile.run.RunCountdownPhase.COUNTING
        else localCountdownCadenceActive
    val countdownTickKey = if (gpsSelected && runCountdown != null)
        (ownedCountdown?.token ?: 0L) * 1_000L + (ownedCountdown?.phase?.ordinal ?: 0) * 20L + (countdownDigit ?: 0)
        else localCountdownTick * 20L + (countdownDigit ?: 0)

    suspend fun performAction(kind: RunActionKind) {
            if (kind == RunActionKind.COMPLETE) {
                activeRunId?.let { id ->
                    // Reserve audible delivery before even a fast completion can expose Saved.
                    // The receipt itself still waits for the durable COMPLETED row.
                    completionSpeechEligibleRunId = id
                    completionReceiptRunId = id
                    completionReceiptText = null
                    completionReceiptStartedRunId = null
                    completionReceiptFinishedRunId = null
                }
            }
            awaitDurable(onSuccess = {
                if (kind == RunActionKind.RESUME &&
                    runUiModelFor(coordinator.journeySnapshot()).state == RunUiState.ActiveRunning) {
                    // Refresh the existing Spotify grant only after Resume commits. This
                    // reconnects/read-checks the player; it never issues a playback command.
                    onOpenMusicPlayer()
                }
                if (kind == RunActionKind.COMPLETE) {
                    val saved = coordinator.journeySnapshot().admission as? RunAdmission.RunCompleted
                    saved?.session?.runId?.let { id ->
                        // Mark receipt ownership before refreshing Saved and launching reflection.
                        completionSpeechEligibleRunId = id
                        completionReceiptRunId = id
                        completionReceiptText = try {
                            database.runDao().findById(id)?.let { row ->
                                val transitions = try { database.runDao().transitionsFor(id) }
                                catch (cancelled: CancellationException) { throw cancelled }
                                catch (_: Exception) { null }
                                // Read durable history once, then freeze this completion's wording.
                                // Missing history suppresses the optional record, not the run facts.
                                val previousRuns = try { database.runDao().observeCompletedRuns().first() }
                                catch (cancelled: CancellationException) { throw cancelled }
                                catch (_: Exception) { null }
                                savedRunReceiptFor(row, transitions, previousRuns)
                            }
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { null } ?: "Run complete."
                    }
                }
            }) { coordinator.requestAction(kind) }
    }
    val requestAction: (RunActionKind) -> Unit = { kind -> runGuarded { performAction(kind) } }

    val reflectionDisplay = when {
        reflectionCoordinator == null -> null

        model.state != RunUiState.Saved || completedRunId == null ->
            RunCompleteReflectionDisplay.Preparing

        else -> when (val current = reflectionState) {
            is RunReflectionState.Ready -> if (current.runId == completedRunId) {
                RunCompleteReflectionDisplay.Ready(current.text)
            } else {
                RunCompleteReflectionDisplay.Preparing
            }

            is RunReflectionState.Failed -> if (current.runId == completedRunId) {
                when {
                    runPreferences?.cloudReflectionsEnabled == false -> null
                    hostedAccess != null || localReflections -> RunCompleteReflectionDisplay.Failed
                    else -> RunCompleteReflectionDisplay.ConnectionNeeded
                }
            } else {
                RunCompleteReflectionDisplay.Preparing
            }

            null,
            RunReflectionState.Idle,
            is RunReflectionState.Preparing -> RunCompleteReflectionDisplay.Preparing
        }
    }

    val completionVisible = model.state == RunUiState.Saved &&
        !historyVisible && recapRunId == null && voiceForeground
    // Early writing and audio preparation continue, but an automatic no-answer timeout
    // is not permission to present the reflection before this explicit check-in.
    val completionEnergyAcknowledged = completedRunId != null &&
        (energyAnsweredRunId == completedRunId ||
            storedReflections?.firstOrNull { it.runId == completedRunId }?.postRunEnergy != null)
    LaunchedEffect(completedRunId, voicePreparation, completionVisible, completionAudioSession) {
        if (completionVisible && voicePreparation?.runId == completedRunId && voicePreparation != null)
            completionAudioSession.note(CompletionAudioSession.Event.TEXT_READY)
    }
    LaunchedEffect(completedRunId, energyAnsweredRunId, completionAudioSession) {
        if (completedRunId != null && energyAnsweredRunId == completedRunId)
            completionAudioSession.note(CompletionAudioSession.Event.ENERGY_CHOSEN)
    }
    RunCompleteReceiptEffect(
        completedRunId = completedRunId,
        receiptRunId = completionReceiptRunId,
        // Room/service refreshes may expose completion before the local history read finishes.
        // Wait for its frozen wording; only a restored, no-longer-owned action uses base facts.
        receiptText = completionReceiptText ?: completedRuns?.takeUnless { actionInFlight }?.firstOrNull {
            it.runId == completionReceiptRunId
        }?.let(::savedRunReceiptFor),
        startedRunId = completionReceiptStartedRunId,
        finishedRunId = completionReceiptFinishedRunId,
        completionVisible = completionVisible,
        speakerFactory = completionSequenceSpeakerFactory,
        shouldPromptEnergy = {
            val id = completedRunId
            reflectionCoordinator != null && id != null && energyAnsweredRunId != id &&
                storedReflections?.firstOrNull { it.runId == id }?.postRunEnergy == null
        },
        onStarted = {
            completionAudioSession.note(CompletionAudioSession.Event.RECEIPT_REQUESTED)
            completionReceiptStartedRunId = it
        },
        onFinished = { id ->
            completionAudioSession.note(CompletionAudioSession.Event.RECEIPT_FINISHED)
            if (completionReceiptRunId == id) completionReceiptFinishedRunId = id
            reflectionCoordinator?.finishReceipt(id)
        }
    )
    // Changing destination closes the old player's pending audio before a new one can prepare.
    key(reflectionConnection, completedRunId, completionAudioAttempt) {
        RunCompleteSpeechEffect(
        completedRunId = completedRunId,
        eligibleRunId = completionSpeechEligibleRunId,
        spokenRunId = completionSpeechSpokenRunId,
        reflectionState = reflectionState,
        voicePreparation = voicePreparation,
        preparationVisible = completionVisible,
        completionVisible = completionVisible && completionEnergyAcknowledged &&
            completionPresentationHeldRunId != completedRunId &&
            (completionReceiptRunId != completedRunId ||
            completionReceiptFinishedRunId == completedRunId),
        speakerFactory = completionSequenceSpeakerFactory,
        onSpoken = { completionSpeechSpokenRunId = it },
        onAudioActiveChange = { completionAudioActive = it },
        onStopReady = { stop ->
            stopCompletionAudio = stop?.let { action -> {
                completionAudioSession.cancel()
                action()
            } }
        },
        onDeliveryFinished = { completionAudioSession.deliveryFinished() },
        onDeliveryCancelled = { completionAudioSession.cancel() }
        )
    }

    // Keep recovery, GPS preparation and preference loading composed above the artwork.
    // Only presentation is held; saved runs and the recording service are untouched.
    val openingBlockedByNavigation = musicReflectionDemoVisible || historyVisible || recapRunId != null || runSettingsVisible || shoesVisible ||
        connectionDialogVisible || mapVisible || gpsStartRequested || actionInFlight
    val startNavigationVisible = model.state == RunUiState.ReadyToStart &&
        !musicReflectionDemoVisible && !historyVisible && recapRunId == null && !mapVisible &&
        !runSettingsVisible && !shoesVisible && !connectionDialogVisible &&
        !(openingPending && !openingBlockedByNavigation)
    SideEffect { onStartNavigationVisible(startNavigationVisible) }
    LaunchedEffect(openingRequestId, openingBlockedByNavigation) {
        // Consume an ineligible launcher tap now; never defer it until the runner closes a sheet.
        if (openingBlockedByNavigation) openingPending = false
    }
    if (ownerToolsAvailable && musicReflectionDemoVisible) {
        val demoDay = remember { resolvedRunDay }
        val demoAudio = remember(context, musicReflectionDemoAudioFactory) {
            musicReflectionDemoAudioFactory(context)
        }
        val demoAudioState by demoAudio.state.collectAsState()
        val demoSurfaceDay = if (demoAudioState.reflection != null) true else demoDay
        LaunchedEffect(demoSurfaceDay) { onRunSurfaceChanged(demoSurfaceDay) }
        DisposableEffect(demoAudio) {
            onDispose { demoAudio.close() }
        }
        // Keep recovery above this branch. A newly observed real run always wins navigation.
        LaunchedEffect(model.state, activeRunId, ownedCountdown?.active, trackingState) {
            if (model.state != RunUiState.ReadyToStart || activeRunId != null ||
                ownedCountdown?.active == true || trackingState != RunTrackingServiceState.Idle) {
                musicReflectionDemoRequested = false
            }
        }
        MusicReflectionDemoScreen(
            audio = demoAudio,
            day = demoDay,
            onExit = { musicReflectionDemoRequested = false },
            modifier = modifier
        )
        return
    }
    if (openingPending && model.state == RunUiState.Initializing && !openingBlockedByNavigation) {
        // Hide the generic loading screen without starting or skipping the entrance before recovery.
        OpeningRecoveryBackdrop()
        return
    }
    if (openingPending && model.state == RunUiState.ReadyToStart && !openingBlockedByNavigation) {
        key(openingRequestId) {
            OpeningScreen(onFinished = { openingPending = false }, lifecycle = lifecycle)
        }
        return
    }

    if (connectionDialogVisible && model.state == RunUiState.ReadyToStart) {
        ReflectionConnectionDialog(
            initialEndpoint = (reflectionConnection as? ReflectionConnectionState.Hosted)?.config?.endpoint.orEmpty(),
            hasSavedConnection = reflectionConnection is ReflectionConnectionState.Hosted ||
                reflectionConnection == ReflectionConnectionState.Unavailable,
            saving = connectionSaving || reflectionConnectionSaving,
            error = connectionError,
            onDismiss = { if (!connectionSaving) connectionDialogVisible = false },
            onSave = { endpoint, accessCode ->
                if (!connectionSaving) {
                    connectionSaving = true
                    connectionError = null
                    // A service choice starts with fresh per-run music-sharing consent.
                    scope.launch {
                        try {
                            runPreferences?.takeIf { it.shareMusicInReflection }?.let {
                                onSaveRunPreferences(it.copy(shareMusicInReflection = false, findSongSnippets = false))
                            }
                            onSaveReflectionConnection(endpoint, accessCode)
                            connectionDialogVisible = false
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: IllegalArgumentException) {
                            connectionError = "Use an HTTPS reflection address and a valid RunState access code."
                        } catch (_: Exception) {
                            connectionError = "Connection couldn't save. Try again."
                        } finally { connectionSaving = false }
                    }
                }
            },
            onClear = {
                if (!connectionSaving) {
                    connectionSaving = true
                    connectionError = null
                    // This draft reset must survive rotation even when the caller's wait is cancelled.
                    scope.launch {
                        try {
                            runPreferences?.takeIf { it.shareMusicInReflection }?.let {
                                onSaveRunPreferences(it.copy(shareMusicInReflection = false, findSongSnippets = false))
                            }
                            onClearReflectionConnection()
                            connectionDialogVisible = false
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { connectionError = "Connection couldn't clear. Try again." }
                        finally { connectionSaving = false }
                    }
                }
            }
        )
    }

    if (historyVisible) {
        RunHistoryScreen(
            items = historyItems,
            onBack = ::closeHistory,
            showRecordingSources = ownerToolsAvailable && historyRecordingSources,
            autoPlayOnExpand = ownerToolsAvailable,
            onRetryReflection = ::retryReflection,
            onSelectEffort = ::saveEffort,
            onSelectEffortRating = ::saveEffortRating,
            effortSavingRunId = effortSavingRunId,
            effortError = effortError,
            onSelectEnergy = ::saveHistoryEnergy,
            energySavingRunId = energySavingRunId,
            energyError = energyError,
            onSelectCompany = ::saveRunCompany,
            companySavingRunId = companySavingRunId,
            companyError = companyError,
            showRunStyleLab = ownerToolsAvailable,
            routeLoader = recordedRouteLoader,
            splitLoader = { runId ->
                val snapshot = database.splitDao().snapshotFor(runId)
                val rows = database.splitDao().rowsFor(runId)
                withContext(Dispatchers.Default) { historySplitsFor(snapshot, rows) }
            },
            onRetrySplits = onRetrySplits,
            isLoading = completedRuns == null || storedReflections == null,
            error = historyError,
            onDeleteRun = { runId ->
                // The short local delete/owner cleanup finishes together even if History closes.
                // No provider request is made here, and no other run's audio or state is reset.
                withContext(NonCancellable) {
                    val deleted = coordinator.deleteSavedRun(runId)
                    if (deleted) {
                        reflectionCoordinator?.onRunDeleted(runId)
                        if (recapRunId == runId || completedRunId == runId) {
                            stopCompletionAudio?.invoke()
                            recapRunId = null
                            recapItem = null
                            recapRoute = null
                            recapSplits = null
                            preRunEnergy = null
                            preRunEnergyRecordedAt = null
                            runIntention = null
                            routeLabel = null
                            changeRunGoal(null)
                            runCompany = null
                            gpsMessage = null
                            gpsDraftSelected = true
                        }
                        if (completionSpeechEligibleRunId == runId) completionSpeechEligibleRunId = null
                        if (completionSpeechSpokenRunId == runId) completionSpeechSpokenRunId = null
                        if (permissionRunId == runId) permissionRunId = null
                        if (effortError?.first == runId) effortError = null
                        if (energyError?.first == runId) energyError = null
                        historyItems = historyItems.filterNot { it.runId == runId }
                        refresh()
                    }
                    deleted
                }
            },
            modifier = modifier
        )
        return
    }

    fun leaveRecap() {
        stopCompletionAudio?.invoke()
        runGuarded {
            try {
                when (val admission = coordinator.journeySnapshot().admission) {
                    is RunAdmission.RunCompleted -> {
                        check(admission.session.runId == recapRunId)
                        coordinator.prepareAnotherRun()
                    }
                    RunAdmission.ReadyForCountdown -> Unit // A new process already recovered a finalized run.
                    else -> error("Run state is not ready to leave its recap.")
                }
                recapRunId = null
                preRunEnergy = null
                preRunEnergyRecordedAt = null
                runIntention = null
                routeLabel = null
                changeRunGoal(null)
                runCompany = null
                gpsMessage = null
                gpsDraftSelected = true
                refresh()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { recapLoadError = "Couldn’t return to Start yet. Your activity is saved; try Done again." }
        }
    }
    BackHandler(recapRunId != null && !historyVisible && !actionInFlight) { leaveRecap() }
    if (recapRunId != null) {
        RunActivityRecapScreen(
            item = recapItem,
            localNote = completedRuns?.firstOrNull { it.runId == recapRunId }?.postRunNote,
            onViewHistory = {
                historyRecordingSources = false
                historyVisible = true
            },
            onDone = { if (!actionInFlight) leaveRecap() },
            modifier = modifier,
            route = recapRoute,
            splits = recapSplits,
            loadError = recapLoadError,
            actionsEnabled = !actionInFlight,
            onRetryReflection = { recapRunId?.let(::retryReflection) },
            reflectionRetryError = reflectionRetryError,
            onRetrySplits = {
                val id = recapRunId
                if (id != null) scope.launch {
                    try { onRetrySplits(id) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { recapSplits = HistorySplitDisplay.Failed }
                    finally { recapReload++ }
                }
            }
        )
        return
    }

    val activeReflection = matchingReflectionState(reflectionState, completedRunId)
    val selectedEnergy: ReflectionBranch? = reflectionEnergy(activeReflection)

    val completedRun = completedRuns?.firstOrNull { it.runId == completedRunId }
    val presentedRunId = completedRunId
    RunStateScreen(
        model = model,
        metrics = metrics,
        countdownDigit = countdownDigit,
        countdownTickKey = countdownTickKey,
        countdownCadenceActive = countdownCadenceActive,
        runAppearanceDay = resolvedRunDay,
        startBackground = runPreferences?.startBackground ?: StartBackground.HERMANN_PARK,
        runnerName = runPreferences?.runnerName,
        onStart = {
            startNowRequested = false
            when {
                shoeLoading || shoeWritePending -> Unit
                shoeLoadError != null -> shoesVisible = true
                runPreferences == null || runPreferencesError != null || preferenceWriteError != null ||
                    runPreferences.musicSetupComplete == false -> runSettingsVisible = true
                runPreferencesSaving || preferenceWritePending -> Unit
                gpsSelected && !preciseLocationReady() -> {
                    gpsReady = false
                    requestGpsPermissions()
                }
                gpsSelected -> {
                    // Start goes straight to countdown regardless of signal strength.
                    // The already-warm listener stays until the service takes sole ownership.
                    mapRunId = null
                    gpsMessage = null
                    gpsStartAttempt++
                    gpsStartDispatched = false
                    gpsStartRequested = true
                }
                else -> runGuarded {
                    previewController.stopBeforeRun()
                    mapRunId = null
                    coordinator.beginCountdown()
                    refresh()
                }
            }
        },
        onCancelCountdown = {
            startNowRequested = false
            gpsStartRequested = false
            if (gpsSelected && runCountdown?.state?.value?.active == true) {
                runCountdown.cancel() // Service stops its cue and retires admission before publishing Idle.
            } else {
                runGuarded {
                    coordinator.cancelCountdown()
                    gpsDraftSelected = true
                    refresh()
                }
            }
        },
        onRetryInitialization = {

            // Moved back to Initializing before the work starts, so the retry button is
            // gone the instant it is pressed rather than sitting there through the
            // attempt looking unpressed.
            model = RunUiModel(RunUiState.Initializing)
            metrics = null
            runGuarded {
                coordinator.initialize()
                refresh()
            }
        },
        onRetryStart = {

            // The same prepared run: the coordinator reuses its UUID and official start.
            val observeMusicForRun = musicSelected && musicAccessProvider(context)
            val shareMusicForRun = observeMusicForRun && canKeepMusicSharingChoice &&
                musicReflectionSharingSelected
            if (gpsSelected) {
                if (preciseLocationReady()) {
                    try {
                        previewController.stopBeforeRun()
                        startGpsRun(
                            context,
                            preRunEnergy,
                            observeMusicForRun,
                            shareMusicForRun,
                            shareMusicForRun && runPreferences?.findSongSnippets == true,
                            runIntention, routeLabel, preRunEnergyRecordedAt, runGoal, runCompany
                        )
                    } catch (_: RuntimeException) {
                        gpsMessage = "Android could not restart GPS. Cancel and try again."
                    }
                } else {
                    gpsMessage = "Precise GPS is unavailable. Cancel to return to Start."
                }
            } else {
                runGuarded {
                    awaitDurable {
                        coordinator.requestStart(
                            preRunEnergy,
                            musicObservationRequested = observeMusicForRun,
                            musicReflectionSharingAllowed = shareMusicForRun,
                            songSnippetLookupAllowed = shareMusicForRun && runPreferences?.findSongSnippets == true,
                            runIntention = runIntention,
                            routeLabel = routeLabel,
                            preRunEnergyRecordedAtEpochMillis = preRunEnergyRecordedAt,
                            goal = runGoal, company = runCompany
                        )
                    }
                }
            }
        },
        onPause = { requestAction(RunActionKind.PAUSE) },
        onResume = { requestAction(RunActionKind.RESUME) },
        resumeAllowed = ownerToolsAvailable || activeTrackingMode == RunTrackingMode.GPS,
        onStop = {
            runGuarded {
                val id = activeRunId
                if (id != null && coordinator.canDiscardShortRun(id)) {
                    shortRunDecisionId = id
                    shortRunDecisionError = null
                } else performAction(RunActionKind.COMPLETE)
            }
        },
        onStartAnother = {
            stopCompletionAudio?.invoke()
            runGuarded {

                // Check-ins and intention belong to one run; music choices are saved preferences.
                coordinator.prepareAnotherRun()
                preRunEnergy = null
                preRunEnergyRecordedAt = null
                runIntention = null
                routeLabel = null
                changeRunGoal(null)
                runCompany = null
                gpsMessage = null
                gpsDraftSelected = true
                refresh()
            }
        },
        reflection = reflectionDisplay,
        reflectionRetryError = reflectionRetryError,
        onRetryReflection = {
            completedRunId?.let(::retryReflection)
        },
        selectedEnergy = selectedEnergy,
        selectedPreRunEnergy = preRunEnergy,
        onSelectPreRunEnergy = {
            preRunEnergy = it
            preRunEnergyRecordedAt = if (it == null) null else System.currentTimeMillis()
        },
        selectedRunIntention = runIntention,
        routeLabel = routeLabel,
        onRunContextChanged = { intention, label ->
            runIntention = intention
            routeLabel = label?.trim()?.takeIf { it.isNotEmpty() }
        },
        showRunStyleContext = ownerToolsAvailable,
        selectedRunGoal = runGoal,
        onRunGoalChanged = ::changeRunGoal,
        gpsSelected = gpsSelected,
        gpsMessage = gpsMessage,
        musicSelected = musicSelected,
        musicAccessGranted = musicAccessGranted,
        musicPlayer = musicPlayer,
        musicPlayerLayout = runPreferences?.musicPlayerLayout
            ?: com.runstate.mobile.settings.RunMusicPlayerLayout.HEADPHONES,
        onPreviousTrack = onPreviousTrack,
        onNextTrack = onNextTrack,
        onToggleMusicPlayback = onToggleMusicPlayback,
        onConnectMusic = onConnectSpotify,
        onMusicVisibilityChange = { visible -> if (visible) onOpenMusicPlayer() },
        onOpenMusicTrack = {
            // A track deep link can restart the song; this tap only brings Spotify forward.
            if (!openSpotify(context)) {
                Toast.makeText(context, "Spotify couldn't open. Check that it is installed on this phone.",
                    Toast.LENGTH_LONG).show()
            }
        },
        onOpenSpotify = {
            if (!openSpotify(context)) {
                Toast.makeText(context,
                    "Spotify couldn't open. Check that it is installed on this phone.",
                    Toast.LENGTH_LONG).show()
            }
        },
        isGpsRun = activeTrackingMode == RunTrackingMode.GPS,
        onOpenRunMap = { mapRunId = activeRunId ?: "foreground-gps-preview" },
        liveMapEnabled = true,
        mapEvidence = if (activeMapVisible) mapEvidence?.takeIf { it.runId == activeRunId }
            else if (previewEnabled) gpsPreview.toMapEvidence() else null,
        nativeMapsEnabled = nativeMapsEnabled,
        previewMapStatus = gpsPreview.explanation,
        onRequestMapLocation = if (gpsPreview.status == ForegroundGpsPreviewStatus.PERMISSION_NEEDED ||
            gpsPreview.status == ForegroundGpsPreviewStatus.LOCATION_OFF) ({ requestGpsPermissions() }) else null,
        mapExpanded = mapVisible,
        onCloseRunMap = {
            mapRunId = null
        },
        gpsServicePresent = when (val service = trackingState) {
            is RunTrackingServiceState.Tracking -> service.runId == activeRunId
            is RunTrackingServiceState.Paused -> service.runId == activeRunId
            else -> false
        },
        gpsSignalStatus = (trackingState as? RunTrackingServiceState.Tracking)
            ?.takeIf { it.runId == activeRunId }?.signalStatus ?: GpsSignalStatus.ACQUIRING,
        onResumeGpsTracking = {
            activeRunId?.let { id ->
                if (preciseLocationReady()) {
                    try {
                        RunTrackingService.resumeExisting(context, id)
                        gpsMessage = null
                    } catch (_: RuntimeException) {
                        gpsMessage = "Android could not restart GPS tracking. Try again while the app is open."
                    }
                } else {
                    pendingGpsResumeId = id
                    requestGpsPermissions()
                }
            }
        },
        onSelectEnergy = { branch ->
            completedRunId?.let {
                // Record the explicit tap immediately so the receipt never asks twice,
                // including a deliberate Not sure while its durable write is pending.
                energyAnsweredRunId = it
                if (completionSpeechSpokenRunId != it && !completionAudioSession.canContinue) {
                    completionAudioAttempt++
                    completionSpeechEligibleRunId = it
                }
                completionAudioSession.note(CompletionAudioSession.Event.ENERGY_CHOSEN)
                reflectionCoordinator?.selectEnergy(it, branch)
            }
        },
        selectedEffort = completedRun?.postRunEffort,
        onSelectEffort = { effort -> completedRunId?.let { saveEffort(it, effort) } },
        selectedEffortRating = completedRun?.postRunEffortRating,
        effortRatingScale = effortScaleForEditing(completedRun?.postRunEffortQuestionVersion,
            completedRun?.postRunEffortRating, completedRun?.firstPostRunEffortRating,
            completedRun?.postRunEffortRecordedAtEpochMillis, completedRun?.postRunEffortUpdatedAtEpochMillis),
        onSelectEffortRating = { rating -> completedRunId?.let { saveEffortRating(it, rating) } },
        effortEnabled = completedRunId != null,
        effortSaving = effortSavingRunId == completedRunId,
        effortError = effortError?.takeIf { it.first == completedRunId }?.second,
        onEffortSheetOpenChange = { open ->
            if (open) {
                completedRunId?.let { runId ->
                    effortSheetRunId = runId
                    reflectionCoordinator?.setEffortSheetOpen(runId, true)
                }
            } else {
                val heldRunId = effortSheetRunId ?: completedRunId
                effortSheetRunId = null
                heldRunId?.let { reflectionCoordinator?.setEffortSheetOpen(it, false) }
            }
        },
        energyEnabled = reflectionCoordinator != null,
        isTestData = (activeReflection as? RunReflectionState.Ready)?.isTestData == true,
        onViewHistory = {
            gpsStartRequested = false
            stopCompletionAudio?.invoke()
            previewController.stopBeforeRun()
            mapRunId = null
            historyRecordingSources = false
            historyVisible = true
        },
        reflectionAudioActive = completionAudioActive,
        reflectionSongLabel = (reflectionState as? RunReflectionState.Ready)
            ?.takeIf { it.runId == completedRunId }?.passage
            ?.let { "${it.trackTitle} · ${it.artistName}" },
        onStopReflectionAudio = { stopCompletionAudio?.invoke() },
        showHistory = true,
        actionsEnabled = !actionInFlight && !reflectionConnectionSaving &&
            (if (ownedCountdown?.active == true) ownedCountdown.canControl else !gpsStartDispatched) &&
            !(model.state == RunUiState.ReadyToStart && (shoeLoading || shoeWritePending)) &&
            !(gpsStartRequested && model.state == RunUiState.ReadyToStart),
        modifier = modifier,
        savedPreRunEnergy = completedRun?.preRunEnergy,
        completionDateLabel = completedRun?.let(::completionDateLabelFor),
        weatherSummary = completedRun?.let { weatherSummaryFor(it, weatherByRun[it.runId]) },
        onReflectionPresentationHoldChange = { held ->
            if (held) completionPresentationHeldRunId = presentedRunId
            else if (completionPresentationHeldRunId == presentedRunId) completionPresentationHeldRunId = null
        },
        onOpenRunSettings = {
            gpsStartRequested = false
            previewController.stopBeforeRun()
            runSettingsVisible = true
        },
        selectedShoe = selectedShoe,
        onOpenShoes = {
            gpsStartRequested = false
            previewController.stopBeforeRun()
            shoeWriteError = null
            shoesVisible = true
        },
        gpsReady = gpsReady,
        gpsStatusText = gpsPreview.startStatusText,
        setupLoading = runPreferences == null && runPreferencesError == null,
        reflectionSetupRequired = reflectionConnection == ReflectionConnectionState.NotConfigured ||
            reflectionConnection == ReflectionConnectionState.Unavailable,
        onStartNow = {
            if (model.state == RunUiState.Countdown && !actionInFlight) {
                if (gpsSelected && runCountdown != null) runCountdown.startNow()
                else startNowRequested = true
            }
        },
        onSaveActivity = {
            completedRunId?.let { id ->
                runGuarded {
                    activitySaving = true
                    activitySaveError = null
                    try {
                        if (coordinator.finalizeActivity(id)) {
                            reflectionCoordinator?.onActivitySaved(id)
                            completionAudioSession.saveActivityAndRestore()
                            stopCompletionAudio?.invoke()
                            completionSpeechEligibleRunId = null
                            recapRunId = id
                            refresh()
                        } else activitySaveError = "Activity couldn’t be confirmed. Your run is protected; try again."
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) {
                        activitySaveError = "Activity couldn’t be confirmed. Your run is protected; try again."
                    } finally { activitySaving = false }
                }
            }
        },
        activitySaving = activitySaving,
        activitySaveError = activitySaveError,
        localNote = completedRun?.postRunNote,
        onSaveLocalNote = { note -> completedRunId?.let { saveLocalNote(it, note) } },
        noteSaving = noteSavingRunId == completedRunId && completedRunId != null,
        noteError = noteError?.takeIf { it.first == completedRunId }?.second
    )

    if (shoesVisible && model.state == RunUiState.ReadyToStart && !historyVisible &&
        !runSettingsVisible && !connectionDialogVisible) {
        ShoeSelectionSheet(
            shoes = shoeDisplays,
            selectedShoeId = selectedShoeId,
            enabled = !shoeLoading && !shoeWritePending && shoeLoadError == null && !actionInFlight,
            loading = shoeLoading,
            onRetryLoad = { shoeReload++ },
            onDismiss = { if (!shoeWritePending) shoesVisible = false },
            onSelect = { id, goal -> changeShoes(closeAfterSave = true) { database.shoeDao().setGoalAndSelect(id, goal) } },
            onAdd = { brand, shoeModel, nickname, goal ->
                val key = listOf(brand.trim(), shoeModel.trim(), nickname.orEmpty().trim()).joinToString("\u0000")
                if (pendingShoeAddKey != key || pendingShoeAddId == null) {
                    pendingShoeAddKey = key
                    pendingShoeAddId = UUID.randomUUID().toString()
                    pendingShoeAddCreatedAt = System.currentTimeMillis()
                }
                val id = checkNotNull(pendingShoeAddId)
                changeShoes(closeAfterSave = true, afterSuccess = {
                    pendingShoeAddKey = null
                    pendingShoeAddId = null
                }) {
                    database.shoeDao().addAndSelect(ShoePairEntity(id, brand.trim(), shoeModel.trim(),
                        nickname?.trim()?.takeIf { it.isNotEmpty() }, pendingShoeAddCreatedAt,
                        goalDistanceMeters = goal))
                }
            },
            onArchive = { id -> changeShoes {
                database.shoeDao().archivePair(id)?.let { receipt ->
                    archivedShoeId = receipt.shoePairId
                    archivedShoeWasSelected = receipt.wasSelected
                    archivedShoeSelectionRevision = receipt.selectionRevision
                    archivedShoeLabel = shoesById[id]?.displayName
                }
            } },
            onRestore = { id -> changeShoes {
                database.shoeDao().restorePair(id, select = false)
                archivedShoeId = null
                archivedShoeLabel = null
            } },
            onUndoArchive = {
                archivedShoeId?.let { id -> changeShoes {
                    database.shoeDao().undoArchive(ShoeArchiveUndo(id, archivedShoeWasSelected,
                        archivedShoeSelectionRevision))
                    archivedShoeId = null
                    archivedShoeLabel = null
                } }
            },
            undoLabel = archivedShoeLabel?.let { "$it removed" },
            error = shoeLoadError ?: shoeWriteError
        )
    }

    val settingsBusy = preferenceWritePending || runPreferencesSaving || connectionSaving ||
        reflectionConnectionSaving
    val settingsFailure = preferenceWriteError ?: runPreferencesError
    if (runSettingsVisible && model.state == RunUiState.ReadyToStart && !historyVisible &&
        !connectionDialogVisible) {
        RunSettingsDialog(
            ownerToolsEnabled = ownerToolsAvailable,
            requestGreetingName = runPreferences?.musicSetupComplete == false,
            selectedCompany = runCompany,
            onSelectCompany = { runCompany = it },
            onOpenMap = {
                runSettingsVisible = false
                mapRunId = activeRunId ?: "foreground-gps-preview"
            },
            runnerName = runPreferences?.runnerName,
            onSetRunnerName = { name ->
                runPreferences?.let { saved -> savePreferences(saved.copy(runnerName = name)) }
            },
            hostedAccess = (reflectionConnection as? ReflectionConnectionState.Hosted)?.access,
            cloudReflectionsEnabled = runPreferences?.cloudReflectionsEnabled?.takeIf {
                reflectionConnection is ReflectionConnectionState.Hosted || reflectionConnection == ReflectionConnectionState.Local
            },
            onSetCloudReflections = { enabled ->
                runPreferences?.let { savePreferences(it.copy(cloudReflectionsEnabled = enabled)) }
            },
            onOpenMusicReflectionDemo = {
                if (ownerToolsAvailable && model.state == RunUiState.ReadyToStart && activeRunId == null &&
                    !actionInFlight && !settingsBusy && !gpsStartRequested && !gpsStartDispatched &&
                    runCountdown?.state?.value?.active != true &&
                    trackingFlow.value == RunTrackingServiceState.Idle) {
                    previewController.stopBeforeRun()
                    preparedCountdownVoice?.release()
                    stopCountdownVoice()
                    stopSampleStartVoice()
                    openingPending = false
                    mapRunId = null
                    runSettingsVisible = false
                    musicReflectionDemoRequested = true
                }
            },
            onOpenRecordingSources = {
                if (ownerToolsAvailable) {
                    runSettingsVisible = false
                    historyRecordingSources = true
                    historyVisible = true
                }
            },
            musicPlayerLayout = runPreferences?.musicPlayerLayout
                ?: com.runstate.mobile.settings.RunMusicPlayerLayout.HEADPHONES,
            onSetMusicPlayerLayout = { layout ->
                runPreferences?.let { saved -> savePreferences(saved.copy(musicPlayerLayout = layout)) }
            },
            appearance = runPreferences?.appearance ?: com.runstate.mobile.settings.RunAppearance.NIGHT,
            startBackground = runPreferences?.startBackground ?: StartBackground.HERMANN_PARK,
            onSetStartBackground = { background ->
                runPreferences?.let { saved -> savePreferences(saved.copy(startBackground = background)) }
            },
            onSetAppearance = { appearance ->
                runPreferences?.let { saved -> savePreferences(saved.copy(appearance = appearance)) }
            },
            spotifyConnectionLabel = spotifyConnectionLabel,
            spotifyConnectEnabled = spotifyConnectEnabled,
            spotifyDisconnectEnabled = spotifyDisconnectEnabled,
            onConnectSpotify = onConnectSpotify,
            onDisconnectSpotify = onDisconnectSpotify,
            gpsReady = gpsReady,
            gpsMessage = gpsMessage,
            musicObservationEnabled = musicSelected,
            musicAccessGranted = musicAccessGranted,
            musicReflectionSharingEnabled = musicReflectionSharingSelected,
            musicReflectionSharingAvailable = reflectionRequestsAvailable,
            weatherEnabled = runPreferences?.captureWeather == true,
            songSnippetsEnabled = runPreferences?.findSongSnippets == true,
            distanceAnnouncements = runPreferences?.distanceAnnouncements != false,
            distanceAnnouncementCadence = runPreferences?.distanceAnnouncementCadence
                ?: com.runstate.mobile.settings.DistanceAnnouncementCadence.EVERY_MILE,
            onSetDistanceAnnouncements = { enabled ->
                runPreferences?.let { saved -> savePreferences(saved.copy(distanceAnnouncements = enabled)) }
            },
            onSetDistanceAnnouncementCadence = { cadence ->
                runPreferences?.let { saved -> savePreferences(saved.copy(distanceAnnouncementCadence = cadence)) }
            },
            onSetSongSnippets = { enabled ->
                runPreferences?.let { saved -> savePreferences(saved.copy(
                    findSongSnippets = enabled && saved.shareMusicInReflection)) }
            },
            onSetWeather = { enabled ->
                runPreferences?.let { saved -> savePreferences(saved.copy(captureWeather = enabled)) }
            },
            reflectionConnectionLabel = when (reflectionConnection) {
                ReflectionConnectionState.Loading -> "Loading reflection connection…"
                ReflectionConnectionState.Local -> "Computer connection selected"
                ReflectionConnectionState.NotConfigured -> "Set up reflections"
                ReflectionConnectionState.Unavailable -> "Reflection connection needs setup"
                is ReflectionConnectionState.Hosted -> "Online service selected"
            },
            demoMode = !gpsSelected,
            settingsLoading = settingsBusy || runPreferences == null && runPreferencesError == null,
            settingsError = settingsFailure,
            preferencesAvailable = runPreferences != null,
            onRetryPreferences = onRetryRunPreferences,
            actionsEnabled = !actionInFlight,
            onDismiss = {
                val saved = runPreferences
                if (!settingsBusy && saved != null) {
                    // Always confirm storage again after a failed write before permitting Start.
                    if (!saved.musicSetupComplete || settingsFailure != null) {
                        savePreferences(saved.copy(musicSetupComplete = true)) {
                            runSettingsVisible = false
                        }
                    } else runSettingsVisible = false
                } else if (!settingsBusy) runSettingsVisible = false
            },
            onRequestLocationSetup = { requestGpsPermissions() },
            onSetMusicObservation = { enabled ->
                runPreferences?.let { saved ->
                    savePreferences(saved.copy(observeMusic = enabled,
                        shareMusicInReflection = enabled && saved.shareMusicInReflection,
                        findSongSnippets = enabled && saved.findSongSnippets))
                }
            },
            onRequestMusicAccess = {
                if (!openMusicAccessSettings(context)) {
                    preferenceWriteError = "Music access settings couldn't open. Try again."
                }
            },
            onSetMusicReflectionSharing = { enabled ->
                runPreferences?.let { saved ->
                    savePreferences(saved.copy(shareMusicInReflection = enabled && saved.observeMusic,
                        findSongSnippets = enabled && saved.findSongSnippets))
                }
            },
            onSetDemoMode = { demo ->
                if (ownerToolsAvailable) {
                    previewController.stopBeforeRun()
                    mapRunId = null
                    gpsDraftSelected = !demo
                    gpsMessage = null
                }
            },
            onOpenReflectionSetup = {
                connectionError = null
                connectionDialogVisible = true
            }
        )
    }

    val decisionRunId = shortRunDecisionId
    if (decisionRunId != null && decisionRunId == activeRunId &&
        model.state == RunUiState.ActivePaused) {
        ShortRunDecisionDialog(
            busy = actionInFlight || model.actionInProgress,
            error = shortRunDecisionError,
            onKeepPaused = {
                shortRunDecisionId = null
                shortRunDecisionError = null
            },
            onSave = {
                runGuarded {
                    val owned = coordinator.journeySnapshot().admission as? RunAdmission.RunInProgress
                    if (owned?.session?.runId == decisionRunId) {
                        performAction(RunActionKind.COMPLETE)
                        if (model.state == RunUiState.Saved) {
                            shortRunDecisionId = null
                            shortRunDecisionError = null
                        } else shortRunDecisionError = "Your run couldn't save. It is still paused. Try again."
                    } else {
                        shortRunDecisionId = null
                        refresh()
                    }
                }
            },
            onDiscard = {
                runGuarded {
                    shortRunDecisionError = null
                    awaitDurable(onSuccess = {
                        shortRunDecisionId = null
                        preRunEnergy = null
                        preRunEnergyRecordedAt = null
                        runIntention = null
                        routeLabel = null
                        changeRunGoal(null)
                        runCompany = null
                        gpsMessage = null
                        gpsDraftSelected = true
                    }) { coordinator.requestDiscard(decisionRunId) }
                    if (shortRunDecisionId == decisionRunId) {
                        shortRunDecisionError = "Your run wasn't discarded. It is still paused. Try again or save it."
                    }
                }
            }
        )
    }
}

/** Keep optional voice preparation outside the large journey adapter; ownership is unchanged. */
@Composable
private fun RunVoicePreparationEffects(
    prepareRunVoice: Boolean,
    runVoiceCues: com.runstate.mobile.reflection.RunVoiceCueCache?,
    reflectionConnection: ReflectionConnectionState,
    mayFetchFixedVoice: Boolean,
    startVoiceVisible: Boolean,
    countdownTakingVoice: Boolean,
    preparedCountdownVoice: PreparedCountdownVoice<ReflectionSpeaker>?
) {
    LaunchedEffect(prepareRunVoice, runVoiceCues, reflectionConnection, mayFetchFixedVoice) {
        val cues = runVoiceCues ?: return@LaunchedEffect
        repeat(12) {
            if (!prepareRunVoice || cues.hasAll(RUN_VOICE_PREPARED_LINES)) return@LaunchedEffect
            cues.prefetch(fetchMissing = mayFetchFixedVoice)
            if (!mayFetchFixedVoice) return@LaunchedEffect
            delay(15_000L)
        }
    }
    LaunchedEffect(startVoiceVisible, countdownTakingVoice, preparedCountdownVoice) {
        val prepared = preparedCountdownVoice ?: return@LaunchedEffect
        if (startVoiceVisible) prepared.prepare() else if (!countdownTakingVoice) prepared.release()
    }
    DisposableEffect(preparedCountdownVoice) { onDispose { preparedCountdownVoice?.release() } }
}

/** Consume the saved receipt once; an interrupted receipt releases delivery without replay. */
@Composable
internal fun RunCompleteReceiptEffect(
    completedRunId: String?,
    receiptRunId: String?,
    receiptText: String?,
    startedRunId: String?,
    finishedRunId: String?,
    completionVisible: Boolean,
    speakerFactory: (Context) -> ReflectionSpeaker,
    onStarted: (String) -> Unit,
    onFinished: (String) -> Unit,
    shouldPromptEnergy: () -> Boolean = { false }
) {
    val context = LocalContext.current
    var speaker by remember { mutableStateOf<ReflectionSpeaker?>(null) }
    var activeReceiptRunId by remember { mutableStateOf<String?>(null) }
    var locallyFinishedRunId by remember { mutableStateOf<String?>(null) }
    var followupStartedRunId by remember { mutableStateOf<String?>(null) }
    val finishCallback by rememberUpdatedState(onFinished)
    val currentShouldPromptEnergy by rememberUpdatedState(shouldPromptEnergy)
    val currentCompletionVisible by rememberUpdatedState(completionVisible)

    fun finish(id: String) {
        if (locallyFinishedRunId == id) return
        locallyFinishedRunId = id
        activeReceiptRunId = null
        val finishedSpeaker = speaker
        speaker = null
        try { finishedSpeaker?.close() } catch (_: RuntimeException) {
            // The exact saved run remains usable when the platform speech service fails.
        } finally { finishCallback(id) }
    }

    DisposableEffect(Unit) {
        onDispose {
            val interruptedId = activeReceiptRunId
            if (interruptedId != null) finish(interruptedId)
            else try { speaker?.close() } catch (_: RuntimeException) { }
        }
    }
    LaunchedEffect(completedRunId, receiptRunId, receiptText, finishedRunId, completionVisible) {
        activeReceiptRunId?.takeIf { it != completedRunId }?.let(::finish)
        val pendingId = receiptRunId?.takeIf { it != finishedRunId }
        if (pendingId == null || completedRunId != pendingId) {
            try { speaker?.stop() } catch (_: RuntimeException) { }
            return@LaunchedEffect
        }
        if (!completionVisible) {
            try { speaker?.stop() } catch (_: RuntimeException) { }
            finally { finish(pendingId) }
            return@LaunchedEffect
        }
        if (startedRunId == pendingId) {
            // A restored consumed receipt was interrupted by recreation; never repeat it.
            if (activeReceiptRunId == null) finish(pendingId)
            return@LaunchedEffect
        }
        val text = receiptText ?: return@LaunchedEffect
        activeReceiptRunId = pendingId
        followupStartedRunId = null
        onStarted(pendingId)
        try {
            val activeSpeaker = speakerFactory(context).also { speaker = it }
            activeSpeaker.speakCompletionFacts(text) {
                if (activeReceiptRunId == pendingId && followupStartedRunId != pendingId) {
                    if (currentCompletionVisible && currentShouldPromptEnergy()) {
                        try {
                            followupStartedRunId = pendingId
                            // This is a separate neutral invitation, never part of the
                            // stored factual receipt or the AI reflection prompt.
                            activeSpeaker.speakReceipt(ENERGY_QUESTION_TEXT) {
                                if (activeReceiptRunId == pendingId) finish(pendingId)
                            }
                        } catch (_: RuntimeException) { finish(pendingId) }
                    } else finish(pendingId)
                }
            }
        } catch (_: RuntimeException) {
            finish(pendingId)
        }
    }
}

/** Keep speech outside the stateless screen; leaving, backgrounding or rotation closes its engine. */
@Composable
internal fun RunCompleteSpeechEffect(
    completedRunId: String?,
    eligibleRunId: String?,
    spokenRunId: String?,
    reflectionState: RunReflectionState?,
    completionVisible: Boolean,
    speakerFactory: (Context) -> ReflectionSpeaker,
    onSpoken: (String) -> Unit,
    onAudioActiveChange: (Boolean) -> Unit = {},
    onStopReady: ((() -> Unit)?) -> Unit = {},
    voicePreparation: ReflectionVoicePreparation? = null,
    preparationVisible: Boolean = completionVisible,
    onDeliveryFinished: () -> Unit = {},
    onDeliveryCancelled: () -> Unit = {}
) {
    val context = LocalContext.current
    var speaker by remember { mutableStateOf<ReflectionSpeaker?>(null) }
    var speakingRunId by remember { mutableStateOf<String?>(null) }
    var preparationRequestId by remember { mutableStateOf<String?>(null) }
    var activeAttempt by remember { mutableStateOf<Any?>(null) }
    val currentRunId by rememberUpdatedState(completedRunId)
    val currentVisible by rememberUpdatedState(completionVisible)
    val audioCallback by rememberUpdatedState(onAudioActiveChange)
    val stopReadyCallback by rememberUpdatedState(onStopReady)
    val deliveryFinishedCallback by rememberUpdatedState(onDeliveryFinished)
    val deliveryCancelledCallback by rememberUpdatedState(onDeliveryCancelled)

    fun stopAudio() {
        // Invalidate first: stop may synchronously deliver an engine completion callback.
        activeAttempt = null
        audioCallback(false)
        try { speaker?.stop() } catch (_: RuntimeException) { }
    }

    DisposableEffect(Unit) {
        stopReadyCallback(::stopAudio)
        onDispose {
            activeAttempt = null
            audioCallback(false)
            stopReadyCallback(null)
            try { speaker?.close() } catch (_: RuntimeException) { }
        }
    }
    LaunchedEffect(completedRunId, eligibleRunId, spokenRunId, voicePreparation, preparationVisible) {
        val preparation = eligibleCompletionVoicePreparation(
            completedRunId, eligibleRunId, spokenRunId, voicePreparation
        )?.takeIf { preparationVisible }
        try {
            if (preparation == null) {
                speaker?.cancelPreparation()
                preparationRequestId = null
            } else {
                val activeSpeaker = speaker ?: speakerFactory(context).also { speaker = it }
                if (preparationRequestId != preparation.requestId) activeSpeaker.cancelPreparation()
                preparationRequestId = preparation.requestId
                completedRunId?.let(activeSpeaker::bindReflectionRun)
                activeSpeaker.prepare(preparation.text)
            }
        } catch (_: RuntimeException) {
            // Optional preparation must not consume arrival speech or hide the exact saved text.
            preparationRequestId = null
            try { speaker?.cancelPreparation() } catch (_: RuntimeException) { }
        }
    }
    LaunchedEffect(completedRunId, eligibleRunId, spokenRunId, reflectionState, completionVisible) {
        if (speakingRunId != null && speakingRunId != completedRunId) {
            stopAudio()
            val oldSpeaker = speaker
            speaker = null
            speakingRunId = null
            try { oldSpeaker?.close() } catch (_: RuntimeException) { }
        }
        if (!completionVisible) {
            // Facts and intake may still own audible delivery while voice prepares silently.
            if (!preparationVisible || activeAttempt != null) stopAudio()
            return@LaunchedEffect
        }
        val exactText = readyCompletionSpeechText(
            completedRunId, eligibleRunId, spokenRunId, reflectionState
        ) ?: return@LaunchedEffect
        onSpoken(requireNotNull(completedRunId))
        speakingRunId = completedRunId
        val attempt = Any()
        activeAttempt = attempt
        audioCallback(true)
        try {
            val activeSpeaker = speaker ?: speakerFactory(context).also { speaker = it }
            val runId = completedRunId
            activeSpeaker.bindReflectionRun(runId)
            val canPlay = {
                activeAttempt === attempt && speaker === activeSpeaker &&
                    currentVisible && currentRunId == runId
            }
            val finished = {
                if (activeAttempt === attempt) {
                    activeAttempt = null
                    audioCallback(false)
                    deliveryFinishedCallback()
                }
            }
            val passage = (reflectionState as? RunReflectionState.Ready)?.passage
            if (passage != null) {
                activeSpeaker.speakWithSongPassage(exactText, passage, canPlay, finished)
            } else {
                activeSpeaker.speakWithInstrumental(exactText, canPlay, finished)
            }
        } catch (_: RuntimeException) {
            stopAudio()
            deliveryCancelledCallback()
            // Consume this arrival attempt once; a missing engine never replays on resume.
        }
    }
}

/** Keep Android/network setup and the route-loader lambda out of the near-limit journey method. */
@Composable
private fun rememberRecordedRouteLoader(
    database: RunStateDatabase,
    enabled: Boolean
): suspend (String) -> GpsRoutePreviewData {
    val context = LocalContext.current
    val analyzer = remember(context, enabled) {
        if (enabled) RecordedRouteAnalyzer(context.applicationContext) else null
    }
    return remember(database, analyzer) {
        val loader: suspend (String) -> GpsRoutePreviewData = { runId ->
            val points = database.locationDao().pointsFor(runId)
            recordedRouteDetailsFor(runId, points, analyzer)
        }
        loader
    }
}

private fun matchingReflectionState(
    state: RunReflectionState?,
    completedRunId: String?
): RunReflectionState? = state?.takeIf { current ->
    when (current) {
        is RunReflectionState.Preparing -> current.runId == completedRunId
        is RunReflectionState.Ready -> current.runId == completedRunId
        is RunReflectionState.Failed -> current.runId == completedRunId
        RunReflectionState.Idle -> false
    }
}

private fun reflectionEnergy(state: RunReflectionState?): ReflectionBranch? = when (state) {
    is RunReflectionState.Preparing -> state.energy
    is RunReflectionState.Ready -> state.energy
    is RunReflectionState.Failed -> state.energy
    else -> null
}

/** Preparing a voice never makes an old History row or another run eligible to speak. */
internal fun eligibleCompletionVoicePreparation(
    completedRunId: String?,
    eligibleRunId: String?,
    spokenRunId: String?,
    preparation: ReflectionVoicePreparation?
): ReflectionVoicePreparation? = preparation?.takeIf {
    completedRunId != null && completedRunId == eligibleRunId &&
        it.runId == completedRunId && spokenRunId != completedRunId
}

/** Speak only a newly completed run's exact selected text, once, after it becomes READY. */
internal fun readyCompletionSpeechText(
    completedRunId: String?,
    eligibleRunId: String?,
    spokenRunId: String?,
    reflectionState: RunReflectionState?
): String? {
    val ready = reflectionState as? RunReflectionState.Ready ?: return null
    return ready.text.takeIf {
        completedRunId != null && completedRunId == eligibleRunId &&
            ready.runId == completedRunId && spokenRunId != completedRunId
    }
}

private const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

/** Opens Spotify only on a deliberate tap; no account access or playback command is sent. */
internal fun openSpotify(context: Context): Boolean = try {
    context.startActivity(
        Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage("com.spotify.music")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

private fun musicListenerComponent(context: Context): ComponentName =
    ComponentName(context, RunMusicNotificationListener::class.java)

private fun hasMusicAccess(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= 27) {
        context.getSystemService(NotificationManager::class.java)
            ?.isNotificationListenerAccessGranted(musicListenerComponent(context)) == true
    } else {
        NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)
    }

private fun openMusicAccessSettings(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= 30) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(
                        Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        musicListenerComponent(context).flattenToString()
                    )
            )
            return true
        } catch (_: ActivityNotFoundException) {
            // Some Android builds omit the per-app page; use the general list below.
        } catch (_: SecurityException) {
            // The general list is still worth trying.
        }
    }
    return try {
        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
