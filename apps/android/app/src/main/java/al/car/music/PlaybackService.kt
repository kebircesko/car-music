package al.car.music

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.gson.Gson
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

fun SongEntity.mediaItem(): MediaItem {
    require(localPath != null && File(localPath).isFile) { "Kënga nuk është shkarkuar" }
    val labels = MetadataLabels.resolve(title, artist)
    return MediaItem.Builder()
        .setMediaId(id)
        .setUri(android.net.Uri.fromFile(File(localPath)))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(labels.title)
                .setArtist(labels.artist)
                .setAlbumTitle(album)
                .setExtras(
                    android.os.Bundle().apply { loudnessGainDb?.let { putDouble("gainDb", it) } }
                )
                .setArtworkUri(artworkPath?.let { android.net.Uri.fromFile(File(it)) })
                .build()
        )
        .build()
}

class PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null
    private val listening = ListeningCounter()
    private lateinit var effects: AudioEffects
    private val scope = 
        CoroutineScope(
            SupervisorJob() +
                Dispatchers.Main.immediate +
                CoroutineExceptionHandler { _, error ->
                    android.util.Log.e("PlaybackService", "Background task failed", error)
                }
        )
    private var failures = 0
    private var outputFailed = false

    override fun onCreate() {
        super.onCreate()
        player =
            ExoPlayer.Builder(this).build().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    true,
                )
                setHandleAudioBecomingNoisy(true)
                shuffleModeEnabled = musicApp.settings.shuffle
                repeatMode = musicApp.settings.repeatMode
                playWhenReady = false
            }
        effects = AudioEffects(player, musicApp.settings)
        val activity =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        session = MediaSession.Builder(this, player).setSessionActivity(activity)
            .setCallback(object : MediaSession.Callback {
                @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
                override fun onMediaButtonEvent(
                    session: MediaSession,
                    controllerInfo: MediaSession.ControllerInfo,
                    intent: Intent,
                ): Boolean {
                    if (intent.action != Intent.ACTION_MEDIA_BUTTON) return false
                    val key = androidx.core.content.IntentCompat.getParcelableExtra(
                        intent, Intent.EXTRA_KEY_EVENT, android.view.KeyEvent::class.java
                    ) ?: return false
                    if (key.action == android.view.KeyEvent.ACTION_DOWN) player.wakeIfIdle()
                    // Play/pause, stop, volume and headset clicks retain Media3/system handling.
                    return SteeringButtons.handle(player, key.keyCode, key.action, key.repeatCount)
                }
            }).build()
        player.addListener(
            object : Player.Listener {
                @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    effects.attach(audioSessionId)
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    recordListening()
                    listening.restartOccurrence()
                    val extras = mediaItem?.mediaMetadata?.extras
                    effects.track(
                        if (extras?.containsKey("gainDb") == true) extras.getDouble("gainDb")
                        else null
                    )
                }

                override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                    val extras = mediaMetadata.extras
                    effects.track(
                        if (extras?.containsKey("gainDb") == true) extras.getDouble("gainDb")
                        else null
                    )
                }

                override fun onEvents(player: Player, events: Player.Events) {
                    val extras = player.currentMediaItem?.mediaMetadata?.extras
                    effects.track(
                        if (extras?.containsKey("gainDb") == true) extras.getDouble("gainDb")
                        else null
                    )
                    recordListening()
                    if (events.contains(Player.EVENT_TIMELINE_CHANGED)) queueChanged = true
                    if (events.contains(Player.EVENT_TIMELINE_CHANGED) ||
                        events.contains(Player.EVENT_IS_PLAYING_CHANGED)) persist()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    // This song opened, so earlier damaged ones no longer count.
                    if (playbackState == Player.STATE_READY && !outputFailed) failures = 0
                }

                override fun onPlayerError(error: PlaybackException) {
                    val id = player.currentMediaItem?.mediaId ?: return
                    if (++failures > 5) {
                        failures = 0
                        player.pause()
                        return
                    }
                    // Audio output errors (5xxx) come from the head unit, not from the song.
                    val outputError = error.errorCode in 5000..5999
                    outputFailed = outputError
                    scope.launch {
                        if (outputError) delay(1000)
                        else withContext(Dispatchers.IO) { markIfDamaged(id) }
                        if (
                            player.currentMediaItem?.mediaId != id ||
                                player.playbackState != Player.STATE_IDLE
                        )
                            return@launch
                        if (!outputError) player.skipCircular(next = true)
                        player.prepare()
                    }
                }
            }
        )
        scope.launch {
            musicApp.db.music().observeSongs()
                .map { library -> library.filter { it.offlineExcluded }.map { it.id }.toSet() }
                .distinctUntilChanged()
                .collect { excluded ->
                for (i in player.mediaItemCount - 1 downTo 0)
                    if (player.getMediaItemAt(i).mediaId in excluded) player.removeMediaItem(i)
            }
        }
        scope.launch {
            val songs =
                withContext(Dispatchers.IO) {
                    OfflineLibrary.playable(musicApp.db.music().songs()).associateBy { it.id }
                }
            val stored =
                try {
                    Gson().fromJson(musicApp.settings.queue, Array<String>::class.java).toList()
                } catch (_: Exception) {
                    emptyList()
                }
            val queue = stored.mapNotNull { songs[it] }.ifEmpty { songs.values.toList() }
            if (queue.isNotEmpty() && player.mediaItemCount == 0) {
                val index =
                    queue.indexOfFirst { it.id == musicApp.settings.lastSong }.coerceAtLeast(0)
                val position = musicApp.settings.lastPosition
                val items = withContext(Dispatchers.IO) { queue.map { it.mediaItem() } }
                if (player.mediaItemCount == 0) {
                    player.setMediaItems(items, index, position)
                    // Restores position, never starts playback without a user action.
                    player.prepare()
                }
            }
            var tick = 0
            while (isActive) {
                delay(1000)
                recordListening()
                if (player.isPlaying && player.currentPosition > 5000) {
                    failures = 0
                    outputFailed = false
                }
                if (++tick % 10 == 0) persist() // Every 10s: avoids flooding slow car flash storage.
            }
        }
    }

    private suspend fun markIfDamaged(id: String) {
        val song = musicApp.db.music().song(id) ?: return
        val path = song.localPath?.let { File(it) } ?: return
        if (FileIntegrity.valid(path, song.size, song.localSha256 ?: song.sha256)) return
        if (song.isLocal) return // The server has no copy to download again.
        path.delete()
        musicApp.db
            .music()
            .save(
                song.copy(
                    localPath = null,
                    localSha256 = null,
                    state = "failed",
                    downloadedBytes = 0,
                    error = "Skedari lokal është dëmtuar; sinkronizo përsëri",
                )
            )
    }

    private fun recordListening() {
        val id = listening.sample(
            player.currentMediaItem?.mediaId.orEmpty(), player.isPlaying,
            player.duration, android.os.SystemClock.elapsedRealtime(),
        ) ?: return
        scope.launch { musicApp.db.music().recordPlay(id, System.currentTimeMillis()) }
    }

    private var queueChanged = true
    private var savedSong = ""
    private var savedPosition = -1L

    private fun persist() {
        if (player.mediaItemCount == 0) return
        val settings = musicApp.settings
        val song = player.currentMediaItem?.mediaId ?: ""
        val position = player.currentPosition.coerceAtLeast(0)
        // Write only what changed: each write rewrites the whole preferences file.
        if (song != savedSong) settings.lastSong = song.also { savedSong = it }
        if (position != savedPosition) settings.lastPosition = position.also { savedPosition = it }
        if (queueChanged) {
            queueChanged = false
            settings.queue =
                Gson()
                    .toJson((0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId })
        }
        if (settings.shuffle != player.shuffleModeEnabled) settings.shuffle = player.shuffleModeEnabled
        if (settings.repeatMode != player.repeatMode) settings.repeatMode = player.repeatMode
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        if (controllerInfo.packageName == packageName || controllerInfo.isTrusted) session else null

    override fun onDestroy() {
        persist()
        scope.cancel()
        session?.release()
        effects.release()
        player.release()
        super.onDestroy()
    }
}
