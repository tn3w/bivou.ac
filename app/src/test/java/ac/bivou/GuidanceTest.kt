package ac.bivou

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maplibre.android.geometry.LatLng

class GuidanceTest {
    private val corner = LatLng(0.0, 0.01)
    private val end = LatLng(0.01, 0.01)
    private val route = Route(
        points = listOf(LatLng(0.0, 0.0), corner, end),
        steps = listOf(
            Step(1, "Go east", 1112.0, 100.0, 0, null, "Go east."),
            Step(15, "Turn left", 1112.0, 100.0, 1, "Turn left.", "Turn left now."),
            Step(4, "Arrive", 0.0, 0.0, 2, null, "You are there."),
        ),
        meters = 2224.0,
        seconds = 200.0,
        ascent = 0,
        descent = 0,
        hasFerry = false,
    )

    private fun fix(latitude: Double, longitude: Double, speed: Double = 10.0) =
        Fix(LatLng(latitude, longitude), 5.0, speed)

    @Test
    fun progressSnapsToTheRouteAndCountsDown() {
        val progress = follow(route, fix(0.0001, 0.005), 0.0)

        assertEquals(556.0, progress.along, 1.0)
        assertEquals(11.0, progress.offset, 0.5)
        assertEquals(0.0, progress.position.latitude, 1e-9)
        assertEquals(90.0, progress.bearing, 0.1)
        assertEquals(1, progress.step)
        assertEquals(556.0, progress.metersToStep, 1.0)
        assertEquals(1668.0, progress.metersLeft, 1.0)
        assertEquals(150.0, progress.secondsLeft, 1.0)
    }

    @Test
    fun aRouteThatReturnsKeepsTheNearbyPart() {
        val back = route.copy(
            points = listOf(LatLng(0.0, 0.0), LatLng(0.0, 0.02), LatLng(0.0, 0.0)),
        )

        assertEquals(1112.0, follow(back, fix(0.0, 0.01), 1000.0).along, 2.0)
        assertEquals(3336.0, follow(back, fix(0.0, 0.01), 3300.0).along, 2.0)
    }

    @Test
    fun losingTheRouteNeedsSeveralFixes() {
        val detector = OffRouteDetector(Mode.Car)
        val away = fix(0.002, 0.005)
        val progress = follow(route, away, 500.0)

        assertEquals(away.position, progress.position)
        assertFalse(detector.isLost(follow(route, fix(0.0, 0.005), 500.0), away))
        assertFalse(detector.isLost(progress, away))
        assertFalse(detector.isLost(progress, away))
        assertTrue(detector.isLost(progress, away))
    }

    @Test
    fun aStartAwayFromTheRouteIsNotLostUntilTheGapGrows() {
        val detector = OffRouteDetector(Mode.Car)
        val start = fix(0.001, 0.0)
        val further = fix(0.002, 0.0)

        repeat(5) { assertFalse(detector.isLost(follow(route, start, 0.0), start)) }
        repeat(2) { assertFalse(detector.isLost(follow(route, further, 0.0), further)) }
        assertTrue(detector.isLost(follow(route, further, 0.0), further))
    }

    @Test
    fun everyTurnIsAnnouncedAheadAndAtTheTurnOnce() {
        val prompter = Prompter(route)
        val spoken = (0..2220 step 10).mapNotNull { meters ->
            val east = minOf(meters, 1111) / 111_195.0
            val north = maxOf(meters - 1111, 0) / 111_195.0
            prompter.next(follow(route, fix(north, east), meters.toDouble()), 10.0)
        }

        assertEquals(
            listOf("Turn left.", "Turn left now.", "Arrive", "You are there."),
            spoken.map { it.text },
        )
        assertEquals(300.0, spoken[0].meters!!, 10.0)
        assertNull(spoken[1].meters)
    }

    @Test
    fun distancesAreRoundedForSpeech() {
        assertEquals(10, roundedMeters(4.0))
        assertEquals(80, roundedMeters(87.0))
        assertEquals(350, roundedMeters(372.0))
        assertEquals(1200, roundedMeters(1234.0))
    }
}
