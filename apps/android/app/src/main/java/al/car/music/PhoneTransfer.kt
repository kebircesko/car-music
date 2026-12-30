package al.car.music

import com.google.gson.Gson
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.OkHttpClient
import okhttp3.Request

/** One song the phone offers; the hash is both its address and the duplicate check. */
data class PhoneSong(val sha: String, val title: String, val size: Long)

/**
 * Phone side: lets the car copy the songs of this app. Read-only, runs only while its window is
 * open, and every request needs the code shown there.
 */
class PhoneGive(
    songs: List<Pair<PhoneSong, File>>,
    port: Int = PORT,
    private val given: (title: String) -> Unit = {},
) : AutoCloseable {
    val code: String = "%06d".format(java.util.Locale.ROOT, SecureRandom().nextInt(1_000_000))
    private val list = Gson().toJson(songs.map { it.first })
    private val files = songs.associateBy { it.first.sha }
    private val wrong = AtomicInteger()
    private val clients = ConcurrentHashMap.newKeySet<Socket>()
    private val workers = Executors.newFixedThreadPool(4)
    private val server =
        ServerSocket().apply {
            reuseAddress = true
            try {
                bind(InetSocketAddress(port))
            } catch (error: IOException) {
                close()
                throw error
            }
        }
    val port: Int = server.localPort

    init {
        Thread({ accept() }, "phone-give").apply { isDaemon = true }.start()
    }

    private fun accept() {
        while (!server.isClosed) {
            val socket =
                try {
                    server.accept()
                } catch (_: IOException) {
                    return
                }
            clients += socket
            runCatching {
                    workers.execute {
                        // A dropped car connection must never affect playback.
                        runCatching { socket.use { serve(it) } }
                        clients -= socket
                    }
                }
                .onFailure {
                    clients -= socket
                    runCatching { socket.close() }
                }
        }
    }

    private fun serve(socket: Socket) {
        socket.soTimeout = 10_000
        val input = socket.getInputStream().buffered()
        val output = socket.getOutputStream()
        val request = readLine(input).split(' ')
        if (request.size < 2 || request[0] != "GET") return
        var headers = 0
        while (readLine(input).isNotEmpty()) if (++headers > 100) return
        val path = request[1].trim('/').split('/')
        if (path == listOf("health")) return text(output, 200, HELLO)
        // Six digits are enough only because guessing stops after a few tries.
        if (wrong.get() >= MAX_WRONG) return text(output, 403, "locked")
        if (path[0] != code) {
            wrong.incrementAndGet()
            return text(output, 403, "code")
        }
        if (path.getOrNull(1) == "songs") return text(output, 200, list)
        val (song, file) = files[path.getOrNull(1)] ?: return text(output, 404, "missing")
        if (!file.isFile) return text(output, 404, "missing")
        file.inputStream().use {
            head(output, 200, "application/octet-stream", it.channel.size())
            it.copyTo(output, 64 * 1024)
        }
        output.flush()
        given(song.title)
    }

    private fun readLine(input: InputStream): String {
        val line = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0 || c == '\n'.code) break
            if (line.length > 8192) throw EOFException("Header too long")
            if (c != '\r'.code) line.append(c.toChar())
        }
        return line.toString()
    }

    private fun text(output: OutputStream, status: Int, text: String) {
        val body = text.toByteArray()
        head(output, status, "application/json; charset=utf-8", body.size.toLong())
        output.write(body)
        output.flush()
    }

    private fun head(output: OutputStream, status: Int, type: String, length: Long) =
        output.write(
            ("HTTP/1.1 $status ${if (status == 200) "OK" else "Error"}\r\nContent-Type: $type\r\n" +
                    "Content-Length: $length\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n")
                .toByteArray()
        )

    override fun close() {
        runCatching { server.close() }
        clients.forEach { runCatching { it.close() } }
        workers.shutdown()
    }

    companion object {
        const val PORT = 8091
        const val HELLO = "{\"app\":\"car-music-phone\"}"
        private const val MAX_WRONG = 10
    }
}

/** Car side: reads the list from the phone and downloads single songs. */
object PhoneTake {
    class WrongCode : IOException("Wrong code")

    // Not the app's own client: that one adds the laptop login to every request.
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
    }

    /** [phone] ends with a slash, as returned by [ServerDiscovery.phones]. */
    fun songs(phone: String, code: String): List<PhoneSong> =
        get("$phone$code/songs") { Gson().fromJson(it.reader(), Array<PhoneSong>::class.java).toList() }

    fun <T> song(phone: String, code: String, song: PhoneSong, use: (InputStream) -> T): T =
        get("$phone$code/${song.sha}", use)

    private fun <T> get(url: String, use: (InputStream) -> T): T =
        client.newCall(Request.Builder().url(url).build()).execute().use {
            if (it.code == 403) throw WrongCode()
            val body = it.body
            if (!it.isSuccessful || body == null) throw IOException("HTTP ${it.code}")
            use(body.byteStream())
        }
}
