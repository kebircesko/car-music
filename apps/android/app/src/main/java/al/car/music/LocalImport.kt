package al.car.music

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Songs added on the device itself; the server does not know about them. */
val SongEntity.isLocal
    get() = id.startsWith("local-")

data class ImportProgress(val done: Int, val total: Int)

data class ImportResult(val added: Int, val existing: Int, val failed: Int)

object LocalImport {
    private val extensions = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav")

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
                        } else if (!name.startsWith(".") && isAudio(name, mime))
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
        partials.listFiles()?.filter { it.name.startsWith("import-") }?.forEach { it.delete() }
        var added = 0
        var existing = 0
        var failed = 0
        uris.forEachIndexed { index, uri ->
            currentCoroutineContext().ensureActive()
            progress(ImportProgress(index, uris.size))
            val temp = File(partials, "import-${UUID.randomUUID()}")
            try {
                if (add(app, uri, temp)) added++ else existing++
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                android.util.Log.w("LocalImport", "Import failed", error)
                failed++
            } finally {
                temp.delete()
            }
        }
        return ImportResult(added, existing, failed)
    }

    private suspend fun add(app: CarMusicApp, uri: Uri, temp: File): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        (app.contentResolver.openInputStream(uri) ?: throw IOException("Unreadable file")).use {
            input ->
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
        }
        val sha = digest.digest().joinToString("") { "%02x".format(it) }
        val dao = app.db.music()
        val known = dao.songs().firstOrNull { it.sha256 == sha }
        if (known?.localPath?.let { File(it).isFile } == true) return false
        val size = temp.length()
        val id = known?.id ?: "local-${UUID.randomUUID()}"
        val music = File(app.filesDir, "music").apply { mkdirs() }
        val metadata = MediaMetadataRetriever()
        try {
            metadata.setDataSource(temp.path)
            fun tag(key: Int) = metadata.extractMetadata(key)?.trim()?.take(300).orEmpty()
            val duration = tag(MediaMetadataRetriever.METADATA_KEY_DURATION).toLongOrNull() ?: 0
            if (duration <= 0) throw IOException("Not playable audio")
            val title = tag(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val picture = metadata.embeddedPicture?.takeIf { it.size <= 2 * 1024 * 1024 }
            val final = File(music, "$sha.mp3")
            Files.move(
                temp.toPath(),
                final.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
            if (known != null) {
                dao.excludeOffline(id, false)
                dao.ready(id, final.path, sha, known.artworkPath)
                return true
            }
            val art =
                picture?.let { bytes -> File(music, "$id-1.art").apply { writeBytes(bytes) }.path }
            dao.save(
                SongEntity(
                    id = id,
                    title = title.ifEmpty { displayName(app, uri) },
                    artist = tag(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                    album = tag(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                    duration = duration / 1000.0,
                    size = size,
                    sha256 = sha,
                    version = 1,
                    updatedAt = Instant.now().toString(),
                    localPath = final.path,
                    localSha256 = sha,
                    artworkPath = art,
                    downloadedBytes = size,
                    state = "ready",
                    addedAt = System.currentTimeMillis(),
                )
            )
        } finally {
            metadata.release()
        }
        return true
    }

    private fun displayName(context: Context, uri: Uri): String =
        runCatching {
                context.contentResolver
                    .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            }
            .getOrNull()
            .orEmpty()
            .substringBeforeLast('.')
            .ifBlank { "Audio" }
}
