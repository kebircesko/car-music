package al.car.music

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source

data class SharedSong(
    val key: String,
    val title: String,
    val artist: String,
    val size: Long,
    /** Hash of 64 KB from the middle; together with the size it identifies the file. */
    val print: String,
)

data class SongOffer(val deviceId: String, val name: String, val songs: List<SharedSong>)

data class WantedSongs(val wanted: List<String>)

data class SongDone(val deviceId: String, val key: String, val error: String?)

data class ShareState(val offered: Int = 0, val sending: Int = 0, val connected: Boolean = false)

/**
 * Tells the laptop panel which songs this phone has and sends those the panel asks for. Works only
 * after the user turns it on, and only while the app is open.
 */
class PhoneShare(private val app: CarMusicApp, private val changed: (ShareState) -> Unit) {
    private class Source(
        val key: String,
        val title: String,
        val artist: String,
        val size: Long,
        val name: String,
        val open: () -> InputStream?,
    )

    private val prints = mutableMapOf<String, String>()

    private class Rejected(message: String) : Exception(message)

    private var sources = emptyMap<String, Source>()
    private var offeredAt = 0L
    private val interruptions = mutableMapOf<String, Int>()

    /** One round; returns how long to wait before the next. */
    suspend fun round(): Long {
        val api = app.network.api()
        val id = app.settings.deviceId
        val now = android.os.SystemClock.elapsedRealtime()
        if (offeredAt == 0L || now - offeredAt > REFRESH_MS) offer(api, id)
        var response = api.wanted(id)
        if (response.code() == 404) { // The server was restarted.
            offer(api, id)
            response = api.wanted(id)
        }
        if (!response.isSuccessful) throw IOException("HTTP ${response.code()}")
        val wanted = response.body()?.wanted.orEmpty()
        changed(ShareState(sources.size, wanted.size, true))
        // One song per round, so a stop pressed in the panel takes effect immediately.
        val key = wanted.firstOrNull() ?: return 4_000
        val error =
            try {
                upload(sources[key] ?: throw Rejected("Skedari nuk gjendet më"))
                null
            } catch (e: Rejected) {
                e.message.orEmpty()
            } catch (e: IOException) {
                val count = (interruptions[key] ?: 0) + 1
                interruptions[key] = count
                if (count < 3) throw e
                "Lidhja u ndërpre"
            }
        interruptions.remove(key)
        api.done(SongDone(id, key, error?.take(300)))
        return 0
    }

    private suspend fun offer(api: MusicApi, id: String) {
        val songs = mutableMapOf<String, SharedSong>()
        val found = mutableMapOf<String, Source>()
        val seen = mutableSetOf<Pair<Long, String>>()
        for (source in (mediaStore() + ownSongs()).take(5000)) {
            currentCoroutineContext().ensureActive()
            val id = "${source.key}-${source.size}"
            val print =
                prints[id]
                    ?: runCatching { source.open()?.use { middlePrint(it, source.size) } }.getOrNull()
                    ?: continue
            prints[id] = print
            // The same file can be both on the phone and imported into the app.
            if (!seen.add(source.size to print)) continue
            found[source.key] = source
            songs[source.key] =
                SharedSong(source.key, source.title, source.artist, source.size, print)
        }
        sources = found
        val response =
            api.offer(SongOffer(id, app.settings.deviceName, songs.values.toList()))
        if (!response.isSuccessful) throw IOException("HTTP ${response.code()}")
        offeredAt = android.os.SystemClock.elapsedRealtime()
    }

    private fun mediaStore(): List<Source> {
        val found = mutableListOf<Source>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        app.contentResolver
            .query(
                collection,
                arrayOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.SIZE,
                    MediaStore.Audio.Media.DISPLAY_NAME,
                ),
                // The server library accepts MP3 only; IS_MUSIC leaves out ringtones.
                "${MediaStore.Audio.Media.IS_MUSIC}!=0 AND ${MediaStore.Audio.Media.MIME_TYPE}=?",
                arrayOf("audio/mpeg"),
                MediaStore.Audio.Media.TITLE,
            )
            ?.use { rows ->
                while (rows.moveToNext()) {
                    val size = rows.getLong(3)
                    if (size <= 0) continue
                    val uri: Uri = ContentUris.withAppendedId(collection, rows.getLong(0))
                    val name = rows.getString(4) ?: "Audio.mp3"
                    val artist = rows.getString(2).orEmpty().takeIf { it != "<unknown>" }.orEmpty()
                    val title = rows.getString(1) ?: name
                    found +=
                        Source(
                            "media-${rows.getLong(0)}",
                            title.take(300),
                            artist.take(300),
                            size,
                            name,
                        ) {
                            app.contentResolver.openInputStream(uri)
                        }
                }
            }
        return found
    }

    /** Songs added inside Car Music (USB, phone, video) live in private storage. */
    private suspend fun ownSongs(): List<Source> =
        app.db.music().songs().filter { it.isLocal }.mapNotNull { song ->
            val file = song.localPath?.let { File(it) }?.takeIf { it.isFile } ?: return@mapNotNull null
            if (!runCatching { isMp3(file) }.getOrDefault(false)) return@mapNotNull null
            val name = if (song.artist.isBlank()) song.title else "${song.artist} - ${song.title}"
            Source(
                song.id,
                song.title,
                song.artist,
                file.length(),
                "$name.mp3",
            ) {
                file.inputStream()
            }
        }

    private fun upload(source: Source) {
        val opened =
            try {
                source.open()
            } catch (_: Exception) {
                null
            }
        (opened ?: throw Rejected("Skedari nuk lexohet")).close()
        val body =
            object : RequestBody() {
                override fun contentType() = "audio/mpeg".toMediaType()

                override fun writeTo(sink: BufferedSink) {
                    (source.open() ?: throw IOException("Unreadable file")).source().use {
                        sink.writeAll(it)
                    }
                }
            }
        val name = if (source.name.endsWith(".mp3", true)) source.name else source.name + ".mp3"
        val request =
            Request.Builder()
                .url(app.settings.baseUrl + "api/songs/upload")
                .post(
                    MultipartBody.Builder()
                        .setType(MultipartBody.FORM)
                        .addFormDataPart("files", name, body)
                        .build()
                )
                .build()
        app.network.client.newCall(request).execute().use {
            when {
                it.isSuccessful -> Unit
                it.code == 413 -> throw Rejected("Skedar shumë i madh")
                it.code == 422 || it.code == 400 -> throw Rejected("MP3 e pavlefshme")
                else -> throw IOException("HTTP ${it.code}")
            }
        }
    }

    companion object {
        private const val REFRESH_MS = 60_000L

        val permission =
            if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
            else Manifest.permission.READ_EXTERNAL_STORAGE

        fun permitted(context: Context) =
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

        fun middlePrint(input: InputStream, size: Long): String {
            var skip = size / 2
            while (skip > 0) {
                val n = input.skip(skip)
                if (n > 0) skip -= n else if (input.read() >= 0) skip-- else break
            }
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(8192)
            var left = 65536
            while (left > 0) {
                val n = input.read(buffer, 0, minOf(left, buffer.size))
                if (n < 0) break
                digest.update(buffer, 0, n)
                left -= n
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        fun isMp3(file: File): Boolean = file.inputStream().use { isMp3(it) }

        /** An ID3 tag or an MPEG "layer III" frame; tells MP3 apart from MP4, WebM and AAC. */
        fun isMp3(input: InputStream): Boolean {
            val a = input.read()
            val b = input.read()
            val c = input.read()
            return (a == 'I'.code && b == 'D'.code && c == '3'.code) ||
                (a == 0xFF && b and 0xE6 == 0xE2)
        }
    }
}
