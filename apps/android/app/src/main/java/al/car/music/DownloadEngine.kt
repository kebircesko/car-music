package al.car.music

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import okhttp3.OkHttpClient
import okhttp3.Request

class IntegrityException(message: String) : IOException(message)

class AuthenticationException : IOException("Hyr përsëri në llogari për sinkronizim")

object FileIntegrity {
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun valid(file: File, expectedSize: Long, expectedHash: String) =
        file.isFile && file.length() == expectedSize && sha256(file) == expectedHash
}

// Plain Kotlin/JVM implementation is exercised with actual interrupted HTTP streams in unit tests.
class DownloadEngine(private val client: OkHttpClient) {
    fun download(
        url: String,
        expectedSize: Long,
        hash: String,
        partial: File,
        final: File,
        checkActive: () -> Unit = {},
        validateAudio: (File) -> Unit = {},
        progress: (Long) -> Unit = {},
    ): File {
        require(expectedSize > 0 && hash.matches(Regex("[a-f0-9]{64}")))
        final.parentFile!!.mkdirs()
        partial.parentFile!!.mkdirs()
        if (FileIntegrity.valid(final, expectedSize, hash)) {
            progress(expectedSize)
            return final
        }
        if (partial.length() > expectedSize) partial.delete()
        if (partial.length() != expectedSize) {
            val offset = partial.length()
            val builder = Request.Builder().url(url).header("Accept-Encoding", "identity")
            if (offset > 0)
                builder.header("Range", "bytes=$offset-").header("If-Range", "\"$hash\"")
            val call = client.newCall(builder.build())
            try {
                call.execute().use { response ->
                    checkActive()
                    if (response.code == 401 || response.code == 403)
                        throw AuthenticationException()
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val append = response.code == 206
                    if (append) {
                        val expected = "bytes $offset-${expectedSize-1}/$expectedSize"
                        if (response.header("Content-Range") != expected) {
                            partial.delete()
                            throw IntegrityException("Invalid range response")
                        }
                    }
                    var bytes = if (append) offset else 0L
                    val body = response.body ?: throw IOException("Empty download")
                    body.byteStream().use { input ->
                        FileOutputStream(partial, append).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                checkActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                bytes += n
                                if (bytes > expectedSize) {
                                    partial.delete()
                                    throw IntegrityException("File larger than manifest")
                                }
                                output.write(buffer, 0, n)
                                progress(bytes)
                            }
                            output.fd.sync()
                        }
                    }
                }
            } finally {
                call.cancel()
            }
        }
        checkActive()
        if (partial.length() != expectedSize)
            throw IOException("Download interrupted; partial file preserved")
        if (FileIntegrity.sha256(partial) != hash) {
            partial.delete()
            throw IntegrityException("SHA-256 mismatch; retry from start")
        }
        try {
            validateAudio(partial)
        } catch (error: Exception) {
            partial.delete()
            throw IntegrityException("Invalid MP3: ${error.message}")
        }
        checkActive()
        Files.move(
            partial.toPath(),
            final.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING,
        )
        progress(expectedSize)
        return final
    }
}

object SyncPlan {
    data class FileRecord(val id: String, val hash: String, val exists: Boolean)

    fun pending(remote: List<Pair<String, String>>, local: List<FileRecord>): List<String> {
        val indexed = local.associateBy { it.id }
        return remote
            .filter { (id, hash) ->
                val old = indexed[id]
                old == null || !old.exists || old.hash != hash
            }
            .map { it.first }
    }
}
