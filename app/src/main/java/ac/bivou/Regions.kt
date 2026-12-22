package ac.bivou

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.maplibre.android.geometry.LatLng
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipInputStream

@Serializable
data class Region(
    val id: String,
    val name: String,
    val file: String,
    val network: String,
    val updated: String,
    val bytes: Long,
    val sha256: String,
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double,
    val lat: Double = (south + north) / 2,
    val lon: Double = (west + east) / 2,
) {
    val center get() = LatLng(lat, lon)

    fun contains(point: LatLng) =
        point.latitude in south..north && point.longitude in west..east
}

class Regions(private val folder: File, private val url: String) {
    private val json = Json { ignoreUnknownKeys = true }

    fun folder(region: Region) = File(folder, region.id)

    fun roads(network: String) = File(folder, "roads/$network")

    fun installed(): List<Region> = folder.listFiles().orEmpty()
        .map { File(it, INFO) }
        .filter { it.exists() }
        .map { json.decodeFromString<Region>(it.readText()) }
        .sortedBy { it.name }

    suspend fun available(): List<Region> = withContext(Dispatchers.IO) {
        val connection = open("$url/regions.json")
        json.decodeFromString(
            connection.inputStream.use {
                it.readBytes().decodeToString()
            },
        )
    }

    suspend fun install(region: Region, onProgress: (Float) -> Unit) =
        withContext(Dispatchers.IO) {
            folder.mkdirs()
            val archive = File(folder, "${region.sha256}.part")
            download(region, archive, onProgress)
            if (digest(archive) != region.sha256) {
                archive.delete()
                throw IOException("checksum mismatch for ${region.id}")
            }

            val unpacked = File(folder, "${region.id}.new")
            unpacked.deleteRecursively()
            unzip(archive, unpacked)
            archive.delete()
            delete(region)
            check(unpacked.renameTo(folder(region))) { "could not install ${region.id}" }
            File(folder(region), INFO).writeText(json.encodeToString(region))
            joinRoads()
        }

    fun delete(region: Region) {
        folder(region).deleteRecursively()
        joinRoads()
    }

    @Synchronized
    private fun joinRoads() {
        File(folder, "roads").deleteRecursively()
        installed().forEach { region ->
            val tiles = File(folder(region), "roads")
            tiles.walk().filter { it.isFile }.forEach { tile ->
                val link = File(roads(region.network), tile.relativeTo(tiles).path)
                link.parentFile?.mkdirs()
                if (!link.exists()) Files.createSymbolicLink(link.toPath(), tile.toPath())
            }
        }
    }

    private suspend fun download(
        region: Region,
        target: File,
        onProgress: (Float) -> Unit,
    ) {
        if (target.length() >= region.bytes) return

        val connection = open("$url/${region.file}", target.length())
        val resumed = connection.responseCode == HttpURLConnection.HTTP_PARTIAL
        var written = if (resumed) target.length() else 0L
        connection.inputStream.use { input ->
            FileOutputStream(target, resumed).use { output ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    written += count
                    onProgress(written.toFloat() / region.bytes)
                }
            }
        }
    }

    private fun open(address: String, offset: Long = 0): HttpURLConnection {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT
        connection.readTimeout = TIMEOUT
        if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
        if (connection.responseCode !in 200..299) {
            throw IOException("HTTP ${connection.responseCode} for $address")
        }
        return connection
    }

    private companion object {
        const val INFO = "region.json"
        const val TIMEOUT = 20_000
    }
}

fun digest(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(1 shl 16)
        generateSequence { input.read(buffer).takeIf { it >= 0 } }
            .forEach { digest.update(buffer, 0, it) }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

fun unzip(archive: File, target: File) {
    target.mkdirs()
    ZipInputStream(archive.inputStream().buffered()).use { zip ->
        generateSequence { zip.nextEntry }.forEach { entry ->
            val file = File(target, entry.name)
            if (!file.canonicalFile.startsWith(target.canonicalFile)) {
                throw IOException("unsafe path ${entry.name}")
            }
            file.parentFile?.mkdirs()
            file.outputStream().use { zip.copyTo(it) }
        }
    }
}
