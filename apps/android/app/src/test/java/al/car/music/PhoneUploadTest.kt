package al.car.music

import java.io.File
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneUploadTest {
    private fun open(server: PhoneUpload, path: String) =
        URL("http://127.0.0.1:${server.port}$path").openConnection() as HttpURLConnection

    private fun post(server: PhoneUpload, name: String, body: ByteArray): Pair<Int, String> {
        val c = open(server, "/${server.token}/upload?name=$name")
        c.requestMethod = "POST"
        c.doOutput = true
        c.setFixedLengthStreamingMode(body.size)
        c.outputStream.use { it.write(body) }
        val code = c.responseCode
        return code to (if (code < 400) c.inputStream else c.errorStream).reader().readText()
    }

    @Test
    fun receivesSongsOnlyWithTheSecretAddress() {
        val songs = CopyOnWriteArrayList<Pair<String, ByteArray>>()
        PhoneUpload(0) { name, input ->
                if (name == "bad.mp3") error("not audio")
                val bytes = input.readBytes()
                val fresh = songs.none { it.second.contentEquals(bytes) }
                if (fresh) songs += name to bytes
                fresh
            }
            .use { server ->
                assertEquals(404, open(server, "/").responseCode)
                assertEquals(404, open(server, "/wrong/upload").responseCode)
                val page = open(server, "/${server.token}")
                assertEquals(200, page.responseCode)
                assertTrue("Zgjidh skedarët" in page.inputStream.reader().readText())
                val body = ByteArray(3_000_000) { (it % 251).toByte() }
                assertEquals(200 to "added", post(server, "K%C3%ABnga%20ime.mp3", body))
                assertEquals("Kënga ime.mp3", songs.single().first)
                assertArrayEquals(body, songs.single().second)
                assertEquals(200 to "existing", post(server, "again.mp3", body))
                assertEquals(422 to "failed", post(server, "bad.mp3", body))
            }
    }

    @Test
    fun interruptedUploadIsNotSaved() {
        val finished = CopyOnWriteArrayList<String>()
        val ended = java.util.concurrent.CountDownLatch(1)
        PhoneUpload(0) { name, input ->
                try {
                    input.readBytes()
                    finished += name
                    true
                } finally {
                    ended.countDown()
                }
            }
            .use { server ->
                Socket("127.0.0.1", server.port).use {
                    it.getOutputStream()
                        .write(
                            "POST /${server.token}/upload?name=a.mp3 HTTP/1.1\r\nContent-Length: 1000\r\n\r\nabc"
                                .toByteArray()
                        )
                }
                assertTrue(ended.await(5, java.util.concurrent.TimeUnit.SECONDS))
                assertTrue(finished.isEmpty())
            }
    }

    @Test
    fun findsAudioInUsbFolders() {
        val root = kotlin.io.path.createTempDirectory("usb").toFile()
        try {
            for (path in listOf("a.mp3", "Pop/b.MP3", "Pop/cover.jpg", "Pop/v.mp4", ".Trash/c.mp3", "Android/d.mp3"))
                File(root, path).apply { parentFile!!.mkdirs() }.writeText("x")
            assertEquals(listOf("a.mp3", "b.MP3", "v.mp4"), UsbMusic.mediaIn(root).map { it.name }.sorted())
        } finally {
            root.deleteRecursively()
        }
    }
}
