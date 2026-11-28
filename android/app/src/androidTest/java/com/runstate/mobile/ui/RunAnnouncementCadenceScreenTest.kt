package com.runstate.mobile.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.runstate.mobile.settings.DistanceAnnouncementCadence
import com.runstate.mobile.settings.RunPreferences
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Isolated preference UI: no production storage, run, speaker, location or provider calls. */
@RunWith(AndroidJUnit4::class)
class RunAnnouncementCadenceScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun cadenceWaitsForSavedChoiceAndQuietModeRetainsItAfterRecreation() {
        var preferences by mutableStateOf(RunPreferences())
        var saving by mutableStateOf(false)
        var error by mutableStateOf<String?>(null)
        var requested: DistanceAnnouncementCadence? = null
        var cadenceChanges = 0
        var otherActions = 0
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            RunSettingsDialog(
                gpsReady = true, gpsMessage = null, musicObservationEnabled = false,
                musicAccessGranted = true, musicReflectionSharingEnabled = false,
                musicReflectionSharingAvailable = true, reflectionConnectionLabel = null,
                demoMode = false, onDismiss = { otherActions++ }, onRequestLocationSetup = { otherActions++ },
                onSetMusicObservation = { otherActions++ }, onRequestMusicAccess = { otherActions++ },
                onSetMusicReflectionSharing = { otherActions++ }, onSetDemoMode = { otherActions++ },
                onOpenReflectionSetup = { otherActions++ }, settingsLoading = saving, settingsError = error,
                distanceAnnouncements = preferences.distanceAnnouncements,
                onSetDistanceAnnouncements = { preferences = preferences.copy(distanceAnnouncements = it) },
                distanceAnnouncementCadence = preferences.distanceAnnouncementCadence,
                onSetDistanceAnnouncementCadence = { requested = it; cadenceChanges++; saving = true }
            )
        }
        compose.onNodeWithTag(announcementCadenceOptionTag(DistanceAnnouncementCadence.EVERY_MILE))
            .performScrollTo().assertIsSelected()
        compose.onNodeWithTag(announcementCadenceOptionTag(DistanceAnnouncementCadence.QUARTER_MILE))
            .performScrollTo().performClick()
        compose.runOnIdle { assertEquals(DistanceAnnouncementCadence.QUARTER_MILE, requested) }
        compose.onNodeWithTag(announcementCadenceOptionTag(DistanceAnnouncementCadence.EVERY_MILE))
            .assertIsSelected()
        DistanceAnnouncementCadence.entries.forEach {
            compose.onNodeWithTag(announcementCadenceOptionTag(it)).assertIsNotEnabled()
        }
        // A rejected save leaves the previous selected cadence visible and allows retry.
        compose.runOnIdle { saving = false; error = "Preferences couldn't save. Try again before starting a run." }
        compose.onNodeWithTag(announcementCadenceOptionTag(DistanceAnnouncementCadence.EVERY_MILE))
            .assertIsSelected()
        compose.onNodeWithTag(announcementCadenceOptionTag(DistanceAnnouncementCadence.HALF_MILE))
            .performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle {
            preferences = preferences.copy(distanceAnnouncementCadence = checkNotNull(requested))
            saving = false
            error = null
        }
        compose.onNodeWithTag(announcementCadenceOptionTag(DistanceAnnouncementCadence.HALF_MILE))
            .assertIsSelected()
        compose.onNodeWithTag(SETTINGS_DISTANCE_ANNOUNCEMENTS_TAG)
            .performScrollTo().assertIsOn().performClick().assertIsOff()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag(SETTINGS_DISTANCE_ANNOUNCEMENTS_TAG).performScrollTo().assertIsOff()
        DistanceAnnouncementCadence.entries.forEach {
            compose.onNodeWithTag(announcementCadenceOptionTag(it))
                .performScrollTo().assertIsNotEnabled().performTouchInput { click() }
        }
        compose.onNodeWithTag(SETTINGS_DISTANCE_ANNOUNCEMENTS_TAG).performScrollTo().performClick().assertIsOn()
        compose.onNodeWithTag(announcementCadenceOptionTag(DistanceAnnouncementCadence.HALF_MILE))
            .performScrollTo().assertIsSelected().assertIsEnabled()
        compose.runOnIdle {
            assertEquals(2, cadenceChanges)
            assertEquals(0, otherActions)
            assertEquals(RunPreferences(distanceAnnouncementCadence = DistanceAnnouncementCadence.HALF_MILE),
                preferences)
        }
    }

    @Test fun largeTextChoicesStayReachableAndUnavailablePreferencesCannotChangeCadence() {
        var available by mutableStateOf(false)
        var actionsEnabled by mutableStateOf(true)
        var changes = 0
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.8f)) {
                RunSettingsDialog(
                    gpsReady = true, gpsMessage = null, musicObservationEnabled = false,
                    musicAccessGranted = true, musicReflectionSharingEnabled = false,
                    musicReflectionSharingAvailable = true, reflectionConnectionLabel = null,
                    demoMode = false, onDismiss = {}, onRequestLocationSetup = {},
                    onSetMusicObservation = {}, onRequestMusicAccess = {}, onSetMusicReflectionSharing = {},
                    onSetDemoMode = {}, onOpenReflectionSetup = {}, preferencesAvailable = available,
                    actionsEnabled = actionsEnabled, onSetDistanceAnnouncementCadence = { changes++ }
                )
            }
        }
        for (disableActions in listOf(false, true)) {
            compose.runOnIdle { available = disableActions; actionsEnabled = !disableActions }
            DistanceAnnouncementCadence.entries.forEach { choice ->
                val node = compose.onNodeWithTag(announcementCadenceOptionTag(choice))
                node.performScrollTo().assertIsDisplayed().assertIsNotEnabled().performTouchInput { click() }
                assertEquals(Role.RadioButton, node.fetchSemanticsNode().config[SemanticsProperties.Role])
            }
        }
        compose.runOnIdle { available = true; actionsEnabled = true }
        listOf("Every quarter mile", "Every half mile", "Every mile").forEach {
            compose.onNodeWithText(it).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithTag(announcementCadenceOptionTag(DistanceAnnouncementCadence.QUARTER_MILE))
            .performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, changes) }
    }
}
