package al.car.music

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Tiny web page served by the head unit itself: a phone on the same Wi-Fi opens it and sends songs.
 * Runs only while the user keeps the upload window open; the random address is the password.
 */
class PhoneUpload(
    preferredPort: Int = 8090,
    private val page: String = PAGE,
    /** Returns true when added, false when the song was already here; throws when unusable. */
    private val receive: (name: String, input: InputStream) -> Boolean,
) : AutoCloseable {
    val token: String =
        SecureRandom().let { random ->
            (1..8).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")
        }

    private val server =
        try {
            listen(preferredPort)
        } catch (_: java.io.IOException) {
            listen(0)
        }
    val port: Int = server.localPort

    private val workers = Executors.newFixedThreadPool(8)
    private val clients = java.util.concurrent.ConcurrentHashMap.newKeySet<Socket>()

    init {
        Thread({ accept() }, "phone-upload").apply { isDaemon = true }.start()
    }

    private fun listen(port: Int) =
        ServerSocket().apply {
            reuseAddress = true
            try {
                bind(InetSocketAddress(port))
            } catch (error: java.io.IOException) {
                close()
                throw error
            }
        }

    private fun accept() {
        while (!server.isClosed) {
            val socket =
                try {
                    server.accept()
                } catch (_: java.io.IOException) {
                    return
                }
            clients += socket
            try {
                workers.execute {
                    try {
                        socket.use { serve(it) }
                    } catch (_: Exception) {
                        // A dropped phone connection must never affect playback.
                    } finally {
                        clients -= socket
                    }
                }
            } catch (_: RejectedExecutionException) {
                clients -= socket
                runCatching { socket.close() }
            }
        }
    }

    private fun serve(socket: Socket) {
        socket.soTimeout = 10_000
        val input = BufferedInputStream(socket.getInputStream(), 64 * 1024)
        val output = socket.getOutputStream()
        val request = readLine(input).split(' ')
        if (request.size < 2) return
        var length = -1L
        for (i in 0..100) {
            val header = readLine(input)
            if (header.isEmpty()) break
            if (i == 100) return
            if (header.startsWith("content-length:", ignoreCase = true))
                length = header.substringAfter(':').trim().toLongOrNull() ?: -1
        }
        val path = request[1].substringBefore('?')
        when {
            path != "/$token" && path != "/$token/upload" ->
                reply(output, 404, "text/plain", "Skano kodin QR nga autoradioja.")
            request[0] == "GET" && path == "/$token" -> reply(output, 200, "text/html", page)
            request[0] == "POST" && path == "/$token/upload" -> {
                if (length !in 1..MAX_BYTES) {
                    reply(output, 413, "text/plain", "failed")
                    return
                }
                socket.soTimeout = 30_000
                val name =
                    URLDecoder.decode(request[1].substringAfter("name=", "Audio"), "UTF-8").take(300)
                val body = LimitedInput(input, length)
                val result =
                    try {
                        if (receive(name, body)) "added" else "existing"
                    } catch (error: Exception) {
                        "failed"
                    }
                // Closing with unread data would reset the connection before the phone sees this.
                runCatching { body.drain() }
                reply(output, if (result == "failed") 422 else 200, "text/plain", result)
            }
            else -> reply(output, 405, "text/plain", "failed")
        }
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

    private fun reply(output: OutputStream, status: Int, type: String, text: String) {
        val body = text.toByteArray()
        output.write(
            ("HTTP/1.1 $status ${if (status == 200) "OK" else "Error"}\r\n" +
                    "Content-Type: $type; charset=utf-8\r\nContent-Length: ${body.size}\r\n" +
                    "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\n" +
                    "Connection: close\r\n\r\n")
                .toByteArray()
        )
        output.write(body)
        output.flush()
    }

    override fun close() {
        runCatching { server.close() }
        clients.forEach { runCatching { it.close() } }
        workers.shutdown()
    }

    /** Exactly one request body; a connection lost halfway is an error, not a short song. */
    private class LimitedInput(private val source: InputStream, private var left: Long) :
        InputStream() {
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(buffer: ByteArray, offset: Int, count: Int): Int {
            if (count == 0) return 0
            if (left == 0L) return -1
            val n = source.read(buffer, offset, minOf(count.toLong(), left).toInt())
            if (n < 0) throw EOFException("Upload interrupted")
            left -= n
            return n
        }

        fun drain() {
            val buffer = ByteArray(64 * 1024)
            while (read(buffer, 0, buffer.size) >= 0) Unit
        }
    }

    companion object {
        private const val MAX_BYTES = 2000L * 1024 * 1024
        private const val ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789"

        private val PAGE =
            """
<!doctype html><html lang="sq"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Car Music</title>
<style>body{background:#090d14;color:#f3f5f8;font:18px system-ui;max-width:600px;margin:0 auto;padding:24px}label{display:block;background:#b9f56b;color:#090d14;text-align:center;font-weight:700;font-size:22px;padding:26px;border-radius:18px;margin:24px 0}label.off{opacity:.4}input{display:none}progress{width:100%;height:14px}li{padding:8px 0;border-bottom:1px solid #263141;list-style:none;overflow-wrap:anywhere}ul{padding:0}p{color:#929eaf}</style>
<h1>♫ Car Music</h1><p>Zgjidh këngë ose video nga telefoni; nga videoja merret vetëm zëri. Mbaje këtë faqe hapur derisa të përfundojë.</p>
<label id="l">Zgjidh skedarët<input id="f" type="file" multiple accept=".mp3,.m4a,.aac,.flac,.ogg,.opus,.wav,.mp4,.mkv,.webm,audio/*,video/*"></label>
<progress id="p" max="1" value="0" hidden></progress><p id="s"></p><ul id="r"></ul>
<script>
const f=document.getElementById('f'),l=document.getElementById('l'),p=document.getElementById('p'),s=document.getElementById('s'),r=document.getElementById('r');
const T={added:'✓ u shtua',existing:'• ekzistonte',failed:'✗ nuk u pranua',lost:'✗ lidhja u ndërpre'};
const send=x=>new Promise(d=>{const q=new XMLHttpRequest();q.open('POST',location.pathname+'/upload?name='+encodeURIComponent(x.name));q.upload.onprogress=e=>{if(e.lengthComputable)p.value=e.loaded/e.total};q.upload.onload=()=>{s.textContent+=' · po ruhet…'};q.onload=()=>d(T[q.responseText]?q.responseText:'failed');q.onerror=()=>d('lost');q.send(x)});
f.onchange=async()=>{const a=[...f.files];if(!a.length)return;f.disabled=true;l.className='off';p.hidden=false;let ok=0;for(let i=0;i<a.length;i++){p.value=0;s.textContent=(i+1)+' / '+a.length+' · '+a[i].name;const k=await send(a[i]);if(k==='added')ok++;const e=document.createElement('li');e.textContent=T[k]+' · '+a[i].name;r.prepend(e)}s.textContent='Përfundoi: '+ok+' këngë të reja.';p.hidden=true;f.disabled=false;l.className='';f.value=''};
</script></html>
"""
                .trim()
    }
}
