package ac.bivou

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maplibre.android.geometry.LatLng

class RouteTest {
    private val trip = Trip(LatLng(42.5, 1.5), LatLng(42.6, 1.6), Mode.Walk, Style.Fast)

    private fun request(mode: Mode, style: Style = Style.Fast) =
        routeRequest(trip.copy(mode = mode, style = style), "de")

    @Test
    fun walkingAndCyclingAvoidFerriesButDrivingDoesNot() {
        assertTrue(""""use_ferry":0""" in request(Mode.Walk))
        assertTrue(""""use_ferry":0""" in request(Mode.Bike))
        assertFalse("use_ferry" in request(Mode.Car))
    }

    @Test
    fun stylesChangeTheRequest() {
        assertTrue(""""shortest":true""" in request(Mode.Car, Style.Short))
        assertTrue(""""use_highways":0""" in request(Mode.Motorcycle, Style.Scenic))
        assertTrue(""""use_hills":0""" in request(Mode.Bike, Style.Flat))
        assertTrue(""""heading":90""" in routeRequest(trip.copy(heading = 90f), "de"))
    }

    @Test
    fun polylinesUseSixDecimals() {
        val points = decodePolyline("_izlhA~rlgdF_{geC~ywl@_kwzCn`{nI")

        assertEquals(3, points.size)
        assertEquals(38.5, points[0].latitude, 1e-9)
        assertEquals(-120.2, points[0].longitude, 1e-9)
        assertEquals(43.252, points[2].latitude, 1e-9)
        assertEquals(-126.453, points[2].longitude, 1e-9)
    }

    @Test
    fun climbIgnoresNoiseAndCountsSlowRises() {
        assertEquals(0.0, climb(emptyList()), 0.0)
        assertEquals(0.0, climb(listOf(100.0, 102.0, 100.0, 103.0, 101.0)), 0.0)
        assertEquals(20.0, climb((0..20).map { 100.0 + it }), 0.0)
        assertEquals(60.0, climb(listOf(100.0, 150.0, 90.0, 100.0)), 0.0)
    }

    @Test
    fun responsesBecomeRoutes() {
        val journey = """{"summary":{"length":2.5,"time":3660.0,"has_ferry":true},
            "legs":[{"shape":"_izlhA~rlgdF_{geC~ywl@","elevation":[10,30],"maneuvers":[
            {"instruction":"Go","length":2.5,"type":1,"time":3660,"begin_shape_index":0}
            ]}]}"""
        val routes = parseRoutes("""{"trip":$journey,"alternates":[{"trip":$journey}]}""")
        val route = routes.first()

        assertEquals(2, routes.size)
        assertEquals(20, route.ascent)
        assertEquals(listOf(Step(1, "Go", 2500.0, 3660.0, 0, null, null)), route.steps)
        assertTrue(route.hasFerry)
        assertEquals(0, route.metersShortOf(route.points.last()))
        assertTrue(route.metersShortOf(route.points.first()) > 1000)
    }

    @Test
    fun lessClimbingWinsUnlessTheDetourIsTooLong() {
        fun candidate(seconds: Double, ascent: Int) =
            Route(emptyList(), emptyList(), 0.0, seconds, ascent, 0, false)
        val fastest = candidate(100.0, 300)
        val flatter = candidate(130.0, 100)
        val tooLong = candidate(200.0, 0)

        val best = leastClimbing(listOf(fastest, flatter, tooLong))

        assertEquals(flatter.copy(savedAscent = 200), best)
        assertEquals(0, leastClimbing(listOf(fastest, tooLong)).savedAscent)
    }

    @Test
    fun searchTextIsFoldedLikeTheIndex() {
        assertEquals("strasse am kopfle 3", fold("Straße am Köpfle, 3"))
        assertEquals("pas de la casa", fold(" Pas de-la  Casa "))
        assertEquals(LatLng(42.5, -1.25), parseCoordinates("42.5, -1.25"))
        assertNull(parseCoordinates("95.0, 1.5"))
        assertNull(parseCoordinates("Hauptstraße 5"))
    }
}
