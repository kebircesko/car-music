package al.car.music

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class DownloadEngineTest {
    private fun hash(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun scenario(test: (MockWebServer, File) -> Unit) {
        val server = MockWebServer()
        val root = Files.createTempDirectory("car-download-").toFile()
        server.start()
        try {
            test(server, root)
        } finally {
            server.shutdown()
            root.deleteRecursively()
        }
    }

    @Test
    fun `100 files synchronize once and play queue contains only existing local records`() {
        scenario { server, root ->
            val client = OkHttpClient.Builder().retryOnConnectionFailure(false).build()
            val engine = DownloadEngine(client)
            for (index in 0 until 100) {
                val bytes = ByteArray(10000) { ((it + index) % 251).toByte() }
                val checksum = hash(bytes)
                val file = File(root, "$index.mp3")
                server.enqueue(MockResponse().setBody(Buffer().write(bytes)))
                engine.download(
                    server.url("/$index").toString(),
                    bytes.size.toLong(),
                    checksum,
                    File(root, "$index.part"),
                    file,
                )
                assertTrue(FileIntegrity.valid(file, bytes.size.toLong(), checksum))
                engine.download(
                    server.url("/$index").toString(),
                    bytes.size.toLong(),
                    checksum,
                    File(root, "$index.part"),
                    file,
                )
            }
            assertEquals(100, server.requestCount)
            val remote = (0 until 101).map { "$it" to "hash$it" }
            val local = (0 until 100).map { SyncPlan.FileRecord("$it", "hash$it", true) }
            assertEquals(listOf("100"), SyncPlan.pending(remote, local))
            assertEquals(
                listOf("4", "100"),
                SyncPlan.pending(
                    remote,
                    local.map { if (it.id == "4") it.copy(exists = false) else it },
                ),
            )
        }
    }

    @Test
    fun `interrupted HTTP download recovers using persisted range without duplicate bytes`() {
        scenario { server, root ->
            val bytes = ByteArray(512 * 1024) { (it % 241).toByte() }
            val checksum = hash(bytes)
            val partial = File(root, "song.part")
            val final = File(root, "song.mp3")
            val engine =
                DownloadEngine(
                    OkHttpClient.Builder()
                        .retryOnConnectionFailure(false)
                        .readTimeout(2, TimeUnit.SECONDS)
                        .build()
                )
            server.enqueue(
                MockResponse()
                    .setBody(Buffer().write(bytes))
                    .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
            )
            try {
                engine.download(
                    server.url("/audio").toString(),
                    bytes.size.toLong(),
                    checksum,
                    partial,
                    final,
                )
                fail("Expected interruption")
            } catch (_: IOException) {}
            val offset = partial.length()
            assertTrue(offset > 0 && offset < bytes.size)
            assertFalse(final.exists())
            server.takeRequest()
            server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Range", "bytes $offset-${bytes.size-1}/${bytes.size}")
                    .setBody(Buffer().write(bytes, offset.toInt(), bytes.size - offset.toInt()))
            )
            engine.download(
                server.url("/audio").toString(),
                bytes.size.toLong(),
                checksum,
                partial,
                final,
            )
            assertEquals("bytes=$offset-", server.takeRequest().getHeader("Range"))
            assertArrayEquals(bytes, final.readBytes())
            assertFalse(partial.exists())
        }
    }

    @Test
    fun `server ignoring range restarts cleanly`() {
        scenario { server, root ->
            val bytes = ByteArray(12345) { (it % 255).toByte() }
            val partial = File(root, "song.part")
            partial.writeBytes(bytes.copyOfRange(0, 4000))
            server.enqueue(MockResponse().setBody(Buffer().write(bytes)))
            val file =
                DownloadEngine(OkHttpClient())
                    .download(
                        server.url("/audio").toString(),
                        bytes.size.toLong(),
                        hash(bytes),
                        partial,
                        File(root, "song.mp3"),
                    )
            assertArrayEquals(bytes, file.readBytes())
        }
    }

    @Test
    fun `invalid checksum never publishes corrupt audio`() {
        scenario { server, root ->
            val partial = File(root, "bad.part")
            val final = File(root, "bad.mp3")
            server.enqueue(MockResponse().setBody("corrupt"))
            try {
                DownloadEngine(OkHttpClient())
                    .download(server.url("/bad").toString(), 7, "0".repeat(64), partial, final)
                fail("Integrity check must fail")
            } catch (_: IntegrityException) {}
            assertFalse(partial.exists())
            assertFalse(final.exists())
        }
    }

    @Test
    fun `invalid MP3 validation never finalizes even with matching checksum`() {
        scenario { server, root ->
            val bytes = "not-mp3".toByteArray()
            server.enqueue(MockResponse().setBody(Buffer().write(bytes)))
            val final = File(root, "bad.mp3")
            try {
                DownloadEngine(OkHttpClient())
                    .download(
                        server.url("/bad").toString(),
                        bytes.size.toLong(),
                        hash(bytes),
                        File(root, "bad.part"),
                        final,
                        validateAudio = { throw IOException("Invalid audio") },
                    )
                fail("Must reject audio")
            } catch (_: IntegrityException) {}
            assertFalse(final.exists())
        }
    }

    @Test
    fun `completed staging file survives crash before database commit without another request`() {
        scenario { server, root ->
            val bytes = ByteArray(1024) { it.toByte() }
            val partial = File(root, "song.part")
            partial.writeBytes(bytes)
            val final =
                DownloadEngine(OkHttpClient())
                    .download(
                        server.url("/audio").toString(),
                        bytes.size.toLong(),
                        hash(bytes),
                        partial,
                        File(root, "song.mp3"),
                    )
            assertEquals(0, server.requestCount)
            assertArrayEquals(bytes, final.readBytes())
        }
    }

    @Test
    fun `range mismatch discards unsafe partial file`() {
        scenario { server, root ->
            val bytes = ByteArray(8000) { it.toByte() }
            val partial = File(root, "song.part")
            partial.writeBytes(bytes.copyOfRange(0, 1000))
            val final = File(root, "song.mp3")
            server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Range", "bytes 0-6999/8000")
                    .setBody(Buffer().write(bytes.copyOfRange(1000, 8000)))
            )
            try {
                DownloadEngine(OkHttpClient())
                    .download(server.url("/audio").toString(), 8000, hash(bytes), partial, final)
                fail("Wrong range accepted")
            } catch (_: IntegrityException) {}
            assertFalse(final.exists())
            assertFalse(partial.exists())
        }
    }
}
