package com.runstate.mobile.ui

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import com.runstate.mobile.R
import com.runstate.mobile.data.local.PreRunEnergy
import com.runstate.mobile.data.local.RunIntention
import com.runstate.mobile.data.local.DistanceUnit
import com.runstate.mobile.run.RunGoal
import com.runstate.mobile.settings.StartBackground
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.roundToInt
import java.time.LocalTime
import com.runstate.mobile.BuildConfig
import kotlinx.coroutines.delay

internal const val START_RUN_SCREEN_TAG = "startRunScreen"
internal const val START_RUN_BUTTON_TAG = "startRunButton"
internal const val START_RUN_MAP_START_TAG = "startMapStart"
internal const val START_HISTORY_TAG = "startHistory"
internal const val START_ENERGY_LOW_TAG = "startEnergyLow"
internal const val START_ENERGY_MODERATE_TAG = "startEnergyModerate"
internal const val START_ENERGY_HIGH_TAG = "startEnergyHigh"
internal const val START_ENERGY_SELECTED_TAG = "startEnergySelected"
internal const val START_AGENT_VISUALIZER_TAG = "startAgentVisualizer"
internal const val START_ENERGY_INTAKE_TAG = "startEnergyIntake"
internal const val START_GPS_TOGGLE_TAG = "startGpsToggle"
internal const val START_MUSIC_TOGGLE_TAG = "startMusicToggle"
internal const val START_OPEN_SPOTIFY_TAG = "startOpenSpotify"
internal const val START_MUSIC_ARTWORK_TAG = "startMusicArtwork"
internal const val START_OPEN_SHOES_TAG = "startOpenShoes"
internal const val START_MUSIC_SHARING_TOGGLE_TAG = "startMusicSharingToggle"
internal const val START_REFLECTION_SETUP_TAG = "startReflectionSetup"
internal const val START_RUN_SETTINGS_TAG = "startRunSettings"
internal const val START_RUN_STATUS_TAG = "startRunStatus"
internal const val START_RUN_LABEL_TAG = "startRunLabel"
internal const val START_RUN_UPPER_CONTENT_TAG = "startRunUpperContent"
internal const val START_RUN_FALLBACK_SCROLL_TAG = "startRunFallbackScroll"
internal const val START_AGENT_CARD_TAG = "startAgentCard"
internal const val START_GREETING_TAG = "startGreeting"
internal const val START_UTILITY_ACTIONS_TAG = "startUtilityActions"
internal const val START_ENERGY_CHOICES_TAG = "startEnergyChoices"
internal const val START_ENERGY_CUE_TAG = "startEnergyCue"
internal const val START_ENERGY_PROMPT_TAG = "startEnergyPrompt"
internal const val START_ENERGY_PROMPT_PILL_TAG = "startEnergyPromptPill"
internal const val START_ENERGY_PROMPT_WORD_TAG = "startEnergyPromptWord"
internal const val START_RUN_PLAN_TAG = "startRunPlan"
internal const val START_RUN_GOAL_TAG = "startRunGoal"
internal const val START_RUN_TAB_TAG = "startRunTab"
internal const val START_RUN_PLAN_SHEET_TAG = "startRunPlanSheet"
internal const val START_RUN_INTENTION_TAG_PREFIX = "startRunIntention:"
internal const val START_RUN_ROUTE_LABEL_TAG = "startRunRouteLabel"
internal const val START_RUN_PLAN_SAVE_TAG = "startRunPlanSave"
internal const val START_FOOTER_TAG = "startFooter"
internal const val START_MAP_STATUS_TAG = "startMapStatus"
internal const val START_MAP_LOCATION_ACCESS_TAG = "startMapLocationAccess"
internal const val REFLECTION_CONNECTION_DIALOG_TAG = "reflectionConnectionDialog"
internal const val REFLECTION_CONNECTION_ADDRESS_TAG = "reflectionConnectionAddress"
internal const val REFLECTION_CONNECTION_CODE_TAG = "reflectionConnectionCode"
internal const val REFLECTION_CONNECTION_SAVE_TAG = "reflectionConnectionSave"
internal const val REFLECTION_CONNECTION_CLEAR_TAG = "reflectionConnectionClear"
private val StartInk = Color(0xFF293326)
private val StartForest = Color(0xFF2D3827)
private val StartForestDeep = Color(0xFF1D261B)
private val StartLime = Color(0xFFB8D442)
internal val StartNavigationBackground = Color.White
private val StartCream = Color(0xFFF9FAF5)

@OptIn(ExperimentalTextApi::class)
private val StartWelcomeFont = FontFamily(
    *listOf(400, 600, 700, 800).map { weight ->
        Font(R.font.nunito_sans_variable, weight = FontWeight(weight),
            variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
    }.toTypedArray()
)

/** A visual hand-off only: the actual draft choice is owned by the parent immediately on tap. */
private data class EnergyIntake(
    val energy: PreRunEnergy,
    val tiles: Map<PreRunEnergy, Rect>,
    val target: Offset
)

private val StartEnergyLevels = listOf(PreRunEnergy.LOW, PreRunEnergy.MODERATE, PreRunEnergy.HIGH)
internal const val START_ENERGY_ENTRY_DURATION_MS = 920
private val EnergyEntryEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val IntakeMarkEase = CubicBezierEasing(0.32f, 0.72f, 0.3f, 1f)
private val IntakeMergeEase = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
private val IntakeTravelEase = CubicBezierEasing(0.5f, 0.02f, 0.28f, 1f)
private val IntakeFadeEase = CubicBezierEasing(0.4f, 0f, 1f, 1f)

/**
 * The original illustrated Start foundation remains explicit. The journey owner opens the
 * separate live map only after its action is tapped; viewing a map never starts a recorded run.
 * Only choices backed by the current run flow receive click handlers.
 */
@Composable
internal fun StartRunScreen(
    selectedPreRunEnergy: PreRunEnergy?,
    onSelectPreRunEnergy: (PreRunEnergy?) -> Unit,
    onStart: () -> Unit,
    actionsEnabled: Boolean,
    onViewHistory: () -> Unit,
    showHistory: Boolean,
    gpsSelected: Boolean = true,
    gpsMessage: String? = null,
    musicSelected: Boolean = false,
    musicAccessGranted: Boolean = false,
    modifier: Modifier = Modifier,
    onOpenRunSettings: () -> Unit = {},
    runnerName: String? = null,
    gpsReady: Boolean = false,
    gpsStatusText: String? = null,
    setupLoading: Boolean = false,
    reflectionSetupRequired: Boolean = false,
    liveMapBackground: Boolean = false,
    liveMapStatus: String? = null,
    onRequestMapLocation: (() -> Unit)? = null,
    onOpenMap: (() -> Unit)? = null,
    onOpenSpotify: () -> Unit = {},
    onConnectSpotify: () -> Unit = {},
    musicConnected: Boolean = false,
    musicConnecting: Boolean = false,
    musicConnectionAvailable: Boolean = true,
    selectedShoe: ShoePairDisplay? = null,
    onOpenShoes: () -> Unit = {},
    selectedRunIntention: RunIntention? = null,
    routeLabel: String? = null,
    onRunContextChanged: (RunIntention?, String?) -> Unit = { _, _ -> },
    showRunStyleContext: Boolean = false,
    startBackground: StartBackground = StartBackground.HERMANN_PARK,
    selectedRunGoal: RunGoal? = null,
    goalDistanceUnit: DistanceUnit = DistanceUnit.MILES,
    onRunGoalChanged: (RunGoal?) -> Unit = {},
    trailLocation: com.runstate.mobile.trails.TrailCoordinate? = null
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    var lifecycleStarted by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    var animationsEnabled by remember(view) { mutableStateOf(ValueAnimator.areAnimatorsEnabled()) }
    var rootBounds by remember { mutableStateOf<Rect?>(null) }
    var ringBounds by remember { mutableStateOf<Rect?>(null) }
    val tileBounds = remember { mutableStateMapOf<PreRunEnergy, Rect>() }
    var intake by remember { mutableStateOf<EnergyIntake?>(null) }
    // A restored former Plan sheet must not become an open Goal editor after this update.
    var runGoalOpen by key("run-goal-editor") { rememberSaveable { mutableStateOf(false) } }
    var runStyleContextOpen by key("runstyle-context-editor") {
        rememberSaveable { mutableStateOf(false) }
    }
    var goalEditorUnit by rememberSaveable(goalDistanceUnit) { mutableStateOf(goalDistanceUnit) }
    var trailsOpen by rememberSaveable { mutableStateOf(false) }
    var exploredTrailId by rememberSaveable { mutableStateOf<String?>(null) }
    val trailBrowserAvailable = !liveMapBackground
    // Resolve local time again on return and each minute while Start remains visible.
    var greetingHour by remember { mutableIntStateOf(LocalTime.now().hour) }
    val intakeTime = remember { Animatable(0f) }
    var energyEntryPlayed by rememberSaveable { mutableStateOf(false) }
    val energyEntryTime = remember {
        Animatable(if (energyEntryPlayed || selectedPreRunEnergy != null || !animationsEnabled)
            START_ENERGY_ENTRY_DURATION_MS.toFloat() else 0f)
    }
    DisposableEffect(lifecycle, view) {
        val observer = LifecycleEventObserver { _, event ->
            lifecycleStarted = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            animationsEnabled = ValueAnimator.areAnimatorsEnabled()
            if (event == Lifecycle.Event.ON_PAUSE || !lifecycleStarted) intake = null
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val energyEntryLaidOut = rootBounds?.let { it.width > 0f && it.height > 0f } == true
    // Scaffold/window insets can settle after the first Start frame. Wait for layout once,
    // but do not cancel an entrance already in flight when its rectangle/density changes.
    LaunchedEffect(lifecycleStarted, animationsEnabled, selectedPreRunEnergy, energyEntryLaidOut) {
        if (energyEntryTime.value >= START_ENERGY_ENTRY_DURATION_MS) return@LaunchedEffect
        if (!energyEntryLaidOut) return@LaunchedEffect
        // Returning from the background or restoring the screen must not replay the entrance.
        if (energyEntryPlayed || selectedPreRunEnergy != null || !animationsEnabled) {
            energyEntryTime.snapTo(START_ENERGY_ENTRY_DURATION_MS.toFloat())
        } else if (lifecycleStarted) {
            energyEntryPlayed = true
            energyEntryTime.animateTo(START_ENERGY_ENTRY_DURATION_MS.toFloat(),
                tween(START_ENERGY_ENTRY_DURATION_MS, easing = LinearEasing))
        }
    }
    LaunchedEffect(intake, selectedPreRunEnergy, lifecycleStarted, animationsEnabled) {
        val current = intake ?: return@LaunchedEffect
        if (!lifecycleStarted || !animationsEnabled || selectedPreRunEnergy != current.energy) {
            intake = null
            return@LaunchedEffect
        }
        intakeTime.snapTo(0f)
        intakeTime.animateTo(1630f, tween(1630, easing = LinearEasing))
        if (intake === current) intake = null
    }
    val ringVisible = rootBounds?.let { viewport -> ringBounds?.overlaps(viewport) } == true
    val ringPhase = rememberRunAgentPhase(lifecycleStarted && animationsEnabled && ringVisible)
    LaunchedEffect(lifecycleStarted) {
        while (lifecycleStarted) {
            greetingHour = LocalTime.now().hour
            delay(60_000L)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag(START_RUN_SCREEN_TAG)
            .onGloballyPositioned { coordinates ->
                val bounds = coordinates.boundsInRoot()
                if (rootBounds != null && rootBounds != bounds) intake = null
                rootBounds = bounds
            }
    ) {
        val maximumRingSize = 264.dp.coerceAtMost(maxWidth - 96.dp)
        val energyEntryDistancePx = with(LocalDensity.current) { maxWidth.toPx() }
        val wholeStackScroll = rememberScrollState()
        val gpsStatus = when {
            setupLoading -> "Loading run preferences…"
            !gpsSelected -> "Sample demo · simulated distance"
            gpsStatusText.equals("GPS ready", ignoreCase = true) -> "GPS Ready"
            gpsStatusText != null -> gpsStatusText
            gpsReady -> "GPS connecting…"
            else -> "Location setup on Start"
        }
        if (!liveMapBackground) {
            AssemblyAtmosphere(day = true, modifier = Modifier.fillMaxSize())
        }
        Column(Modifier.fillMaxSize()) {
            // One scroll surface keeps all controls reachable at large text/short heights.
            // The five destinations stay in their own fixed space below it.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val contentHeight = maxHeight
                // This is the space left AFTER navigation and the caller's system insets.
                // Compress illustration and gaps first; never override the user's text size.
                val room = ((contentHeight - 520.dp) / 280.dp).coerceIn(0f, 1f)
                fun fitted(compact: Dp, full: Dp) = compact + (full - compact) * room
                StartWelcomeBody(
                    modifier = Modifier.fillMaxWidth()
                        .testTag(START_RUN_FALLBACK_SCROLL_TAG)
                        .verticalScroll(wholeStackScroll)
                        .heightIn(min = contentHeight)
                        .padding(horizontal = 20.dp)
                        .padding(top = fitted(8.dp, 16.dp), bottom = 4.dp),
                    maximumRingSize = maximumRingSize,
                    welcomeGap = fitted(4.dp, 6.dp),
                    footerGap = fitted(8.dp, 12.dp)
                ) {
                    Column(Modifier.fillMaxWidth().testTag(START_RUN_UPPER_CONTENT_TAG)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Image(painterResource(R.drawable.start_runstate_wordmark),
                                contentDescription = "RunState", contentScale = ContentScale.Fit,
                                modifier = Modifier.width(140.dp).height(30.dp))
                            Text(gpsStatus, color = StartInk.copy(alpha = .76f),
                                fontFamily = StartWelcomeFont, fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.End,
                                modifier = Modifier.weight(1f).testTag(START_RUN_STATUS_TAG))
                        }
                        if (trailBrowserAvailable) {
                            Spacer(Modifier.height(fitted(8.dp, 16.dp)))
                            ExploreTrailsCard(
                                enabled = actionsEnabled && !setupLoading,
                                imageSize = fitted(48.dp, 96.dp),
                                contentPadding = fitted(10.dp, 14.dp),
                                itemGap = fitted(10.dp, 16.dp),
                                onClick = { exploredTrailId = null; trailsOpen = true }
                            )
                        }
                        StartSetupNotices(
                            onOpenRunSettings = onOpenRunSettings,
                            actionsEnabled = actionsEnabled,
                            setupLoading = setupLoading,
                            musicAccessNeeded = musicSelected && !musicAccessGranted,
                            reflectionSetupRequired = reflectionSetupRequired,
                            gpsMessage = gpsMessage
                        )
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        StartWelcomeVisualizer(
                            selectedEnergy = selectedPreRunEnergy,
                            ringSize = maxHeight,
                            phase = ringPhase,
                            intakeTime = { if (intake != null) intakeTime.value else null },
                            ringModifier = Modifier.onGloballyPositioned { coordinates ->
                                val bounds = coordinates.boundsInRoot()
                                if (ringBounds != null && ringBounds != bounds) intake = null
                                ringBounds = bounds
                            },
                            onOpenSpotify = onOpenSpotify,
                            onConnectSpotify = onConnectSpotify,
                            musicConnected = musicConnected,
                            musicConnecting = musicConnecting,
                            musicEnabled = actionsEnabled && !setupLoading && !musicConnecting &&
                                (musicConnected || musicConnectionAvailable)
                        )
                    }
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = startGreeting(greetingHour, runnerName, BuildConfig.OWNER_TOOLS_ENABLED),
                            color = StartInk, fontSize = 28.sp, lineHeight = 34.sp,
                            fontFamily = StartWelcomeFont,
                            fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().testTag(START_GREETING_TAG)
                        )
                        Spacer(Modifier.height(2.dp))
                        Text("How’s your energy today?", color = StartInk.copy(alpha = 0.68f),
                            fontFamily = StartWelcomeFont,
                            fontSize = 17.sp, lineHeight = 23.sp, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().testTag(START_ENERGY_PROMPT_TAG)
                                .graphicsLayer { alpha = if (selectedPreRunEnergy == null) 1f else 0f }
                                .clearAndSetSemantics {
                                    if (selectedPreRunEnergy == null)
                                        contentDescription = "How’s your energy today? Optional"
                                })
                        Spacer(Modifier.height(fitted(8.dp, 16.dp)))
                        PreRunEnergyChoices(
                            selected = selectedPreRunEnergy,
                            onSelect = selection@{ energy ->
                                // Keep the real value synchronous, even if Start is tapped before arrival.
                                if (energy != null && (selectedPreRunEnergy != null || intake != null)) {
                                    return@selection
                                }
                                if (energy == null) {
                                    intake = null
                                } else if (selectedPreRunEnergy == null && intake == null) {
                                    val root = rootBounds
                                    val ring = ringBounds
                                    val allTiles = StartEnergyLevels.associateWith { tileBounds[it] }
                                    // An early tap still answers immediately; never fly a copy from an
                                    // unsettled entrance position or hold up the runner's Start action.
                                    if (energyEntryTime.value >= START_ENERGY_ENTRY_DURATION_MS &&
                                        lifecycleStarted && animationsEnabled && ringVisible && root != null &&
                                        ring != null && allTiles.values.all { it != null && it.width > 0f && it.height > 0f }) {
                                        intake = EnergyIntake(
                                            energy,
                                            allTiles.mapValues { (_, bounds) -> bounds!!.translate(-root.topLeft) },
                                            ring.center - root.topLeft
                                        )
                                    }
                                }
                                onSelectPreRunEnergy(energy)
                            },
                            enabled = actionsEnabled,
                            intake = intake,
                            intakeTime = { intakeTime.value },
                            entryTime = { energyEntryTime.value },
                            entryDistancePx = energyEntryDistancePx,
                            onTileBounds = { energy, bounds ->
                                if (tileBounds[energy] != null && tileBounds[energy] != bounds) intake = null
                                tileBounds[energy] = bounds
                            }
                        )
                    }
                    StartFooter(
                        onStart = onStart,
                        enabled = actionsEnabled && !setupLoading,
                        gpsSelected = gpsSelected,
                        energySelected = selectedPreRunEnergy != null,
                        phase = ringPhase,
                        entryTime = { energyEntryTime.value },
                        dialTargetSize = fitted(112.dp, 140.dp)
                    )
                }
            }
            StartBottomNavigation(
                selectedShoe = selectedShoe,
                onOpenShoes = onOpenShoes,
                onViewHistory = onViewHistory,
                showHistory = showHistory,
                onOpenRunSettings = onOpenRunSettings,
                onOpenGoal = { runGoalOpen = true },
                goalState = selectedRunGoal?.let { runGoalLabel(it, goalEditorUnit) } ?: "No goal selected",
                showRunStyleContext = showRunStyleContext,
                onOpenRunStyleContext = { runStyleContextOpen = true },
                runStyleContextState = listOfNotNull(
                    selectedRunIntention?.startLabel(),
                    routeLabel?.trim()?.takeIf { it.isNotEmpty() }
                ).joinToString(" · ").ifEmpty { "No context selected" },
                actionsEnabled = actionsEnabled,
                setupLoading = setupLoading,
                musicStatus = when {
                    !musicSelected -> "Music observation off"
                    !musicAccessGranted -> "Music observation needs access"
                    else -> "Music observation on"
                },
                reflectionSetupRequired = reflectionSetupRequired
            )
        }

        intake?.let { current ->
            EnergyIntakeOverlay(current, time = { intakeTime.value })
        }
    }
    if (trailsOpen && trailBrowserAvailable) {
        TrailBrowserSheet(
            initialTrailId = exploredTrailId,
            location = trailLocation,
            onRequestLocation = onRequestMapLocation,
            distanceUnit = goalDistanceUnit,
            enabled = actionsEnabled && !setupLoading,
            onDismiss = { trailsOpen = false }
        )
    }
    if (runGoalOpen) {
        RunGoalSheet(
            selectedGoal = selectedRunGoal,
            distanceUnit = goalEditorUnit,
            enabled = actionsEnabled && !setupLoading,
            onDismiss = { runGoalOpen = false },
            onSave = { goal ->
                onRunGoalChanged(goal)
                runGoalOpen = false
            },
            onDistanceUnitChanged = { goalEditorUnit = it }
        )
    }
    if (runStyleContextOpen && showRunStyleContext) {
        RunPlanSheet(
            selectedIntention = selectedRunIntention,
            routeLabel = routeLabel,
            enabled = actionsEnabled && !setupLoading,
            onDismiss = { runStyleContextOpen = false },
            onSave = { intention, label ->
                onRunContextChanged(intention, label)
                runStyleContextOpen = false
            }
        )
    }
}

/**
 * Reserve the actual measured text, Energy and Start controls before sizing the illustration.
 * Measuring avoids guesses about wrapped greetings, setup notices, or accessibility text. If
 * those plus the smallest illustration cannot fit, the enclosing scroll surface keeps them all.
 */
@Composable
private fun StartWelcomeBody(
    maximumRingSize: Dp,
    welcomeGap: Dp,
    footerGap: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val natural = constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
        val upper = measurables[0].measure(natural)
        val welcome = measurables[2].measure(natural)
        val footer = measurables[3].measure(natural)
        val welcomeGapPx = welcomeGap.roundToPx()
        val footerGapPx = footerGap.roundToPx()
        val reservedHeight = upper.height + welcome.height + footer.height + welcomeGapPx + footerGapPx
        val maximumRingPx = maximumRingSize.roundToPx()
        val ringHeight = (constraints.minHeight - reservedHeight)
            .coerceIn(96.dp.roundToPx().coerceAtMost(maximumRingPx), maximumRingPx)
        val ring = measurables[1].measure(natural.copy(minHeight = ringHeight, maxHeight = ringHeight))
        layout(constraints.maxWidth, (reservedHeight + ring.height).coerceAtLeast(constraints.minHeight)) {
            upper.placeRelative(0, 0)
            ring.placeRelative(0, upper.height)
            val welcomeTop = upper.height + ring.height + welcomeGapPx
            welcome.placeRelative(0, welcomeTop)
            footer.placeRelative(0, welcomeTop + welcome.height + footerGapPx)
        }
    }
}

private fun RunIntention.startLabel(): String = when (this) {
    RunIntention.KEEP_EASY -> "Keep it easy"
    RunIntention.STEADY -> "Steady"
    RunIntention.HARD_EFFORT -> "Hard effort"
}

/** Reused only by the owner RunStyle trial; public Goal navigation remains unchanged. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RunPlanSheet(
    selectedIntention: RunIntention?,
    routeLabel: String?,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onSave: (RunIntention?, String?) -> Unit
) {
    var intention by rememberSaveable { mutableStateOf(selectedIntention) }
    var route by rememberSaveable { mutableStateOf(routeLabel.orEmpty()) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = StartCream,
        modifier = Modifier.testTag(START_RUN_PLAN_SHEET_TAG)
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("RunStyle context", color = StartInk, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            Text("What kind of run are you setting out to do?", color = StartForest,
                fontSize = 14.sp, lineHeight = 21.sp)
            (listOf<RunIntention?>(null) + RunIntention.entries).forEach { choice ->
                OutlinedButton(
                    onClick = { intention = choice },
                    enabled = enabled,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = StartInk,
                        containerColor = if (intention == choice) Color(0xFFE5EAD7) else Color.Transparent
                    ),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .testTag(START_RUN_INTENTION_TAG_PREFIX + (choice?.name ?: "NONE"))
                        .semantics { selected = intention == choice }
                ) {
                    Text(choice?.startLabel() ?: "No intention",
                        fontWeight = if (intention == choice) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
            OutlinedTextField(
                value = route,
                onValueChange = { if (it.length <= 80) route = it },
                enabled = enabled,
                label = { Text("Familiar route") },
                placeholder = { Text("e.g. Park loop") },
                supportingText = { Text("Use the same name for the same route.") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag(START_RUN_ROUTE_LABEL_TAG)
            )
            TextButton(onClick = { onSave(intention, route.trim().takeIf { it.isNotEmpty() }) },
                enabled = enabled,
                modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)
                    .testTag(START_RUN_PLAN_SAVE_TAG)) { Text("Save context", color = StartForestDeep) }
        }
    }
}

@Composable
private fun StartBottomNavigation(
    selectedShoe: ShoePairDisplay?,
    onOpenShoes: () -> Unit,
    onViewHistory: () -> Unit,
    showHistory: Boolean,
    onOpenRunSettings: () -> Unit,
    onOpenGoal: () -> Unit,
    goalState: String,
    showRunStyleContext: Boolean,
    onOpenRunStyleContext: () -> Unit,
    runStyleContextState: String,
    actionsEnabled: Boolean,
    setupLoading: Boolean,
    musicStatus: String,
    reflectionSetupRequired: Boolean
) {
    Column(Modifier.fillMaxWidth().background(StartNavigationBackground)) {
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(StartInk.copy(alpha = 0.10f)))
        val settingsState = buildList {
            add(musicStatus)
            if (setupLoading) add("Loading run preferences")
            if (reflectionSetupRequired) add("Reflection setup required")
        }.joinToString(". ")
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)
                .padding(horizontal = 6.dp).testTag(START_UTILITY_ACTIONS_TAG),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val actionModifier = Modifier.weight(1f).fillMaxHeight()
            StartUtilityButton("Shoes", StartUtilityIcon.SHOES, onOpenShoes,
                enabled = actionsEnabled && !setupLoading,
                modifier = actionModifier.testTag(START_OPEN_SHOES_TAG),
                accessibilityLabel = "Choose shoes",
                actionState = selectedShoe?.let { "${it.fullName}, ${it.mileageLabel}" } ?: "No shoes selected")
            StartUtilityButton("Goal", StartUtilityIcon.GOAL, onOpenGoal,
                enabled = actionsEnabled && !setupLoading,
                modifier = actionModifier.testTag(START_RUN_GOAL_TAG),
                accessibilityLabel = "Set a goal", actionState = goalState)
            if (showRunStyleContext) {
                StartUtilityButton("RunStyle", StartUtilityIcon.PLAN, onOpenRunStyleContext,
                    enabled = actionsEnabled && !setupLoading,
                    modifier = actionModifier.testTag(START_RUN_PLAN_TAG),
                    accessibilityLabel = "Set RunStyle context", actionState = runStyleContextState)
            } else {
                // This identifies the current screen. Only the large Start dial can start a run.
                StartUtilityButton("Run", StartUtilityIcon.RUN, {}, enabled = actionsEnabled,
                    modifier = actionModifier.testTag(START_RUN_TAB_TAG),
                    accessibilityLabel = "Run", currentScreen = true)
            }
            StartUtilityButton("Settings", StartUtilityIcon.SETTINGS, onOpenRunSettings,
                enabled = actionsEnabled && !setupLoading,
                modifier = actionModifier.testTag(START_RUN_SETTINGS_TAG),
                accessibilityLabel = "Run settings", actionState = settingsState)
            StartUtilityButton("Activity", StartUtilityIcon.ACTIVITY, onViewHistory,
                enabled = actionsEnabled && showHistory,
                modifier = actionModifier.testTag(START_HISTORY_TAG),
                accessibilityLabel = "Log History")
        }
    }
}

@Composable
private fun StartSetupNotices(
    onOpenRunSettings: () -> Unit,
    actionsEnabled: Boolean,
    setupLoading: Boolean,
    musicAccessNeeded: Boolean,
    reflectionSetupRequired: Boolean,
    gpsMessage: String?
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        if (!setupLoading) {
            // Keep exceptional setup actions reachable outside the clean Agent card.
            if (musicAccessNeeded) {
                StartSetupNotice("Music observation needs access", onOpenRunSettings, actionsEnabled)
            }
            if (reflectionSetupRequired) {
                StartSetupNotice("Set up reflections in Run settings", onOpenRunSettings, actionsEnabled)
            }
            if (!gpsMessage.isNullOrBlank()) {
                StartSetupNotice(gpsMessage, onOpenRunSettings, actionsEnabled)
            }
        }
    }
}

@Composable
private fun StartSetupNotice(text: String, onClick: () -> Unit, enabled: Boolean) {
    TextButton(onClick = onClick, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(text, color = StartInk, fontSize = 11.sp, lineHeight = 16.sp,
            modifier = Modifier.fillMaxWidth())
    }
}

// Map and Settings use unmodified Google Material Design outlined 24px icon paths.
// Copyright 2014 Google Inc. All Rights Reserved.
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use these icon paths except in compliance with the License.
// You may obtain a copy at https://www.apache.org/licenses/LICENSE-2.0.
// Unless required by applicable law or agreed to in writing, these paths are
// distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
// either express or implied. See the License for the specific language governing
// permissions and limitations under the License.
// https://github.com/google/material-design-icons/blob/master/src/maps/map/materialiconsoutlined/24px.svg
// https://github.com/google/material-design-icons/blob/master/src/action/settings/materialiconsoutlined/24px.svg
private enum class StartUtilityIcon(val pathData: String? = null) {
    MAP("M20.5 3l-.16.03L15 5.1 9 3 3.36 4.9c-.21.07-.36.25-.36.48V20.5c0 .28.22.5.5.5l.16-.03L9 18.9l6 2.1 5.64-1.9c.21-.07.36-.25.36-.48V3.5c0-.28-.22-.5-.5-.5zM10 5.47l4 1.4v11.66l-4-1.4V5.47zm-5 .99l3-1.01v11.7l-3 1.16V6.46zm14 11.08l-3 1.01V6.86l3-1.16v11.84z"),
    PLAN, GOAL, RUN, ACTIVITY, SHOES,
    SETTINGS("M19.43 12.98c.04-.32.07-.64.07-.98 0-.34-.03-.66-.07-.98l2.11-1.65c.19-.15.24-.42.12-.64l-2-3.46c-.09-.16-.26-.25-.44-.25-.06 0-.12.01-.17.03l-2.49 1c-.52-.4-1.08-.73-1.69-.98l-.38-2.65C14.46 2.18 14.25 2 14 2h-4c-.25 0-.46.18-.49.42l-.38 2.65c-.61.25-1.17.59-1.69.98l-2.49-1c-.06-.02-.12-.03-.18-.03-.17 0-.34.09-.43.25l-2 3.46c-.13.22-.07.49.12.64l2.11 1.65c-.04.32-.07.65-.07.98 0 .33.03.66.07.98l-2.11 1.65c-.19.15-.24.42-.12.64l2 3.46c.09.16.26.25.44.25.06 0 .12-.01.17-.03l2.49-1c.52.4 1.08.73 1.69.98l.38 2.65c.03.24.24.42.49.42h4c.25 0 .46-.18.49-.42l.38-2.65c.61-.25 1.17-.59 1.69-.98l2.49 1c.06.02.12.03.18.03.17 0 .34-.09.43-.25l2-3.46c.12-.22.07-.49-.12-.64l-2.11-1.65zm-1.98-1.71c.04.31.05.52.05.73 0 .21-.02.43-.05.73l-.14 1.13.89.7 1.08.84-.7 1.21-1.27-.51-1.04-.42-.9.68c-.43.32-.84.56-1.25.73l-1.06.43-.16 1.13-.2 1.35h-1.4l-.19-1.35-.16-1.13-1.06-.43c-.43-.18-.83-.41-1.23-.71l-.91-.7-1.06.43-1.27.51-.7-1.21 1.08-.84.89-.7-.14-1.13c-.03-.31-.05-.54-.05-.74s.02-.43.05-.73l.14-1.13-.89-.7-1.08-.84.7-1.21 1.27.51 1.04.42.9-.68c.43-.32.84-.56 1.25-.73l1.06-.43.16-1.13.2-1.35h1.39l.19 1.35.16 1.13 1.06.43c.43.18.83.41 1.23.71l.91.7 1.06-.43 1.27-.51.7 1.21-1.07.85-.89.7.14 1.13zM12 8c-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4-1.79-4-4-4zm0 6c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2z")
}

@Composable
private fun StartUtilityButton(
    label: String,
    icon: StartUtilityIcon,
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    accessibilityLabel: String = label,
    actionState: String? = null,
    currentScreen: Boolean = false
) {
    val ink = StartForestDeep.copy(alpha = when {
        !enabled -> 0.38f
        currentScreen -> 1f
        else -> 0.66f
    })
    val image = remember(icon) {
        icon.pathData?.let { data ->
            ImageVector.Builder(name = "Material${icon.name}", defaultWidth = 24.dp, defaultHeight = 24.dp,
                viewportWidth = 24f, viewportHeight = 24f)
                .addPath(pathData = PathParser().parsePathString(data).toNodes(), fill = SolidColor(Color.Black))
                .build()
        }
    }
    Column(modifier.widthIn(min = 48.dp).heightIn(min = 64.dp)
        .clip(RoundedCornerShape(8.dp))
        .clickable(enabled = enabled, role = if (currentScreen) Role.Tab else Role.Button, onClick = onClick)
        .semantics(mergeDescendants = true) {
            contentDescription = accessibilityLabel
            if (actionState != null) stateDescription = actionState
            if (currentScreen) selected = true
        }
        .padding(horizontal = 2.dp).padding(top = 9.dp, bottom = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
        if (image != null) {
            Image(imageVector = image, contentDescription = null, colorFilter = ColorFilter.tint(ink),
                modifier = Modifier.size(25.dp))
        } else {
            StartNavigationSymbol(icon, ink, Modifier.size(25.dp))
        }
        Text(label, color = ink, fontSize = 11.sp, lineHeight = 14.sp,
            fontWeight = if (currentScreen) FontWeight.Bold else FontWeight.Normal,
            textAlign = TextAlign.Center, maxLines = 2,
            modifier = Modifier.clearAndSetSemantics { })
    }
}

/** Original line drawings for the three new navigation actions. */
@Composable
private fun StartNavigationSymbol(icon: StartUtilityIcon, ink: Color, modifier: Modifier) {
    Canvas(modifier) {
        val unit = size.minDimension / 24f
        val stroke = 1.7f * unit
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(ink, Offset(x1 * unit, y1 * unit), Offset(x2 * unit, y2 * unit),
                strokeWidth = stroke, cap = StrokeCap.Round)
        fun box(x: Float, y: Float, width: Float, height: Float) =
            drawRect(ink, Offset(x * unit, y * unit), Size(width * unit, height * unit),
                style = Stroke(stroke))
        when (icon) {
            StartUtilityIcon.SHOES -> {
                val outline = Path().apply {
                    moveTo(3f * unit, 7f * unit)
                    lineTo(6f * unit, 9f * unit)
                    lineTo(10f * unit, 8f * unit)
                    lineTo(14f * unit, 13f * unit)
                    lineTo(20f * unit, 15f * unit)
                    quadraticTo(22f * unit, 16f * unit, 21f * unit, 19f * unit)
                    lineTo(3f * unit, 19f * unit)
                    close()
                }
                drawPath(outline, ink, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                line(3f, 16f, 20f, 17f)
                line(10f, 10f, 8f, 12f)
                line(12f, 12f, 10f, 14f)
            }
            StartUtilityIcon.GOAL -> {
                drawCircle(ink, 8f * unit, Offset(11f * unit, 13f * unit), style = Stroke(stroke))
                drawCircle(ink, 4f * unit, Offset(11f * unit, 13f * unit), style = Stroke(stroke))
                line(11f, 13f, 21f, 3f)
                line(16f, 3f, 21f, 3f)
                line(21f, 3f, 21f, 8f)
            }
            StartUtilityIcon.PLAN -> {
                box(5f, 5f, 14f, 16f)
                drawRect(StartNavigationBackground, Offset(8f * unit, 3f * unit), Size(8f * unit, 4f * unit))
                box(8f, 3f, 8f, 4f)
                line(8f, 13f, 11f, 16f)
                line(11f, 16f, 16f, 11f)
            }
            StartUtilityIcon.RUN -> {
                drawCircle(ink, 2.1f * unit, Offset(15.5f * unit, 3.5f * unit))
                line(13f, 7f, 10.5f, 13f)
                line(13f, 7f, 8.5f, 8f)
                line(8.5f, 8f, 6f, 11f)
                line(13f, 7f, 16f, 10.5f)
                line(16f, 10.5f, 20f, 10.5f)
                line(10.5f, 13f, 15f, 16f)
                line(15f, 16f, 14f, 21f)
                line(10.5f, 13f, 7f, 18f)
                line(7f, 18f, 3f, 20f)
            }
            StartUtilityIcon.ACTIVITY -> {
                box(3f, 14f, 5f, 7f)
                box(8f, 9f, 5f, 12f)
                box(13f, 3f, 5f, 18f)
            }
            else -> Unit
        }
    }
}

/** Original, decorative branch silhouettes; they contain no map or location information. */
@Composable
internal fun RunMapTreeShadows(modifier: Modifier = Modifier) {
    Canvas(modifier.blur(8.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
        .clearAndSetSemantics { }) {
        val branchSize = size.width.coerceAtMost(520.dp.toPx())
        val shadow = Color(0xFF55736B).copy(alpha = 0.26f)
        fun androidx.compose.ui.graphics.drawscope.DrawScope.branch() {
            val stem = Path().apply {
                moveTo(-0.08f * branchSize, 0.01f * branchSize)
                cubicTo(0.04f * branchSize, 0.07f * branchSize,
                    0.28f * branchSize, 0.11f * branchSize,
                    0.49f * branchSize, 0.29f * branchSize)
            }
            drawPath(stem, shadow.copy(alpha = 0.12f), style = Stroke(0.011f * branchSize,
                cap = StrokeCap.Round))
            val leaves = listOf(
                Triple(0.03f, 0.05f, -66f), Triple(0.09f, 0.08f, 28f),
                Triple(0.17f, 0.1f, -42f), Triple(0.22f, 0.13f, 48f),
                Triple(0.3f, 0.16f, -30f), Triple(0.36f, 0.2f, 62f),
                Triple(0.43f, 0.24f, -22f)
            )
            leaves.forEachIndexed { index, (x, y, angle) ->
                withTransform({
                    translate(x * branchSize, y * branchSize)
                    rotate(angle, pivot = Offset.Zero)
                }) {
                    val length = branchSize * (if (index % 2 == 0) 0.17f else 0.14f)
                    val breadth = length * 0.38f
                    val leaf = Path().apply {
                        moveTo(0f, 0f)
                        cubicTo(length * 0.28f, -breadth, length * 0.82f, -breadth * 0.55f,
                            length, 0f)
                        cubicTo(length * 0.7f, breadth * 0.8f, length * 0.25f, breadth * 0.7f,
                            0f, 0f)
                        close()
                    }
                    drawPath(leaf, shadow)
                }
            }
        }
        branch()
        withTransform({
            translate(size.width, size.height)
            rotate(180f, pivot = Offset.Zero)
        }) { branch() }
    }
}

/** The private access code stays out of saved UI state and the dialog disallows screenshots. */
@Composable
internal fun ReflectionConnectionDialog(
    initialEndpoint: String,
    hasSavedConnection: Boolean,
    saving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
    onClear: () -> Unit
) {
    var endpoint by remember(initialEndpoint) { mutableStateOf(initialEndpoint) }
    var accessCode by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        modifier = Modifier.testTag(REFLECTION_CONNECTION_DIALOG_TAG),
        containerColor = StartCream,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text("Reflection connection", color = StartInk) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Use your RunState service address and access code. Your Anthropic API key belongs on the server.",
                    color = StartInk, fontSize = 13.sp, lineHeight = 19.sp)
                OutlinedTextField(
                    value = endpoint, onValueChange = { endpoint = it },
                    label = { Text("Service address") },
                    singleLine = true, enabled = !saving,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth().testTag(REFLECTION_CONNECTION_ADDRESS_TAG)
                )
                OutlinedTextField(
                    value = accessCode, onValueChange = { accessCode = it },
                    label = { Text("RunState access code") },
                    singleLine = true, enabled = !saving,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth().testTag(REFLECTION_CONNECTION_CODE_TAG)
                )
                Text("Saving selects this address for new reflection requests and for retries you choose in Log History. " +
                    "Those requests send saved run facts and any music context you chose to share to this service. " +
                    "Use only a service you trust. Saving does not check the connection.",
                    color = StartInk.copy(alpha = 0.8f), fontSize = 12.sp, lineHeight = 18.sp)
                if (error != null) Text(error, color = Color(0xFF8B392D), fontSize = 12.sp)
                if (hasSavedConnection) {
                    TextButton(onClick = onClear, enabled = !saving,
                        modifier = Modifier.testTag(REFLECTION_CONNECTION_CLEAR_TAG)) {
                        Text("Clear saved connection", color = StartInk)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(endpoint, accessCode) },
                enabled = !saving && endpoint.isNotBlank() && accessCode.isNotBlank(),
                modifier = Modifier.testTag(REFLECTION_CONNECTION_SAVE_TAG)
            ) { Text(if (saving) "Saving…" else "Save", color = StartInk) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("Cancel", color = StartInk) }
        }
    )
}

@Composable
private fun ExploreTrailsCard(
    enabled: Boolean,
    imageSize: Dp,
    contentPadding: Dp,
    itemGap: Dp,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxWidth()
            .shadow(8.dp, RoundedCornerShape(24.dp), clip = false,
                ambientColor = StartInk.copy(alpha = 0.08f),
                spotColor = StartInk.copy(alpha = 0.12f))
            .clip(RoundedCornerShape(24.dp))
            .background(Color.White)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .testTag(START_TRAILS_BROWSE_TAG)
            .semantics(mergeDescendants = true) { contentDescription = "Explore trails" }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(contentPadding),
            horizontalArrangement = Arrangement.spacedBy(itemGap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(painterResource(R.drawable.trail_terry_hershey_photo), contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(imageSize).clip(RoundedCornerShape(16.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Explore trails", color = StartInk, fontSize = 25.sp, lineHeight = 29.sp,
                    fontFamily = StartWelcomeFont, fontWeight = FontWeight.ExtraBold)
                Text("Find your next route", color = StartInk.copy(alpha = 0.64f),
                    fontFamily = StartWelcomeFont, fontSize = 16.sp, lineHeight = 21.sp)
            }
            Text("›", color = StartInk, fontSize = 30.sp,
                modifier = Modifier.clearAndSetSemantics { })
        }
    }
}

@Composable
private fun StartWelcomeVisualizer(
    selectedEnergy: PreRunEnergy?,
    ringSize: Dp,
    phase: State<Float>,
    intakeTime: () -> Float?,
    ringModifier: Modifier,
    onOpenSpotify: () -> Unit,
    onConnectSpotify: () -> Unit,
    musicConnected: Boolean,
    musicConnecting: Boolean,
    musicEnabled: Boolean
) {
    Box(Modifier.fillMaxWidth().height(ringSize).padding(horizontal = 12.dp)
        .testTag(START_AGENT_CARD_TAG)) {
        Box(Modifier.offset(y = 10.dp).then(ringModifier).size(ringSize).align(Alignment.TopCenter)
            .testTag(START_AGENT_VISUALIZER_TAG)) {
            // Fit within the ring's fixed inner radius; receiving bars swell outward.
            val artworkSize = ringSize * .60f
            Box(Modifier.size(artworkSize).align(Alignment.Center).clip(CircleShape)
                .background(Color(0xFF17211D)).testTag(START_MUSIC_ARTWORK_TAG)) {
                RunHeadphonesArtwork(Modifier.fillMaxSize(), verticalOffset = artworkSize * (12f / 248f))
            }
            // Preserve the three-lobed movement and receiving animation with stronger map contrast.
            RunAgentRing(phase = phase, intakeTime = intakeTime, emphasized = true,
                modifier = Modifier.fillMaxSize().then(
                    if (selectedEnergy != null) Modifier.testTag(START_ENERGY_SELECTED_TAG)
                        .semantics {
                            selected = true
                            contentDescription = "Run agent"
                            stateDescription = "Pre-run energy: ${selectedEnergy.name}"
                        }
                    else Modifier
                ))
            val spotifyLabel = when {
                musicConnecting -> "Connecting to Spotify"
                musicConnected -> "Open Spotify"
                else -> "Connect Spotify"
            }
            // Place the badge on the dark rim near ten o'clock, outside the portrait's face.
            // Its full touch target is separate from the clipped artwork.
            val badgeRadius = (artworkSize / 2f - 13.dp).coerceAtLeast(0.dp)
            Box(Modifier.align(Alignment.Center)
                .offset(x = badgeRadius * -.866f, y = badgeRadius * -.5f)
                .size(48.dp).clip(CircleShape)
                .clickable(enabled = musicEnabled, role = Role.Button,
                    onClickLabel = spotifyLabel,
                    onClick = if (musicConnected) onOpenSpotify else onConnectSpotify)
                .semantics { contentDescription = spotifyLabel }
                .testTag(START_OPEN_SPOTIFY_TAG), contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.spotify_icon_white), null, Modifier.size(24.dp))
            }
        }
    }
}

@Composable
private fun PreRunEnergyChoices(
    selected: PreRunEnergy?,
    onSelect: (PreRunEnergy?) -> Unit,
    enabled: Boolean,
    intake: EnergyIntake?,
    intakeTime: () -> Float,
    entryTime: () -> Float,
    entryDistancePx: Float,
    onTileBounds: (PreRunEnergy, Rect) -> Unit
) {
    Column(modifier = Modifier.testTag(START_ENERGY_CHOICES_TAG)
        .then(if (selected == null) Modifier.semantics {
            contentDescription = "Physical energy now, optional"
        } else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally) {
        // Let the longest wrapped label/caption set one common height. Keep the hidden,
        // noninteractive row measured after selection so the intake never moves Start.
        Box(Modifier.fillMaxWidth().height(IntrinsicSize.Min).testTag(START_ENERGY_CUE_TAG),
            contentAlignment = Alignment.Center) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .graphicsLayer { alpha = if (selected == null) 1f else 0f }
                    .then(if (selected != null) Modifier.clearAndSetSemantics {} else Modifier),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StartEnergyLevels.forEachIndexed { index, energy ->
                    EnergyTile(
                        energy = energy,
                        onClick = { onSelect(energy) },
                        selected = false,
                        enabled = enabled && selected == null,
                        modifier = Modifier.weight(1f)
                            .onGloballyPositioned {
                                onTileBounds(energy, it.boundsInRoot())
                            }
                            .graphicsLayer {
                                // One shared clock: Low, Moderate, High enter 120ms apart.
                                // Read the clock here so movement updates the layer, not the
                                // layout or tile contents on every frame.
                                val progress = ((entryTime() - index * 120f) / 680f).coerceIn(0f, 1f)
                                val settled = EnergyEntryEase.transform(progress)
                                translationX = entryDistancePx * (1f - settled)
                                rotationZ = 4f * (1f - settled)
                                alpha = (progress / 0.22f).coerceIn(0f, 1f)
                            },
                        tag = if (selected == null) when (energy) {
                            PreRunEnergy.LOW -> START_ENERGY_LOW_TAG
                            PreRunEnergy.MODERATE -> START_ENERGY_MODERATE_TAG
                            PreRunEnergy.HIGH -> START_ENERGY_HIGH_TAG
                        } else null,
                        tileHeight = null
                    )
                }
            }
        }
    }
}

@Composable
private fun EnergyTile(
    energy: PreRunEnergy,
    onClick: () -> Unit,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    tag: String?,
    interactive: Boolean = true,
    labelAlpha: () -> Float = { 1f },
    tileHeight: Dp? = 82.dp
) {
    val label = when (energy) {
        PreRunEnergy.LOW -> "Low"
        PreRunEnergy.MODERATE -> "Moderate"
        PreRunEnergy.HIGH -> "High"
    }
    val fill = when (energy) {
        PreRunEnergy.LOW -> Color(0xFFDCD1E4)
        PreRunEnergy.MODERATE -> Color(0xFFCDD9CB)
        PreRunEnergy.HIGH -> Color(0xFFF0D39A)
    }
    val accent = when (energy) {
        PreRunEnergy.LOW -> Color(0xFF70547F)
        PreRunEnergy.MODERATE -> Color.White
        PreRunEnergy.HIGH -> Color(0xFF856018)
    }
    Column(
        modifier = modifier
            .then(if (tileHeight != null) Modifier.height(tileHeight)
                else Modifier.heightIn(min = 82.dp).fillMaxHeight())
            .clip(RoundedCornerShape(17.dp))
            .background(fill)
            .then(if (interactive && enabled) Modifier.pointerInput(Unit) {
                // A swipe within a stationary tile is not an Energy answer. Consuming movement
                // only after touch slop cancels the selectable tap without changing its semantics.
                detectDragGestures { change, _ -> change.consume() }
            } else Modifier)
            .then(if (interactive) Modifier.selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick
            ) else Modifier)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Canvas(Modifier.size(26.dp)) {
            when (energy) {
                PreRunEnergy.LOW -> {
                    val radius = size.minDimension * .42f
                    val cutoutRadius = size.minDimension * .39f
                    val cutoutCenter = center + Offset(size.width * .23f, -size.height * .16f)
                    drawPath(Path.combine(PathOperation.Difference,
                        Path().apply { addOval(Rect(center - Offset(radius, radius),
                            center + Offset(radius, radius))) },
                        Path().apply { addOval(Rect(cutoutCenter - Offset(cutoutRadius, cutoutRadius),
                            cutoutCenter + Offset(cutoutRadius, cutoutRadius))) }), accent)
                }
                PreRunEnergy.MODERATE -> repeat(3) { index ->
                    val y = size.height * (0.29f + index * 0.22f)
                    drawLine(accent, Offset(size.width * 0.2f, y), Offset(size.width * 0.8f, y),
                        strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                }
                PreRunEnergy.HIGH -> {
                    drawCircle(accent, radius = size.minDimension * 0.20f)
                    repeat(8) { index ->
                        val angle = index * PI / 4.0
                        val direction = Offset(cos(angle).toFloat(), sin(angle).toFloat())
                        drawLine(accent, center + direction * size.minDimension * 0.33f,
                            center + direction * size.minDimension * 0.48f,
                            strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = label,
            color = StartInk,
            fontSize = 18.sp, lineHeight = 22.sp,
            fontFamily = StartWelcomeFont,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            // Use the same full text width for measurement and centered drawing. A
            // wrap-content box can be narrower than its wrapped paragraph at large text.
            modifier = Modifier.fillMaxWidth().padding(horizontal = 3.dp)
                .graphicsLayer { alpha = labelAlpha() }
        )
        Text(
            text = when (energy) {
                PreRunEnergy.LOW -> "Running low"
                PreRunEnergy.MODERATE -> "Steady"
                PreRunEnergy.HIGH -> "Energized"
            },
            color = StartInk.copy(alpha = .82f), fontFamily = StartWelcomeFont,
            fontSize = 11.sp, lineHeight = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 3.dp).padding(top = 2.dp)
                .graphicsLayer { alpha = labelAlpha() }
        )
    }
}

@Composable
private fun EnergyIntakeOverlay(intake: EnergyIntake, time: () -> Float) {
    val density = LocalDensity.current
    val elapsed = time()
    val mark = IntakeMarkEase.transform((elapsed / 150f).coerceIn(0f, 1f))
    val merge = IntakeMergeEase.transform(((elapsed - 150f) / 320f).coerceIn(0f, 1f))
    val travel = IntakeTravelEase.transform(((elapsed - 470f) / 640f).coerceIn(0f, 1f))
    val chosenBounds = intake.tiles.getValue(intake.energy)
    // The chosen tile stays in front while the other two converge and disappear.
    (StartEnergyLevels.filter { it != intake.energy } + intake.energy).forEach { energy ->
        val chosen = intake.energy == energy
        if ((chosen && elapsed < 1110f) || (!chosen && elapsed < 470f)) {
            val bounds = intake.tiles.getValue(energy)
            val scale = when {
                chosen && elapsed < 150f -> 1f + mark * 0.015f
                chosen && elapsed < 470f -> 1.015f + merge * 0.02f
                chosen -> 1.035f + travel * (0.13f - 1.035f)
                else -> 1f - merge * 0.1f
            }
            val destination = if (chosen) {
                bounds.center + (intake.target - bounds.center) * travel
            } else {
                bounds.center + Offset((chosenBounds.center.x - bounds.center.x) * 0.62f * merge, 0f)
            }
            val opacity = if (chosen) {
                1f - IntakeFadeEase.transform(((elapsed - 870f) / 260f).coerceIn(0f, 1f))
            } else {
                1f - ((elapsed - 150f) / 260f).coerceIn(0f, 1f)
            }
            Box(
                modifier = Modifier
                    .offset { IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt()) }
                    .size(with(density) { bounds.width.toDp() }, with(density) { bounds.height.toDp() })
                    .graphicsLayer {
                        translationX = destination.x - bounds.center.x
                        translationY = destination.y - bounds.center.y
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin.Center
                        alpha = opacity
                        shape = RoundedCornerShape(17.dp + 35.dp * travel)
                        clip = true
                    }
                    // A drawn copy has no selectable action or duplicate spoken label.
                    .clearAndSetSemantics { if (chosen) testTag = START_ENERGY_INTAKE_TAG }
            ) {
                EnergyTile(
                    energy = energy,
                    onClick = {},
                    selected = false,
                    enabled = true,
                    modifier = Modifier.fillMaxSize(),
                    tag = null,
                    interactive = false,
                    labelAlpha = { 1f - ((elapsed - 470f) / 200f).coerceIn(0f, 1f) }
                )
            }
        }
    }
}

@Composable
private fun StartFooter(
    onStart: () -> Unit,
    enabled: Boolean,
    gpsSelected: Boolean,
    energySelected: Boolean,
    phase: State<Float>,
    entryTime: () -> Float,
    dialTargetSize: Dp = 140.dp,
    modifier: Modifier = Modifier
) {
    val readyGlow by animateFloatAsState(
        targetValue = if (energySelected && enabled) 1f else 0f,
        animationSpec = tween(500, easing = IntakeMarkEase),
        label = "startReadyGlow"
    )
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp)
            .testTag(START_FOOTER_TAG),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top
    ) {
        Box(
            modifier = Modifier.size(dialTargetSize).clip(CircleShape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onStart)
                .semantics {
                    contentDescription = "Start run"
                    stateDescription = if (gpsSelected) "GPS run" else "Sample run"
                }
                .testTag(START_RUN_BUTTON_TAG),
            contentAlignment = Alignment.Center
        ) {
            StartDial(
                modifier = Modifier.size(dialTargetSize * (132f / 140f)),
                glow = { readyGlow * (0.9f + 0.1f * sin(phase.value)) },
                entryTime = entryTime
            )
        }
        Text("Start Run", color = StartInk, fontFamily = StartWelcomeFont,
            fontWeight = FontWeight.Bold, fontSize = 18.sp,
            lineHeight = 22.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().testTag(START_RUN_LABEL_TAG))
    }
}

@Composable
private fun StartDial(
    modifier: Modifier = Modifier,
    glow: () -> Float = { 0f },
    entryTime: () -> Float
) {
    Canvas(modifier) {
        val outerRadius = size.minDimension * 0.49f
        val r = outerRadius * 0.9f
        val illumination = glow().coerceIn(0f, 1f)
        val shadowCenter = center + Offset(0f, 2.dp.toPx())
        val shadowRadius = outerRadius - 2.dp.toPx()
        drawCircle(
            brush = Brush.radialGradient(
                0f to Color.Black.copy(alpha = 0.30f),
                0.76f to Color.Black.copy(alpha = 0.20f),
                1f to Color.Transparent,
                center = shadowCenter, radius = shadowRadius
            ),
            radius = shadowRadius, center = shadowCenter
        )
        if (illumination > 0f) {
            drawCircle(
                brush = Brush.radialGradient(
                    0f to Color.Transparent,
                    0.72f to Color.Transparent,
                    0.9f to StartLime.copy(alpha = 0.36f * illumination),
                    1f to Color.Transparent,
                    center = center,
                    radius = outerRadius
                ),
                radius = outerRadius
            )
            drawCircle(StartLime.copy(alpha = 0.64f * illumination),
                radius = r + 0.7.dp.toPx(),
                style = androidx.compose.ui.graphics.drawscope.Stroke(1.4.dp.toPx()))
        }
        drawCircle(Brush.radialGradient(
            0f to Color(0xFF3B4733),
            0.52f to Color(0xFF232E1E),
            1f to Color(0xFF151E13),
            center = center + Offset(-r * 0.45f, -r * 0.7f), radius = r * 2.2f
        ), radius = r)
        drawArc(
            brush = Brush.linearGradient(
                listOf(Color.Transparent, Color(0xFFE4EBD7).copy(alpha = 0.20f), Color.Transparent),
                start = center - Offset(r, r), end = center + Offset(r, -r * 0.3f)
            ),
            startAngle = 205f, sweepAngle = 105f, useCenter = false,
            topLeft = center - Offset(r, r), size = Size(r * 2f, r * 2f),
            style = Stroke(1.dp.toPx(), cap = StrokeCap.Round)
        )
        // Countdown's small tick twist/inward pull, once over the shared Energy entrance.
        // Reading its clock here keeps the motion in drawing and inherits no-replay/reduced motion.
        val entryProgress = (entryTime() / START_ENERGY_ENTRY_DURATION_MS).coerceIn(0f, 1f)
        val twist = if (entryProgress > 0f && entryProgress < 1f) sin(PI * entryProgress).toFloat() else 0f
        rotate(twist * 12f) {
            repeat(12) { index ->
                val major = index % 3 == 0
                val angle = index * PI / 6.0 - PI / 2.0
                val direction = Offset(cos(angle).toFloat(), sin(angle).toFloat())
                drawLine(
                    Color.White.copy(alpha = if (major) 0.78f else 0.42f),
                    center + direction * r * (0.68f - twist * 0.10f),
                    center + direction * r * ((if (major) 0.88f else 0.83f) - twist * 0.035f),
                    strokeWidth = if (major) 1.8.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
        val triangle = Path().apply {
            fillType = PathFillType.EvenOdd
            moveTo(center.x - r * 0.23f, center.y - r * 0.36f)
            lineTo(center.x + r * 0.42f, center.y)
            lineTo(center.x - r * 0.23f, center.y + r * 0.36f)
            close()
            // A real opening lets the shaded dial show through the play symbol.
            moveTo(center.x - r * 0.12f, center.y - r * 0.20f)
            lineTo(center.x + r * 0.24f, center.y)
            lineTo(center.x - r * 0.12f, center.y + r * 0.20f)
            close()
        }
        drawPath(triangle, Color.White)
        drawLine(Color(0xFFF5BE37),
            Offset(center.x - r * 0.13f, center.y),
            Offset(center.x + r * 0.06f, center.y),
            strokeWidth = 4.dp.toPx(), cap = StrokeCap.Butt)
    }
}
