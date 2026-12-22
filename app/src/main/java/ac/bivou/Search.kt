package ac.bivou

import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maplibre.android.geometry.LatLng
import java.io.File
import java.text.Normalizer
import kotlin.math.ln

private const val QUERY = """
    SELECT title, detail, kind, rank, lat, lon FROM names JOIN entries ON id = docid
    WHERE names MATCH ?
    ORDER BY rank DESC, (lat - ?) * (lat - ?) + (lon - ?) * (lon - ?) / 2 LIMIT 400
"""

private val marks = Regex("\\p{Mn}+")
private val separators = Regex("[^\\p{L}\\p{N}]+")
private val coordinates = Regex("""\s*(-?\d{1,2}\.\d+)[,\s]+(-?\d{1,3}\.\d+)\s*""")

fun fold(text: String): String =
    Normalizer.normalize(text.lowercase().replace("ß", "ss"), Normalizer.Form.NFKD)
        .replace(marks, "")
        .replace(separators, " ")
        .trim()

fun parseCoordinates(text: String): LatLng? {
    val (latitude, longitude) = coordinates.matchEntire(text)?.destructured ?: return null
    if (latitude.toDouble() !in -90.0..90.0) return null
    if (longitude.toDouble() !in -180.0..180.0) return null
    return LatLng(latitude.toDouble(), longitude.toDouble())
}

suspend fun search(databases: List<File>, text: String, near: LatLng?): List<Spot> {
    parseCoordinates(text)?.let { return listOf(Spot(it)) }
    val folded = fold(text)
    if (folded.length < 2) return emptyList()

    return withContext(Dispatchers.IO) {
        databases.flatMap { query(it, folded, near) }
            .sortedByDescending { (spot, rank) -> relevance(spot, rank, folded, near) }
            .map { it.first }
            .distinctBy { it.title to it.detail }
            .take(30)
    }
}

private fun relevance(spot: Spot, rank: Int, query: String, near: LatLng?): Double {
    val title = fold(spot.title.orEmpty())
    val exact = if (title == query) 60 else 0
    val prefix = if (title.startsWith(query)) 20 else 0
    val kilometers = near?.let { metersBetween(it, spot.position) / 1000 } ?: 0.0
    return rank + exact + prefix - 8 * ln(1 + kilometers)
}

private fun query(file: File, folded: String, near: LatLng?): List<Pair<Spot, Int>> {
    if (!file.exists()) return emptyList()
    val match = folded.split(" ").joinToString(" ") { "$it*" }
    val latitude = (near?.latitude ?: 0.0).toString()
    val longitude = (near?.longitude ?: 0.0).toString()
    val arguments = arrayOf(match, latitude, latitude, longitude, longitude)
    val database =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
    return database.use {
        it.rawQuery(QUERY, arguments).use { rows ->
            generateSequence { rows.takeIf { rows.moveToNext() } }
                .map { row ->
                    val position = LatLng(row.getDouble(4), row.getDouble(5))
                    val spot = Spot(
                        position = position,
                        title = row.getString(0),
                        detail = row.getString(1),
                        kind = row.getString(2),
                    )
                    spot to row.getInt(3)
                }
                .toList()
        }
    }
}
