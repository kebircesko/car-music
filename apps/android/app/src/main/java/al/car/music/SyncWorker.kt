package al.car.music

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.room.withTransaction
import androidx.work.*
import com.google.gson.Gson
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

class SyncWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    companion object {
        private val lock = Mutex()
        suspend fun <T> withLibraryLock(block: suspend () -> T): T = lock.withLock { block() }
    }

    private val app = context.musicApp
    private val dao = app.db.music()
    private val root = File(context.filesDir, "music").apply { mkdirs() }
    private val partialRoot = File(context.filesDir, "downloads").apply { mkdirs() }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                "downloads",
                localizedText(
                    applicationContext,
                    applicationContext.musicApp.settings.language,
                    "Shkarkimet e muzikës",
                ),
                NotificationManager.IMPORTANCE_LOW,
            )
        )
        val notification =
            NotificationCompat.Builder(applicationContext, "downloads")
                .setContentTitle(
                    localizedText(
                        applicationContext,
                        applicationContext.musicApp.settings.language,
                        "Car Music · Sinkronizim",
                    )
                )
                .setContentText(
                    localizedText(
                        applicationContext,
                        applicationContext.musicApp.settings.language,
                        "Po shkarkohen këngët për përdorim offline",
                    )
                )
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setOngoing(true)
                .build()
        return if (Build.VERSION.SDK_INT >= 29)
            ForegroundInfo(200, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(200, notification)
    }

    override suspend fun doWork(): Result {
        app.reportDevice()
        return try {
            syncLibrary()
        } finally {
            withContext(NonCancellable) { app.reportDevice() }
        }
    }

    private suspend fun syncLibrary(): Result =
        lock.withLock {
            if (app.settings.paused) return@withLock Result.success()
            try {
                val response =
                    app.network
                        .api()
                        .manifest(
                            if (app.settings.manifestVersion > 0)
                                "\"manifest-${app.settings.manifestVersion}\""
                            else null
                        )
                if (response.code() != 304) {
                    if (!response.isSuccessful) {
                        if (response.code() == 401) throw AuthenticationException()
                        throw IOException("Manifest HTTP ${response.code()}")
                    }
                    val manifest =
                        response.body()
                            ?: throw IOException(
                                localizedText(
                                    applicationContext,
                                    applicationContext.musicApp.settings.language,
                                    "Manifest bosh",
                                )
                            )
                    require(
                        manifest.songs.size <= 10000 &&
                            manifest.songs.map { it.id }.toSet().size == manifest.songs.size
                    )
                    require(
                        manifest.songs.all {
                            it.id.matches(Regex("[a-fA-F0-9-]{36}")) &&
                                it.sha256.matches(Regex("[a-f0-9]{64}")) &&
                                it.size > 0
                        }
                    )
                    app.db.withTransaction {
                        val old = dao.songs().associateBy { it.id }
                        val ids = manifest.songs.map { it.id }.toSet()
                        // A song added here and later uploaded comes back with a server id: the
                        // local copy becomes that song instead of appearing twice.
                        val local = old.values.filter { it.isLocal }.associateBy { it.sha256 }
                        val adopted =
                            manifest.songs
                                .filter { it.id !in old }
                                .mapNotNull { r -> local[r.sha256]?.let { it.id to r.id } }
                                .toMap()
                        dao.saveAll(
                            manifest.songs.map { remote ->
                                val prior = old[remote.id] ?: local[remote.sha256]
                                SongEntity(
                                    remote.id,
                                    remote.title,
                                    remote.artist,
                                    remote.album,
                                    remote.duration,
                                    remote.size,
                                    remote.sha256,
                                    remote.version,
                                    remote.updatedAt,
                                    remote.artworkEndpoint != null,
                                    localPath = prior?.localPath,
                                    localSha256 = prior?.localSha256,
                                    artworkPath =
                                        if (
                                            prior?.version == remote.version &&
                                                remote.artworkEndpoint != null
                                        )
                                            prior.artworkPath
                                        else null,
                                    loudnessGainDb =
                                        remote.loudnessGainDb?.takeIf {
                                            it.isFinite() && it in -24.0..6.0
                                        },
                                    favorite = prior?.favorite ?: false,
                                    addedAt = prior?.addedAt ?: System.currentTimeMillis(),
                                    playCount = prior?.playCount ?: 0,
                                    lastPlayedAt = prior?.lastPlayedAt ?: 0,
                                    offlineExcluded = prior?.offlineExcluded ?: false,
                                    downloadedBytes =
                                        if (prior?.sha256 == remote.sha256) prior.downloadedBytes
                                        else 0,
                                    state =
                                        if (
                                            prior?.localSha256 == remote.sha256 &&
                                                prior.localPath?.let { File(it).isFile } == true
                                        )
                                            "ready"
                                        else "pending",
                                )
                            }
                        )
                        for (song in old.values.filter { it.id !in ids && !it.isLocal }) dao.save(
                            song.copy(remoteRemoved = true)
                        )
                        if (adopted.isNotEmpty()) {
                            for (list in dao.playlists().filter { !it.remote }) {
                                val ids = playlistIds(list)
                                if (ids.any { it in adopted })
                                    dao.savePlaylist(
                                        list.copy(songIds = Gson().toJson(ids.map { adopted[it] ?: it }))
                                    )
                            }
                            for (id in adopted.keys) dao.delete(id)
                        }
                        dao.clearRemotePlaylists()
                        for (list in manifest.playlists) dao.savePlaylist(
                            PlaylistEntity(list.id, list.name, Gson().toJson(list.songIds), true)
                        )
                    }
                    app.settings.manifestVersion = manifest.version
                }
                currentCoroutineContext().ensureActive()
                // Recover crash between atomic finalization and DB commit, and detect missing
                // files.
                val all = 
                    dao.songs().filter { !it.remoteRemoved && !it.offlineExcluded && !it.isLocal }
                val pending = mutableListOf<SongEntity>()
                val pendingIds =
                    SyncPlan.pending(
                            all.map { it.id to it.sha256 },
                            all.map { song ->
                                SyncPlan.FileRecord(
                                    song.id,
                                    song.localSha256 ?: "",
                                    song.localPath?.let {
                                        File(it).isFile && File(it).length() == song.size
                                    } == true,
                                )
                            },
                        )
                        .toSet()
                for (song in all) {
                    val final = File(root, "${song.sha256}.mp3")
                    if (song.id !in pendingIds) continue
                    if (
                        withContext(Dispatchers.IO) {
                            FileIntegrity.valid(final, song.size, song.sha256)
                        }
                    )
                        dao.ready(song.id, final.path, song.sha256, song.artworkPath)
                    else pending.add(song)
                }

                // Whole-batch reservation includes partial files and protects both download lanes.
                val required =
                    pending.sumOf { song ->
                        (song.size - File(partialRoot, "${song.id}-${song.sha256}.part").length())
                            .coerceAtLeast(0)
                    }
                if (
                    StatFs(applicationContext.filesDir.path).availableBytes <
                        required + 64L * 1024 * 1024
                ) {
                    for (song in pending) dao.progress(
                        song.id,
                        File(partialRoot, "${song.id}-${song.sha256}.part").length(),
                        "failed",
                        localizedText(
                            applicationContext,
                            applicationContext.musicApp.settings.language,
                            "Nuk ka hapësirë të mjaftueshme",
                        ),
                    )
                    return@withLock Result.retry()
                }
                // Starting and instantly stopping a foreground service can make Android kill the
                // app, so show it only when there is something to download.
                if (pending.isNotEmpty())
                    try {
                        setForeground(getForegroundInfo())
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: IllegalStateException) {
                        // Not allowed from the background on Android 12+: download without it.
                    }
                val failed = AtomicBoolean(false)
                val authenticationFailed = AtomicBoolean(false)
                val semaphore = Semaphore(2)
                coroutineScope {
                    pending
                        .map { song ->
                            async(Dispatchers.IO) {
                                semaphore.withPermit {
                                    if (app.settings.paused || isStopped)
                                        throw CancellationException(
                                            localizedText(
                                                applicationContext,
                                                applicationContext.musicApp.settings.language,
                                                "Sinkronizimi u ndal",
                                            )
                                        )
                                    val partial =
                                        File(partialRoot, "${song.id}-${song.sha256}.part")
                                    try {
                                        dao.progress(song.id, partial.length(), "downloading")
                                        var updatedAt = 0L
                                        val job = currentCoroutineContext()[Job]!!
                                        val file =
                                            DownloadEngine(app.network.client)
                                                .download(
                                                    app.settings.baseUrl +
                                                        "api/songs/${song.id}/download",
                                                    song.size,
                                                    song.sha256,
                                                    partial,
                                                    File(root, "${song.sha256}.mp3"),
                                                    checkActive = {
                                                        job.ensureActive()
                                                        if (app.settings.paused || isStopped)
                                                            throw CancellationException()
                                                    },
                                                    validateAudio = { path ->
                                                        val metadata = MediaMetadataRetriever()
                                                        try {
                                                            metadata.setDataSource(path.path)
                                                            if (
                                                                (metadata
                                                                    .extractMetadata(
                                                                        MediaMetadataRetriever
                                                                            .METADATA_KEY_DURATION
                                                                    )
                                                                    ?.toLongOrNull() ?: 0) <= 0
                                                            )
                                                                throw IOException(
                                                                    localizedText(
                                                                        applicationContext,
                                                                        applicationContext.musicApp
                                                                            .settings
                                                                            .language,
                                                                        "Audio pa kohëzgjatje",
                                                                    )
                                                                )
                                                        } finally {
                                                            metadata.release()
                                                        }
                                                    },
                                                    progress = { bytes ->
                                                        val now = System.currentTimeMillis()
                                                        if (
                                                            now - updatedAt >= 1500 ||
                                                                bytes == song.size
                                                        ) {
                                                            updatedAt = now
                                                            runBlocking {
                                                                dao.progress(
                                                                    song.id,
                                                                    bytes,
                                                                    "downloading",
                                                                )
                                                            }
                                                        }
                                                    },
                                                )
                                        dao.ready(song.id, file.path, song.sha256, song.artworkPath)
                                    } catch (error: CancellationException) {
                                        withContext(NonCancellable) {
                                            dao.progress(song.id, partial.length(), "paused")
                                        }
                                        throw error
                                    } catch (error: Exception) {
                                        failed.set(true)
                                        if (error is AuthenticationException)
                                            authenticationFailed.set(true)
                                        dao.progress(
                                            song.id,
                                            partial.length(),
                                            "failed",
                                            error.message?.take(250),
                                        )
                                    }
                                }
                            }
                        }
                        .awaitAll()
                }
                for (song in
                    dao.songs().filter {
                        !it.remoteRemoved && !it.offlineExcluded &&
                            it.localPath != null &&
                            it.hasArtwork &&
                            it.artworkPath == null
                    }) {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            app.network.client
                                .newCall(
                                    okhttp3.Request.Builder()
                                        .url(app.settings.baseUrl + "api/songs/${song.id}/artwork")
                                        .build()
                                )
                                .execute()
                                .use { response ->
                                    if (
                                        response.isSuccessful &&
                                            (response.body?.contentLength() ?: Long.MAX_VALUE) <=
                                                2 * 1024 * 1024
                                    ) {
                                        val bytes = response.body!!.bytes()
                                        if (bytes.size <= 2 * 1024 * 1024) {
                                            val bounds =
                                                android.graphics.BitmapFactory.Options().apply {
                                                    inJustDecodeBounds = true
                                                }
                                            android.graphics.BitmapFactory.decodeByteArray(
                                                bytes,
                                                0,
                                                bytes.size,
                                                bounds,
                                            )
                                            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                                                val art =
                                                    File(root, "${song.id}-${song.version}.art")
                                                art.writeBytes(bytes)
                                                dao.artwork(song.id, art.path)
                                                root
                                                    .listFiles()
                                                    ?.filter {
                                                        it.name.startsWith(song.id + "-") &&
                                                            it.extension == "art" &&
                                                            it != art
                                                    }
                                                    ?.forEach { it.delete() }
                                            }
                                        }
                                    }
                                }
                        }
                    }
                }
                if (!failed.get() && !authenticationFailed.get())
                    app.settings.lastSyncAt = java.time.Instant.now().toString()
                if (authenticationFailed.get()) Result.failure()
                else if (failed.get()) Result.retry() else Result.success()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val data =
                    workDataOf(
                        "error" to
                            (error.message
                                ?: localizedText(
                                    applicationContext,
                                    applicationContext.musicApp.settings.language,
                                    "Gabim sinkronizimi",
                                ))
                    )
                setProgress(data)
                if (error is AuthenticationException) Result.failure(data) else Result.retry()
            }
        }
}
