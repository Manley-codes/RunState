package com.runstate.mobile.trails

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordedRouteMatcherTest {
    @Test
    fun `dominant close public geometry produces a strong named match`() {
        val route = eastboundRoute()
        val trail = trail("bayou", "Bayou Trail", latitudeOffset = 0.00010)

        val match = matchRecordedRoute(route, listOf(trail))

        requireNotNull(match)
        assertEquals("Bayou Trail", match.name)
        assertEquals(RecordedTrailConfidence.STRONG, match.confidence)
        assertEquals(100, match.routeCoveragePercent)
        assertTrue(match.medianDistanceMeters in 9..13)
    }

    @Test
    fun `nearby center without line geometry never becomes a trail claim`() {
        val centerOnly = TrailPlace(
            id = "park", name = "Nearby Park", city = "Houston", state = "TX",
            center = eastboundRoute().first()
        )

        assertNull(matchRecordedRoute(eastboundRoute(), listOf(centerOnly)))
    }

    @Test
    fun `a distant trail is rejected instead of being forced into a result`() {
        val distant = trail("far", "Far Trail", latitudeOffset = 0.010)

        assertNull(matchRecordedRoute(eastboundRoute(), listOf(distant)))
    }

    @Test
    fun `overlapping named lines are downgraded to a possible match`() {
        val route = eastboundRoute()
        val first = trail("one", "Trail One", latitudeOffset = 0.00010)
        val second = trail("two", "Trail Two", latitudeOffset = -0.00010)

        val match = matchRecordedRoute(route, listOf(first, second))

        requireNotNull(match)
        assertEquals(RecordedTrailConfidence.POSSIBLE, match.confidence)
        assertTrue(match.ambiguous)
    }

    @Test
    fun `dateline neighbours match without appearing a world apart`() {
        val route = listOf(
            TrailCoordinate(10.0, 179.9980), TrailCoordinate(10.0, 179.9990),
            TrailCoordinate(10.0, -180.0), TrailCoordinate(10.0, -179.9990),
            TrailCoordinate(10.0, -179.9980)
        )
        val trail = TrailPlace(
            id = "date", name = "Dateline Trail", center = route[2],
            routeLines = listOf(listOf(route.first(), route.last())), sourceName = "Test source"
        )

        val match = matchRecordedRoute(route, listOf(trail))

        requireNotNull(match)
        assertEquals(RecordedTrailConfidence.STRONG, match.confidence)
    }

    private fun eastboundRoute(): List<TrailCoordinate> = (0 until 10).map { index ->
        TrailCoordinate(29.7600, -95.3700 + index * 0.0010)
    }

    private fun trail(id: String, name: String, latitudeOffset: Double): TrailPlace = TrailPlace(
        id = id,
        name = name,
        city = "Houston",
        state = "TX",
        center = TrailCoordinate(29.7600 + latitudeOffset, -95.3655),
        routeLines = listOf(listOf(
            TrailCoordinate(29.7600 + latitudeOffset, -95.3710),
            TrailCoordinate(29.7600 + latitudeOffset, -95.3600)
        )),
        sourceName = "Test public trail source"
    )
}
