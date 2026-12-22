package ac.bivou

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.maplibre.android.geometry.LatLng
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RegionsTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val content = ByteArray(200_000) { (it * 31 % 251).toByte() }
    private val archive = zip("map.pmtiles" to content, "roads/2/000/1.gph" to content)
    private val neighbour =
        zip("roads/2/000/1.gph" to content, "roads/0/1.gph" to content)
    private val ranges = mutableListOf<String?>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/a.zip") { exchange ->
            val range = exchange.requestHeaders.getFirst("Range")
            ranges += range
            val offset = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
            val body = archive.copyOfRange(offset, archive.size)
            exchange.sendResponseHeaders(if (offset > 0) 206 else 200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        createContext("/b.zip") { exchange ->
            exchange.sendResponseHeaders(200, neighbour.size.toLong())
            exchange.responseBody.use { it.write(neighbour) }
        }
        start()
    }

    private val url = "http://127.0.0.1:${server.address.port}"

    private fun regions() = Regions(File(temporary.root, "regions"), url)

    private fun region(sha256: String): Region {
        val bytes = archive.size.toLong()
        return Region(
            id = "a",
            name = "A",
            file = "a.zip",
            network = "country-1",
            updated = "2026-12-22",
            bytes = bytes,
            sha256 = sha256,
            south = 1.0,
            west = 1.0,
            north = 2.0,
            east = 2.0,
        )
    }

    private fun digestOf(bytes: ByteArray) =
        digest(temporary.newFile().apply { writeBytes(bytes) })

    @After
    fun stop() = server.stop(0)

    @Test
    fun interruptedDownloadsContinueAndInstall() = runBlocking {
        val region = region(digestOf(archive))
        val regions = regions()
        val part = File(temporary.root, "regions/${region.sha256}.part")
        part.parentFile?.mkdirs()
        part.writeBytes(archive.copyOf(1000))

        regions.install(region) {}

        assertEquals(listOf<String?>("bytes=1000-"), ranges)
        assertEquals(listOf(region), regions.installed())
        val map = File(regions.folder(region), "map.pmtiles")
        assertArrayEquals(content, map.readBytes())
        assertFalse(part.exists())
    }

    @Test
    fun damagedDownloadsAreRejected() {
        val region = region("0".repeat(64))
        val regions = regions()

        assertThrows(IOException::class.java) {
            runBlocking { regions.install(region) {} }
        }
        assertEquals(emptyList<Region>(), regions.installed())
    }

    @Test
    fun neighbouringRegionsShareOneRoadNetwork() = runBlocking {
        val first = region(digestOf(archive))
        val second = first.copy(
            id = "b",
            file = "b.zip",
            bytes = neighbour.size.toLong(),
            sha256 = digestOf(neighbour),
            west = 2.0,
            east = 3.0,
        )
        val regions = regions()
        regions.install(first) {}
        regions.install(second) {}
        val roads = regions.roads("country-1")
        val trip = Trip(LatLng(1.5, 1.5), LatLng(1.5, 2.5), Mode.Car, Style.Fast)

        assertTrue(regions.installed().cover(trip))
        assertFalse(listOf(first).cover(trip))
        assertArrayEquals(content, File(roads, "2/000/1.gph").readBytes())
        assertTrue(File(roads, "0/1.gph").exists())

        regions.delete(second)

        assertFalse(File(roads, "0/1.gph").exists())
        assertArrayEquals(content, File(roads, "2/000/1.gph").readBytes())
    }

    @Test
    fun archivesCannotWriteOutsideTheirFolder() {
        val archive = temporary.newFile().apply {
            writeBytes(zip("../outside" to content))
        }

        assertThrows(IOException::class.java) {
            unzip(archive, File(temporary.root, "target"))
        }
        assertFalse(File(temporary.root, "outside").exists())
    }

    private fun zip(vararg files: Pair<String, ByteArray>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use {
            files.forEach { (name, bytes) ->
                it.putNextEntry(ZipEntry(name))
                it.write(bytes)
            }
        }
        return output.toByteArray()
    }
}
