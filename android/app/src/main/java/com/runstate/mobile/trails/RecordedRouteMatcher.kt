package com.runstate.mobile.trails

import android.content.Context
import com.runstate.mobile.data.local.RunLocationPointEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt

internal enum class RecordedTrailConfidence(val label: String) {
    STRONG("Strong match"), POSSIBLE("Possible match")
}

internal data class RecordedTrailMatch(
    val trailId: String,
    val name: String,
    val placeLabel: String,
    val confidence: RecordedTrailConfidence,
    val routeCoveragePercent: Int,
    val medianDistanceMeters: Int,
    val sourceName: String,
    val ambiguous: Boolean = false
)

/** A conservative location conclusion. Nearby is deliberately not described as the run's trail. */
internal sealed interface RecordedRouteLocation {
    data class Matched(val trail: RecordedTrailMatch) : RecordedRouteLocation
    data class Nearby(
        val name: String,
        val placeLabel: String,
        val distanceMeters: Int
    ) : RecordedRouteLocation
    data class Unmatched(
        val reason: Reason,
        val publicDataUnavailable: Boolean = false,
        val publicDataLimited: Boolean = false
    ) : RecordedRouteLocation

    enum class Reason { INSUFFICIENT_GPS, NO_CONFIDENT_TRAIL }
}

private data class RecordedRouteEvidence(
    val points: List<TrailCoordinate>,
    val center: TrailCoordinate,
    val searchRadiusKm: Double
)

/**
 * Finds public trail geometry with one rounded-area lookup, then performs every comparison on-device.
 * The repository never receives the recorded points or their bounding box.
 */
internal class RecordedRouteAnalyzer(context: Context) {
    private val repository = TrailRepository(context)

    suspend fun analyze(points: List<RunLocationPointEntity>): RecordedRouteLocation {
        val evidence = withContext(Dispatchers.Default) { recordedRouteEvidence(points) }
            ?: return RecordedRouteLocation.Unmatched(RecordedRouteLocation.Reason.INSUFFICIENT_GPS)

        val bundled = repository.bundled()
        val bundledMatch = withContext(Dispatchers.Default) {
            matchRecordedRoute(evidence.points, bundled)
        }
        if (bundledMatch?.confidence == RecordedTrailConfidence.STRONG) {
            return RecordedRouteLocation.Matched(bundledMatch)
        }

        val discovery = repository.nearby(evidence.center, evidence.searchRadiusKm)
        val trailMatch = withContext(Dispatchers.Default) {
            matchRecordedRoute(evidence.points, discovery.trails)
        }
        if (trailMatch != null) return RecordedRouteLocation.Matched(trailMatch)

        val nearby = withContext(Dispatchers.Default) {
            nearbyRecordedRouteArea(evidence.points, discovery.trails)
        }
        return nearby ?: RecordedRouteLocation.Unmatched(
            reason = RecordedRouteLocation.Reason.NO_CONFIDENT_TRAIL,
            publicDataUnavailable = discovery.networkUnavailable,
            publicDataLimited = discovery.moreAvailable
        )
    }
}

private fun recordedRouteEvidence(points: List<RunLocationPointEntity>): RecordedRouteEvidence? {
    if (points.isEmpty() || points.map { it.sequenceNumber }.toSet().size != points.size) return null
    val accepted = points.sortedBy { it.sequenceNumber }.filter { it.acceptedForDistance }
    val measuredMeters = accepted.sumOf { it.segmentDistanceMeters ?: 0.0 }
    if (accepted.size < MIN_ROUTE_POINTS || measuredMeters < MIN_ROUTE_METERS) return null
    val coordinates = evenlySample(accepted.map { TrailCoordinate(it.latitude, it.longitude) }, MAX_ROUTE_SAMPLES)
    if (coordinates.any { !it.valid }) return null
    val center = routeCenter(coordinates)
    val radiusMeters = coordinates.maxOf { trailDistanceMeters(center, it) }
    return RecordedRouteEvidence(
        points = coordinates,
        center = center,
        searchRadiusKm = (radiusMeters / 1_000.0 + SEARCH_MARGIN_KM).coerceIn(MIN_SEARCH_KM, MAX_SEARCH_KM)
    )
}

private data class MatchMetrics(
    val trail: TrailPlace,
    val coverage: Double,
    val medianMeters: Double,
    val percentile90Meters: Double,
    val confidence: RecordedTrailConfidence
)

internal fun matchRecordedRoute(
    routePoints: List<TrailCoordinate>,
    trails: List<TrailPlace>
): RecordedTrailMatch? {
    if (routePoints.size < MIN_ROUTE_POINTS || routePoints.any { !it.valid }) return null
    val sampled = evenlySample(routePoints, MAX_ROUTE_SAMPLES)
    val ranked = trails.asSequence().filter { trail ->
        trail.routeLines.any { it.size >= 2 }
    }.mapNotNull { trail ->
        val segments = trail.routeLines.flatMap { line -> line.zipWithNext() }
        if (segments.isEmpty()) return@mapNotNull null
        val distances = sampled.map { point ->
            segments.minOf { (start, end) -> pointToSegmentMeters(point, start, end) }
        }.sorted()
        val withinStrong = distances.count { it <= STRONG_POINT_DISTANCE_METERS }.toDouble() / distances.size
        val withinPossible = distances.count { it <= POSSIBLE_POINT_DISTANCE_METERS }.toDouble() / distances.size
        val median = percentile(distances, 0.50)
        val p90 = percentile(distances, 0.90)
        val confidence = when {
            withinStrong >= STRONG_ROUTE_COVERAGE && median <= STRONG_MEDIAN_METERS &&
                p90 <= STRONG_P90_METERS -> RecordedTrailConfidence.STRONG
            withinPossible >= POSSIBLE_ROUTE_COVERAGE && median <= POSSIBLE_MEDIAN_METERS &&
                p90 <= POSSIBLE_P90_METERS -> RecordedTrailConfidence.POSSIBLE
            else -> return@mapNotNull null
        }
        MatchMetrics(trail,
            if (confidence == RecordedTrailConfidence.STRONG) withinStrong else withinPossible,
            median, p90, confidence)
    }.sortedWith(compareByDescending<MatchMetrics> { it.confidence == RecordedTrailConfidence.STRONG }
        .thenByDescending { it.coverage }.thenBy { it.medianMeters }.thenBy { it.percentile90Meters })
        .take(2).toList()
    val best = ranked.firstOrNull() ?: return null
    val second = ranked.getOrNull(1)
    val ambiguous = second != null && abs(best.coverage - second.coverage) < AMBIGUOUS_COVERAGE_GAP &&
        abs(best.medianMeters - second.medianMeters) < AMBIGUOUS_MEDIAN_GAP_METERS
    val confidence = if (ambiguous) RecordedTrailConfidence.POSSIBLE else best.confidence
    return RecordedTrailMatch(
        trailId = best.trail.id,
        name = best.trail.name,
        placeLabel = listOf(best.trail.city, best.trail.state).filter { it.isNotBlank() }.joinToString(", "),
        confidence = confidence,
        routeCoveragePercent = (best.coverage * 100).roundToInt().coerceIn(0, 100),
        medianDistanceMeters = best.medianMeters.roundToInt().coerceAtLeast(0),
        sourceName = best.trail.sourceName,
        ambiguous = ambiguous
    )
}

private fun nearbyRecordedRouteArea(
    routePoints: List<TrailCoordinate>,
    trails: List<TrailPlace>
): RecordedRouteLocation.Nearby? {
    val nearest = trails.asSequence().distinctBy { it.id }.map { trail ->
        trail to routePoints.minOf { trailDistanceMeters(it, trail.center) }
    }.filter { it.second <= NEARBY_AREA_METERS }
        .minWithOrNull(compareBy<Pair<TrailPlace, Double>> { it.second }.thenBy { it.first.name })
        ?: return null
    return RecordedRouteLocation.Nearby(
        name = nearest.first.name,
        placeLabel = listOf(nearest.first.city, nearest.first.state).filter { it.isNotBlank() }.joinToString(", "),
        distanceMeters = nearest.second.roundToInt().coerceAtLeast(0)
    )
}

private fun routeCenter(points: List<TrailCoordinate>): TrailCoordinate {
    val lat = (points.minOf { it.latitude } + points.maxOf { it.latitude }) / 2.0
    val unwrapped = ArrayList<Double>(points.size)
    points.forEach { point ->
        var longitude = point.longitude
        unwrapped.lastOrNull()?.let { previous ->
            while (longitude - previous > 180.0) longitude -= 360.0
            while (longitude - previous < -180.0) longitude += 360.0
        }
        unwrapped += longitude
    }
    var lon = (unwrapped.min() + unwrapped.max()) / 2.0
    while (lon > 180.0) lon -= 360.0
    while (lon < -180.0) lon += 360.0
    return TrailCoordinate(lat, lon)
}

private fun <T> evenlySample(values: List<T>, maximum: Int): List<T> {
    if (values.size <= maximum) return values
    val step = (values.size - 1).toDouble() / (maximum - 1)
    return (0 until maximum).map { index -> values[(index * step).roundToInt().coerceAtMost(values.lastIndex)] }
}

private fun pointToSegmentMeters(point: TrailCoordinate, start: TrailCoordinate, end: TrailCoordinate): Double {
    val radians = PI / 180.0
    val latitudeScale = 6_371_008.8 * radians
    val longitudeScale = latitudeScale * max(cos(point.latitude * radians), 0.000001)
    fun longitudeDelta(value: Double): Double {
        var delta = value - point.longitude
        while (delta > 180.0) delta -= 360.0
        while (delta < -180.0) delta += 360.0
        return delta
    }
    val ax = longitudeDelta(start.longitude) * longitudeScale
    val ay = (start.latitude - point.latitude) * latitudeScale
    val bx = longitudeDelta(end.longitude) * longitudeScale
    val by = (end.latitude - point.latitude) * latitudeScale
    val dx = bx - ax
    val dy = by - ay
    val lengthSquared = dx * dx + dy * dy
    if (lengthSquared <= 0.0) return kotlin.math.hypot(ax, ay)
    val t = (-(ax * dx + ay * dy) / lengthSquared).coerceIn(0.0, 1.0)
    return kotlin.math.hypot(ax + t * dx, ay + t * dy)
}

private fun percentile(sorted: List<Double>, fraction: Double): Double {
    if (sorted.isEmpty()) return Double.POSITIVE_INFINITY
    val index = ceil((sorted.size - 1) * fraction).toInt().coerceIn(0, sorted.lastIndex)
    return sorted[index]
}

private const val MIN_ROUTE_POINTS = 4
private const val MIN_ROUTE_METERS = 120.0
private const val MAX_ROUTE_SAMPLES = 180
private const val SEARCH_MARGIN_KM = 2.0
private const val MIN_SEARCH_KM = 3.0
private const val MAX_SEARCH_KM = 25.0
private const val STRONG_POINT_DISTANCE_METERS = 60.0
private const val POSSIBLE_POINT_DISTANCE_METERS = 100.0
private const val STRONG_ROUTE_COVERAGE = 0.80
private const val POSSIBLE_ROUTE_COVERAGE = 0.60
private const val STRONG_MEDIAN_METERS = 35.0
private const val POSSIBLE_MEDIAN_METERS = 60.0
private const val STRONG_P90_METERS = 75.0
private const val POSSIBLE_P90_METERS = 125.0
private const val AMBIGUOUS_COVERAGE_GAP = 0.08
private const val AMBIGUOUS_MEDIAN_GAP_METERS = 20.0
private const val NEARBY_AREA_METERS = 1_000.0
