package ac.bivou

import org.maplibre.android.geometry.LatLng
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

data class Fix(
    val position: LatLng,
    val accuracy: Double,
    val speed: Double,
    val heading: Float? = null,
)

data class Progress(
    val along: Double,
    val offset: Double,
    val position: LatLng,
    val bearing: Double,
    val step: Int,
    val metersToStep: Double,
    val metersLeft: Double,
    val secondsLeft: Double,
)

data class Prompt(val text: String, val meters: Double?)

private data class Match(
    val segment: Int,
    val along: Double,
    val offset: Double,
    val point: LatLng,
)

private const val STEP_BACK = 40.0
private const val LOOK_AHEAD = 300.0
private const val LOCAL_OFFSET = 30.0

fun follow(route: Route, fix: Fix, previous: Double): Progress {
    val ahead = previous + max(LOOK_AHEAD, fix.speed * 20)
    val reach = LOCAL_OFFSET + fix.accuracy
    val local = route.match(fix.position, previous - STEP_BACK, ahead)
    val match = local.takeIf { it.offset <= reach }
        ?: route.match(fix.position, 0.0, route.distances.last())

    val upcoming = route.steps.indexOfFirst { route.distances[it.begin] > match.along }
    val step = if (upcoming < 0) route.steps.lastIndex else upcoming
    val toStep = max(route.distances[route.steps[step].begin] - match.along, 0.0)
    val active = route.steps[max(step - 1, 0)]
    val share = if (active.meters > 0) (toStep / active.meters).coerceAtMost(1.0) else 0.0
    val later = route.steps.drop(step).sumOf { it.seconds }

    return Progress(
        along = match.along,
        offset = match.offset,
        position = if (match.offset > reach) fix.position else match.point,
        bearing = bearing(route.points[match.segment], route.points[match.segment + 1]),
        step = step,
        metersToStep = toStep,
        metersLeft = route.distances.last() - match.along,
        secondsLeft = active.seconds * share + later,
    )
}

private fun Route.match(position: LatLng, from: Double, to: Double): Match {
    val segments = points.indices.drop(1).map { it - 1 }
    return segments
        .filter { distances[it + 1] >= from && distances[it] <= to }
        .ifEmpty { segments }
        .map { nearestOn(it, position) }
        .minBy { it.offset }
}

private fun Route.nearestOn(segment: Int, position: LatLng): Match {
    val start = points[segment]
    val end = points[segment + 1]
    val shrink = cos(Math.toRadians(position.latitude))
    val east = (end.longitude - start.longitude) * shrink
    val north = end.latitude - start.latitude
    val length = east * east + north * north
    val share = if (length == 0.0) {
        0.0
    } else {
        val awayEast = (position.longitude - start.longitude) * shrink
        val awayNorth = position.latitude - start.latitude
        ((awayEast * east + awayNorth * north) / length).coerceIn(0.0, 1.0)
    }

    val point = LatLng(
        start.latitude + (end.latitude - start.latitude) * share,
        start.longitude + (end.longitude - start.longitude) * share,
    )
    val along = distances[segment] + (distances[segment + 1] - distances[segment]) * share
    return Match(segment, along, metersBetween(position, point), point)
}

fun bearing(from: LatLng, to: LatLng): Double {
    val shrink = cos(Math.toRadians(from.latitude))
    val east = (to.longitude - from.longitude) * shrink
    return (Math.toDegrees(atan2(east, to.latitude - from.latitude)) + 360) % 360
}

class OffRouteDetector(private val mode: Mode) {
    private var misses = 0
    private var nearest = Double.MAX_VALUE

    fun isLost(progress: Progress, fix: Fix): Boolean {
        val corridor = (if (mode.isMotorized) 35.0 else 20.0) + fix.accuracy
        nearest = min(nearest, progress.offset)
        misses = if (progress.offset > nearest + corridor) misses + 1 else 0
        return misses >= MISSES
    }

    fun reset() {
        misses = 0
        nearest = Double.MAX_VALUE
    }

    private companion object {
        const val MISSES = 3
    }
}

class Prompter(private val route: Route) {
    private var commanded = 0
    private var alerted = 0

    fun next(progress: Progress, speed: Double): Prompt? {
        val step = route.steps[progress.step]
        val command = step.command ?: step.instruction
        if (progress.step > commanded && progress.metersToStep <= max(20.0, speed * 7)) {
            commanded = progress.step
            alerted = progress.step
            return Prompt(command, null)
        }
        if (progress.step <= alerted) return null
        if (progress.metersToStep > max(80.0, speed * 30)) return null

        alerted = progress.step
        return Prompt(step.alert ?: step.instruction, progress.metersToStep)
    }
}

fun roundedMeters(meters: Double): Int {
    val unit = when {
        meters < 100 -> 10
        meters < 1000 -> 50
        else -> 100
    }
    return (abs(meters) / unit).toInt().coerceAtLeast(1) * unit
}
