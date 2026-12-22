package ac.bivou

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.maplibre.android.geometry.LatLng
import kotlin.math.cos
import kotlin.math.hypot

data class Step(
    val type: Int,
    val instruction: String,
    val meters: Double,
    val seconds: Double,
    val begin: Int,
    val alert: String?,
    val command: String?,
)

data class Route(
    val points: List<LatLng>,
    val steps: List<Step>,
    val meters: Double,
    val seconds: Double,
    val ascent: Int,
    val descent: Int,
    val hasFerry: Boolean,
    val savedAscent: Int? = null,
) {
    val distances: List<Double> = points.zipWithNext(::metersBetween)
        .runningFold(0.0) { total, length -> total + length }

    fun metersFrom(start: LatLng) = metersBetween(start, points.first()).toInt()

    fun metersShortOf(goal: LatLng) = metersBetween(points.last(), goal).toInt()
}

@Serializable
private data class Response(
    val trip: Journey,
    val alternates: List<Alternate> = emptyList(),
)

@Serializable
private data class Alternate(val trip: Journey)

@Serializable
private data class Journey(val legs: List<Leg>, val summary: Summary)

@Serializable
private data class Leg(
    val shape: String,
    val maneuvers: List<Maneuver>,
    val elevation: List<Double> = emptyList(),
)

@Serializable
private data class Maneuver(
    val type: Int,
    val instruction: String,
    val length: Double,
    val time: Double,
    @SerialName("begin_shape_index") val begin: Int,
    @SerialName("verbal_transition_alert_instruction") val alert: String? = null,
    @SerialName("verbal_pre_transition_instruction") val command: String? = null,
)

@Serializable
private data class Summary(
    val length: Double,
    val time: Double,
    @SerialName("has_ferry") val hasFerry: Boolean = false,
)

private val lenientJson = Json { ignoreUnknownKeys = true }

fun parseRoutes(response: String): List<Route> {
    val parsed = lenientJson.decodeFromString<Response>(response)
    return (listOf(parsed.trip) + parsed.alternates.map { it.trip }).map { it.toRoute() }
}

private fun Journey.toRoute(): Route {
    val leg = legs.single()
    return Route(
        points = decodePolyline(leg.shape),
        steps = leg.maneuvers.map {
            Step(
                it.type,
                it.instruction,
                it.length * 1000,
                it.time,
                it.begin,
                it.alert,
                it.command,
            )
        },
        meters = summary.length * 1000,
        seconds = summary.time,
        ascent = climb(leg.elevation).toInt(),
        descent = climb(leg.elevation.reversed()).toInt(),
        hasFerry = summary.hasFerry,
    )
}

fun leastClimbing(routes: List<Route>, longestDetour: Double = 1.4): Route {
    val usual = routes.first()
    val best = routes.filter { it.seconds <= usual.seconds * longestDetour }
        .minWith(compareBy(Route::ascent, Route::seconds))
    return best.copy(savedAscent = usual.ascent - best.ascent)
}

fun climb(heights: List<Double>, threshold: Double = 5.0): Double {
    var total = 0.0
    var reference = heights.firstOrNull() ?: return total
    for (height in heights) {
        val rise = height - reference
        if (rise >= threshold) total += rise
        if (rise < 0 || rise >= threshold) reference = height
    }
    return total
}

private const val METERS_PER_DEGREE = 111_195.0

fun metersBetween(from: LatLng, to: LatLng): Double {
    val shrink = cos(Math.toRadians((from.latitude + to.latitude) / 2))
    val north = to.latitude - from.latitude
    val east = (to.longitude - from.longitude) * shrink
    return hypot(north, east) * METERS_PER_DEGREE
}

fun decodePolyline(encoded: String): List<LatLng> {
    val points = mutableListOf<LatLng>()
    var index = 0
    var latitude = 0
    var longitude = 0

    fun next(): Int {
        var result = 0
        var shift = 0
        do {
            val chunk = encoded[index++].code - 63
            result = result or ((chunk and 0x1f) shl shift)
            shift += 5
        } while (chunk >= 0x20)
        return if (result and 1 != 0) (result shr 1).inv() else result shr 1
    }

    while (index < encoded.length) {
        latitude += next()
        longitude += next()
        points += LatLng(latitude / 1e6, longitude / 1e6)
    }
    return points
}
