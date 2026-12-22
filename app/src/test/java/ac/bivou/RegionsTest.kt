package ac.bivou

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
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
    private val archive = zip("map.pmtiles", content)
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
        start()
    }

    private val url = "http://127.0.0.1:${server.address.port}"

    private fun regions() = Regions(File(temporary.root, "regions"), url)

    private fun region(sha256: String): Region {
        val bytes = archive.size.toLong()
        return Region("a", "A", "a.zip", "2026-12-22", bytes, sha256, 1.0, 1.0, 2.0, 2.0)
    }

    private fun archiveDigest() =
        digest(temporary.newFile().apply { writeBytes(archive) })

    @After
    fun stop() = server.stop(0)

    @Test
    fun interruptedDownloadsContinueAndInstall() = runBlocking {
        val region = region(archiveDigest())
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

    private fun zip(name: String, bytes: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use {
            it.putNextEntry(ZipEntry(name))
            it.write(bytes)
        }
        return output.toByteArray()
    }
}
