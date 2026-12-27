package al.car.music

import java.io.IOException
import java.io.InputStream
import java.net.URLDecoder
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Downloads songs from direct links to audio or video files. Web pages are not files. */
object LinkImport {
    class NotAFile : IOException("Not a direct link to a file")

    private const val MAX_BYTES = 2000L * 1024 * 1024

    // Deliberately not the app's own client: that one adds the laptop login to every request.
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /** Every link in the pasted text, whatever stands around it. */
    fun links(text: String): List<String> =
        text
            .split(Regex("\\s+"))
            .filter { it.startsWith("http://", true) || it.startsWith("https://", true) }
            .distinct()
            .take(50)

    /** Share links of common clouds open a page; their download form gives the file. */
    fun direct(link: String): HttpUrl {
        val url = link.toHttpUrlOrNull() ?: throw NotAFile()
        val host = url.host
        if (host == "drive.google.com") {
            val parts = url.pathSegments
            val id =
                if (parts.size >= 3 && parts[0] == "file" && parts[1] == "d") parts[2]
                else url.queryParameter("id")
            if (id != null)
                return HttpUrl.Builder()
                    .scheme("https")
                    .host(host)
                    .addPathSegment("uc")
                    .addQueryParameter("export", "download")
                    .addQueryParameter("id", id)
                    .build()
        }
        if (host == "dropbox.com" || host.endsWith(".dropbox.com"))
            return url.newBuilder().setQueryParameter("dl", "1").build()
        return url
    }

    fun <T> open(
        link: String,
        progress: (Int) -> Unit = {},
        use: (name: String, input: InputStream) -> T,
    ): T =
        client.newCall(Request.Builder().url(direct(link)).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val name = fileName(response)
            val body = response.body ?: throw NotAFile()
            val type = body.contentType()?.let { "${it.type}/${it.subtype}" }
            val media = LocalImport.isAudio(name, type) || LocalImport.isVideo(name, type)
            if (type == "text/html" || !media && type != "application/octet-stream") throw NotAFile()
            val total = body.contentLength()
            if (total > MAX_BYTES) throw IOException("File too large")
            use(name, Counting(body.byteStream(), total, progress))
        }

    internal fun fileName(response: Response): String {
        val header = response.header("Content-Disposition").orEmpty()
        val extended = Regex("filename\\*=(?:UTF-8'')([^;]+)", RegexOption.IGNORE_CASE).find(header)
        val plain = Regex("filename=\"?([^\";]+)", RegexOption.IGNORE_CASE).find(header)
        val name =
            extended?.let {
                runCatching { URLDecoder.decode(it.groupValues[1].replace("+", "%2B"), "UTF-8") }
                    .getOrNull()
            }
                ?: plain?.groupValues?.get(1)
                ?: response.request.url.pathSegments.lastOrNull { it.isNotBlank() }
                ?: "Audio"
        return name.trim().substringAfterLast('/').take(300)
    }

    private class Counting(
        private val source: InputStream,
        private val total: Long,
        private val progress: (Int) -> Unit,
    ) : InputStream() {
        private var done = 0L
        private var shown = -1

        override fun read(): Int = source.read().also { if (it >= 0) count(1) }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            source.read(buffer, offset, length).also { if (it > 0) count(it) }

        private fun count(n: Int) {
            done += n
            if (done > MAX_BYTES) throw IOException("File too large")
            val percent = if (total > 0) (done * 100 / total).toInt() else 0
            if (percent != shown) {
                shown = percent
                progress(percent)
            }
        }

        override fun close() = source.close()
    }
}
