package ac.bivou

import android.content.Context
import com.valhalla.config.models.ValhallaConfig
import com.valhalla.valhalla.Valhalla
import com.valhalla.valhalla.config.ValhallaConfigFactory
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.maplibre.android.geometry.LatLng
import java.io.Closeable
import java.io.File

enum class Style { Fast, Scenic, Flat, Short }

enum class Mode(val costing: String, val styles: List<Style>) {
    Car("auto", listOf(Style.Fast, Style.Scenic, Style.Short)),
    Motorcycle("motorcycle", listOf(Style.Fast, Style.Scenic)),
    Bike("bicycle", Style.entries),
    Walk("pedestrian", Style.entries),
    ;

    val isMotorized get() = this == Car || this == Motorcycle
}

data class Trip(
    val start: LatLng,
    val goal: LatLng,
    val mode: Mode,
    val style: Style,
    val heading: Float? = null,
)

class Router(context: Context, roads: File) : Closeable {
    private val valhalla = Valhalla(context, config(roads))

    fun route(trip: Trip, language: String): Route {
        if (trip.style != Style.Flat) return routes(trip, language, 0).first()
        return leastClimbing(
            trip.mode.styles.flatMap { routes(trip.copy(style = it), language, 3) },
        )
    }

    private fun routes(trip: Trip, language: String, alternates: Int) =
        parseRoutes(valhalla.routeRaw(routeRequest(trip, language, alternates)))

    override fun close() = valhalla.close()
}

private fun config(roads: File): ValhallaConfig {
    val config = ValhallaConfigFactory.usingTilesDir(roads.absolutePath)
    val mjolnir = config.mjolnir?.copy(maxCacheSize = 200_000_000, useLruMemCache = true)
    return config.copy(mjolnir = mjolnir)
}

fun routeRequest(trip: Trip, language: String, alternates: Int = 0) = buildJsonObject {
    putJsonArray("locations") {
        addJsonObject {
            put("lat", trip.start.latitude)
            put("lon", trip.start.longitude)
            trip.heading?.let { put("heading", it.toInt()) }
        }
        addJsonObject {
            put("lat", trip.goal.latitude)
            put("lon", trip.goal.longitude)
        }
    }
    put("costing", trip.mode.costing)
    put("language", language)
    put("elevation_interval", 30)
    put("alternates", alternates)
    putJsonObject("costing_options") {
        put(trip.mode.costing, costingOptions(trip.mode, trip.style))
    }
}.toString()

private fun costingOptions(mode: Mode, style: Style): JsonObject = buildJsonObject {
    if (!mode.isMotorized) put("use_ferry", 0)
    if (style == Style.Short) put("shortest", true)
    if (style == Style.Flat) put("use_hills", 0)
    if (style != Style.Scenic) return@buildJsonObject

    when (mode) {
        Mode.Car, Mode.Motorcycle -> put("use_highways", 0)

        Mode.Bike -> put("use_roads", 0)

        Mode.Walk -> {
            put("walkway_factor", 0.5)
            put("sidewalk_factor", 1.3)
            put("use_tracks", 1)
        }
    }
}
