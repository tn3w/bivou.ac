package ac.bivou

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MapStyleTest {
    private val template = File("src/main/assets/style.json").readText()

    @Test
    fun everyLayerUsesAnExistingSourceInBothThemes() {
        val folders = mapOf("a" to "/data/a", "b" to "/data/b")
        for (dark in listOf(true, false)) {
            val text = buildStyle(template, folders, dark)
            val style = Json.parseToJsonElement(text).jsonObject
            val sources = style.getValue("sources").jsonObject.keys
            val layers = style.getValue("layers").jsonArray.map { it.jsonObject }
            val ids = layers.map { it.getValue("id").jsonPrimitive.content }
            val used = layers.mapNotNull { it["source"]?.jsonPrimitive?.content }

            assertFalse("\"@" in text)
            assertEquals(ids.distinct(), ids)
            assertTrue(sources.containsAll(used))
            assertTrue("places-a" in ids && "places-b" in ids)
        }
    }

    @Test
    fun aMapWithoutRegionsStillHasAStyle() {
        assertTrue("background" in buildStyle(template, emptyMap(), false))
    }
}
