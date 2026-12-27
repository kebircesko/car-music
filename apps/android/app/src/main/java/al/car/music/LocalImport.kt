package al.car.music

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock

/** Songs added on the device itself; the server does not know about them. */
val SongEntity.isLocal
    get() = id.startsWith("local-")

data class ImportProgress(
    val done: Int,
    val total: Int,
    /** Set while downloading from a link. */
    val percent: Int? = null,
)

data class ImportResult(val added: Int, val existing: Int, val failed: Int)

object LocalImport {
    private val commit = kotlinx.coroutines.sync.Mutex()
    private val extensions = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav")

    private val videos = setOf("mp4", "m4v", "mov", "mkv", "webm", "3gp")

    fun isVideo(name: String, mime: String?) =
        mime?.startsWith("video/") == true ||
            name.substringAfterLast('.', "").lowercase() in videos

    fun isAudio(name: String, mime: String?) =
        mime?.startsWith("audio/") == true || name.substringAfterLast('.', "").lowercase() in extensions

    /** Every audio file in a chosen folder, including its subfolders. */
    fun filesIn(context: Context, tree: Uri): List<Uri> {
        val found = mutableListOf<Uri>()
        val folders = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree) to 0))
        while (folders.isNotEmpty() && found.size < 10000) {
            val (folder, depth) = folders.removeFirst()
            context.contentResolver
                .query(
                    DocumentsContract.buildChildDocumentsUriUsingTree(tree, folder),
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                    ),
                    null,
                    null,
                    null,
                )
                ?.use { rows ->
                    while (rows.moveToNext()) {
                        val id = rows.getString(0)
                        val name = rows.getString(1).orEmpty()
                        val mime = rows.getString(2)
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (depth < 8) folders.add(id to depth + 1)
                        } else if (!name.startsWith(".") &&
                                (isAudio(name, mime) || isVideo(name, mime))
                        )
                            found += DocumentsContract.buildDocumentUriUsingTree(tree, id)
                    }
                }
        }
        return found
    }

    suspend fun run(
        app: CarMusicApp,
        uris: List<Uri>,
        progress: (ImportProgress) -> Unit,
    ): ImportResult {
        val partials = File(app.filesDir, "downloads").apply { mkdirs() }
        // Leftovers of an interrupted import; a phone upload may be writing a fresh one right now.
        val old = System.currentTimeMillis() - 60 * 60 * 1000
        partials
            .listFiles()
            ?.filter { it.name.startsWith("import-") && it.lastModified() < old }
            ?.forEach { it.delete() }
        var added = 0
        var existing = 0
        var failed = 0
        uris.forEachIndexed { index, uri ->
            currentCoroutineContext().ensureActive()
            progress(ImportProgress(index, uris.size))
            try {
                val input =
                    app.contentResolver.openInputStream(uri) ?: throw IOException("Unreadable file")
                if (add(app, displayName(app, uri), input)) added++ else existing++
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                android.util.Log.w("LocalImport", "Import failed", error)
                failed++
            }
        }
        return ImportResult(added, existing, failed)
    }

    /** Copies one song into the library; false when it is already there. */
    suspend fun add(app: CarMusicApp, name: String, source: InputStream): Boolean {
        val temp =
            File(
                File(app.filesDir, "downloads").apply { mkdirs() },
                "import-${UUID.randomUUID()}",
            )
        return try {
            val sha = source.use { copy(app, it, temp) }
            commit.withLock { store(app, name, temp, sha) }
        } finally {
            temp.delete()
        }
    }

    private fun copy(app: CarMusicApp, input: InputStream, temp: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
            temp.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (app.filesDir.usableSpace < 64L * 1024 * 1024) throw IOException("Low storage")
                    digest.update(buffer, 0, n)
                    output.write(buffer, 0, n)
                }
                output.fd.sync()
            }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private suspend fun store(app: CarMusicApp, name: String, temp: File, sha: String): Boolean {
        val dao = app.db.music()
        val music = File(app.filesDir, "music").apply { mkdirs() }
        val final = File(music, "$sha.mp3")
        // Sound taken from a video has its own hash, but its file is named after the video.
        val known = dao.songs().firstOrNull { it.sha256 == sha || it.localPath == final.path }
        if (known?.localPath?.let { File(it).isFile } == true) return false
        val id = known?.id ?: "local-${UUID.randomUUID()}"
        val sound = File(temp.path + "-sound")
        val metadata = MediaMetadataRetriever()
        try {
            metadata.setDataSource(temp.path)
            fun tag(key: Int) = metadata.extractMetadata(key)?.trim()?.take(300).orEmpty()
            val video = tag(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            if (video) VideoAudio.extract(temp, sound)
            else if (tag(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != "yes")
                throw IOException("Not playable audio")
            val ready = if (video) sound else temp
            val duration = if (video) duration(sound) else duration(metadata)
            if (duration <= 0) throw IOException("Not playable audio")
            val title = tag(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val picture =
                (metadata.embeddedPicture ?: if (video) VideoAudio.cover(metadata, duration) else null)
                    ?.takeIf { it.size <= 2 * 1024 * 1024 }
            val size = ready.length()
            val hash = if (video) FileIntegrity.sha256(sound) else sha
            Files.move(
                ready.toPath(),
                final.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
            if (known != null) {
                dao.excludeOffline(id, false)
                dao.ready(id, final.path, hash, known.artworkPath)
                return true
            }
            val art =
                picture?.let { bytes -> File(music, "$id-1.art").apply { writeBytes(bytes) }.path }
            dao.save(
                SongEntity(
                    id = id,
                    title = title.ifEmpty { name.substringBeforeLast('.').ifBlank { "Audio" } },
                    artist = tag(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                    album = tag(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                    duration = duration / 1000.0,
                    size = size,
                    sha256 = hash,
                    version = 1,
                    updatedAt = Instant.now().toString(),
                    localPath = final.path,
                    localSha256 = hash,
                    artworkPath = art,
                    downloadedBytes = size,
                    state = "ready",
                    addedAt = System.currentTimeMillis(),
                )
            )
        } finally {
            metadata.release()
            sound.delete()
        }
        return true
    }

    private fun duration(metadata: MediaMetadataRetriever): Long =
        metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0

    private fun duration(file: File): Long {
        val metadata = MediaMetadataRetriever()
        return try {
            metadata.setDataSource(file.path)
            duration(metadata)
        } finally {
            metadata.release()
        }
    }

    private fun displayName(context: Context, uri: Uri): String =
        runCatching {
                context.contentResolver
                    .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            }
            .getOrNull()
            ?: uri.lastPathSegment.orEmpty().substringAfterLast('/')
}
