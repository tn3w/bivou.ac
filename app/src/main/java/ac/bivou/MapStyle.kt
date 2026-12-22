package ac.bivou

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

private val lightColors = mapOf(
    "background" to "#e9ece6", "earth" to "#f6f5ef", "green" to "#dcebcf",
    "forest" to "#c6dfb8", "rock" to "#e4e0d8", "water" to "#a6d0e8",
    "building" to "#e2ddd3", "ferry" to "#4a86ab", "rail" to "#a9a9a9",
    "trail" to "#8a4f2a", "cycle" to "#3b6fc4", "case" to "#d2cdbf",
    "minor" to "#ffffff", "major" to "#ffe9a8", "highway" to "#f8c37c",
    "border" to "#9a8fa8", "label" to "#33372f", "halo" to "#ffffff",
    "route" to "#1f6feb", "start" to "#2f6b4f", "goal" to "#d93025",
)

private val darkColors = mapOf(
    "background" to "#141715", "earth" to "#1b1f1c", "green" to "#1f2c20",
    "forest" to "#1f3323", "rock" to "#2a2a27", "water" to "#17374a",
    "building" to "#2a2e2a", "ferry" to "#7fb6d6", "rail" to "#5c5c5c",
    "trail" to "#d69a6c", "cycle" to "#7ea6f0", "case" to "#101210",
    "minor" to "#3a403b", "major" to "#5a5338", "highway" to "#7a5a2e",
    "border" to "#7d738b", "label" to "#e3e7de", "halo" to "#141715",
    "route" to "#58a6ff", "start" to "#7fd1a6", "goal" to "#ff6b5e",
)

private val regionSources = setOf("map", "places")

fun buildStyle(template: String, folders: Map<String, String>, dark: Boolean): String {
    val colors = if (dark) darkColors else lightColors
    val colored = Regex("@([a-z]+)").replace(template) {
        colors.getValue(it.groupValues[1])
    }
    val style = Json.parseToJsonElement(colored).jsonObject

    return buildJsonObject {
        style.forEach { (key, value) -> put(key, value) }
        putJsonObject("sources") {
            folders.forEach { (region, folder) ->
                putJsonObject("map-$region") {
                    put("type", "vector")
                    put("url", "pmtiles://file://$folder/map.pmtiles")
                    put("attribution", "Protomaps © OpenStreetMap")
                }
                putJsonObject("places-$region") {
                    put("type", "geojson")
                    put("data", "file://$folder/places.geojson")
                }
            }
            listOf("route", "ends").forEach { source ->
                putJsonObject(source) {
                    put("type", "geojson")
                    putJsonObject("data") {
                        put("type", "FeatureCollection")
                        putJsonArray("features") {}
                    }
                }
            }
        }
        putJsonArray("layers") {
            style.getValue("layers").jsonArray.map { it.jsonObject }.forEach { layer ->
                perRegion(layer, folders.keys).forEach { add(it) }
            }
        }
    }.toString()
}

private fun perRegion(layer: JsonObject, regions: Set<String>): List<JsonObject> {
    val source = layer["source"]?.jsonPrimitive?.content
    if (source !in regionSources) return listOf(layer)

    val id = layer.getValue("id").jsonPrimitive.content
    return regions.map { region ->
        JsonObject(
            layer + mapOf(
                "id" to JsonPrimitive("$id-$region"),
                "source" to JsonPrimitive("$source-$region"),
            ),
        )
    }
}
