package com.runstate.mobile.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.runstate.mobile.trails.RecordedRouteLocation
import com.runstate.mobile.trails.RecordedTrailConfidence
import com.runstate.mobile.trails.RecordedTrailMatch
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecordedRouteDetailsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun strongMatchShowsEvidenceAndLocalMatchingBoundary() {
        compose.setContent {
            RecordedRouteDetails(data(RecordedRouteLocation.Matched(RecordedTrailMatch(
                trailId = "trail", name = "Bayou Trail", placeLabel = "Houston, TX",
                confidence = RecordedTrailConfidence.STRONG, routeCoveragePercent = 92,
                medianDistanceMeters = 14, sourceName = "Public trails"
            ))))
        }

        compose.onNodeWithText("AUTOMATIC TRAIL MATCH").assertExists()
        compose.onNodeWithText("Bayou Trail").assertExists()
        compose.onNodeWithText("Strong match · 92% of sampled route points near the public trail line · typical offset 14 m")
            .assertExists()
        compose.onNodeWithText("Matched on this phone. Only a rounded nearby search point—not the recorded route—was used to find public trail lines.")
            .assertExists()
    }

    @Test
    fun nearbyAreaNeverClaimsItWasTheTrail() {
        compose.setContent {
            RecordedRouteDetails(data(RecordedRouteLocation.Nearby(
                name = "Memorial Park", placeLabel = "Houston, TX", distanceMeters = 240
            )))
        }

        compose.onNodeWithText("NEARBY RUNNING AREA").assertExists()
        compose.onNodeWithText("Near Memorial Park").assertExists()
        compose.onNodeWithText("The trace came within 240 m, but it did not overlap enough named public geometry to call this your trail.")
            .assertExists()
    }

    @Test
    fun unavailableLookupKeepsAnHonestRetryState() {
        compose.setContent {
            RecordedRouteDetails(data(RecordedRouteLocation.Unmatched(
                RecordedRouteLocation.Reason.NO_CONFIDENT_TRAIL,
                publicDataUnavailable = true
            )))
        }

        compose.onNodeWithText("NO CONFIDENT TRAIL MATCH").assertExists()
        compose.onNodeWithText("The public trail lookup was unavailable; open this run later to retry.")
            .assertExists()
    }

    private fun data(location: RecordedRouteLocation) = GpsRoutePreviewData(
        sections = listOf(listOf(GpsRouteCoordinate(0.1, 0.2), GpsRouteCoordinate(0.8, 0.7))),
        acceptedPointCount = 2,
        measuredSegmentCount = 1,
        normalizedWidth = 0.7,
        normalizedHeight = 0.5,
        routeLocation = location
    )
}
