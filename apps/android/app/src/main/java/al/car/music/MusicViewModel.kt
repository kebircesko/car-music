@file:OptIn(kotlinx.coroutines.FlowPreview::class)

package al.car.music

import android.app.Application
import android.content.ComponentName
import android.media.AudioManager
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.work.WorkManager
import com.google.gson.Gson
import java.io.File
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class PlayerState(
    val id: String = "",
    val title: String = "",
    val artist: String = "",
    val playing: Boolean = false,
    val position: Long = 0,
    val duration: Long = 0,
    val shuffle: Boolean = false,
    val repeat: Int = 0,
    val artwork: String? = null,
    val queueIndex: Int = -1,
)

/** The part of the player state lists need; does not change every second. */
data class NowPlayingState(
    val id: String = "",
    val playing: Boolean = false,
    val queueIndex: Int = -1,
)

data class PhoneUploadState(val url: String, val received: Int = 0, val last: String = "")

data class PhoneGiveState(val code: String, val songs: Int, val given: Int = 0, val last: String = "")

data class StorageState(val used: Long = 0, val free: Long = 0, val partial: Long = 0)

class MusicViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as CarMusicApp
    val songs =
        app.db
            .music()
            .observeSongs()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val playlists =
        app.db
            .music()
            .observePlaylists()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val work =
        WorkManager.getInstance(app)
            .getWorkInfosByTagFlow(SyncScheduler.TAG)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private fun text(source: String, vararg arguments: Any) =
        localizedText(app, app.settings.language, source, *arguments)

    private val _player = MutableStateFlow(PlayerState())
    val player = _player.asStateFlow()
    val nowPlaying =
        _player
            .map { NowPlayingState(it.id, it.playing, it.queueIndex) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NowPlayingState())
    private val _storage = MutableStateFlow(StorageState())
    val storage = _storage.asStateFlow()
    private val _message = MutableStateFlow("")
    val message = _message.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _paused = MutableStateFlow(app.settings.paused)
    val paused = _paused.asStateFlow()
    private val _metered = MutableStateFlow(app.settings.metered)
    val metered = _metered.asStateFlow()
    private val _darkTheme = MutableStateFlow(app.settings.darkTheme)
    val darkTheme = _darkTheme.asStateFlow()
    private val _language = MutableStateFlow(app.settings.language)
    val language = _language.asStateFlow()
    private val _carMode = MutableStateFlow(app.settings.carMode)
    val carMode = _carMode.asStateFlow()
    private val _queue = MutableStateFlow<List<QueueEntry>>(emptyList())
    val queue = _queue.asStateFlow()

    private fun audioSnapshot() =
        AudioPreferences(
            app.settings.equalizerPreset,
            app.settings.normalizeVolume,
            app.settings.equalizerAvailable,
            app.settings.boostAvailable,
        )

    private val _audio = MutableStateFlow(audioSnapshot())
    val audio = _audio.asStateFlow()
    private val _deviceName = MutableStateFlow(app.settings.deviceName)
    val deviceName = _deviceName.asStateFlow()

    fun carMode(value: Boolean) {
        app.settings.carMode = value
        _carMode.value = value
    }

    fun equalizer(preset: String) {
        if (preset !in listOf("off", "flat", "bass", "vocal", "road")) return
        app.settings.equalizerPreset = preset
        _audio.value = audioSnapshot()
    }

    fun normalize(value: Boolean) {
        app.settings.normalizeVolume = value
        _audio.value = audioSnapshot()
    }

    fun deviceName(name: String) {
        if (name.isBlank()) return
        app.settings.deviceName = name
        _deviceName.value = app.settings.deviceName
        viewModelScope.launch { app.reportDevice() }
    }

    fun appearance(dark: Boolean) {
        app.settings.darkTheme = dark
        _darkTheme.value = dark
    }

    fun language(value: String) {
        app.settings.language = value
        _language.value = app.settings.language
    }

    val server
        get() = app.settings.baseUrl

    private var controller: MediaController? = null
    private val future =
        MediaController.Builder(
                app,
                SessionToken(app, ComponentName(app, PlaybackService::class.java)),
            )
            .buildAsync()

    init {
        future.addListener(
            {
                try {
                    controller = future.get()
                    controller?.addListener(
                        object : Player.Listener {
                            override fun onEvents(player: Player, events: Player.Events) {
                                updatePlayer()
                                if (events.contains(Player.EVENT_TIMELINE_CHANGED)) updateQueue()
                            }

                            override fun onPlayerError(
                                error: androidx.media3.common.PlaybackException
                            ) {
                                _message.value = text("Luajtja dështoi: %1\$s", error.errorCodeName)
                            }
                        }
                    )
                    updatePlayer()
                    updateQueue()
                } catch (e: Exception) {
                    _message.value = text("Lidhja me luajtësin dështoi: %1\$s", e.message.orEmpty())
                }
            },
            androidx.core.content.ContextCompat.getMainExecutor(app),
        )
        viewModelScope.launch {
            while (isActive) {
                updatePlayer()
                continueLastSong()
                _audio.value = audioSnapshot()
                delay(500)
            }
        }
        viewModelScope.launch {
            while (isActive) {
                app.reportDevice()
                delay(30000)
            }
        }
        viewModelScope.launch {
            songs.debounce(1500).collect { library ->
                val indexed = library.associateBy { it.id }
                controller?.let { c ->
                    for (i in 0 until c.mediaItemCount) {
                        val item = c.getMediaItemAt(i)
                        val song = indexed[item.mediaId] ?: continue
                        val metadata = item.mediaMetadata
                        val labels = MetadataLabels.resolve(song.title, song.artist)
                        val gain =
                            metadata.extras?.let {
                                if (it.containsKey("gainDb")) it.getDouble("gainDb") else null
                            }
                        if (
                            metadata.title?.toString() != labels.title ||
                                metadata.artist?.toString() != labels.artist ||
                                metadata.albumTitle?.toString() != song.album ||
                                metadata.artworkUri?.path != song.artworkPath ||
                                gain != song.loudnessGainDb
                        ) {
                            if (song.localPath != null && File(song.localPath).isFile)
                                c.replaceMediaItem(i, song.mediaItem())
                        }
                    }
                }
            }
        }
        // Disk accounting is throttled independently of per-song byte progress.
        viewModelScope.launch {
            while (isActive) {
                withContext(Dispatchers.IO) { refreshStorage() }
                delay(15000)
            }
        }
    }

    private fun updatePlayer() {
        controller?.let { c ->
            val item = c.currentMediaItem
            _player.value =
                PlayerState(
                    item?.mediaId ?: "",
                    item?.mediaMetadata?.title?.toString() ?: "",
                    item?.mediaMetadata?.artist?.toString() ?: "",
                    c.isPlaying,
                    c.currentPosition.coerceAtLeast(0),
                    c.duration.coerceAtLeast(0),
                    c.shuffleModeEnabled,
                    c.repeatMode,
                    item?.mediaMetadata?.artworkUri?.path,
                    c.currentMediaItemIndex,
                )
        }
    }

    private fun updateQueue() {
        controller?.let { c ->
            _queue.value =
                (0 until c.mediaItemCount).map { i ->
                    val item = c.getMediaItemAt(i)
                    QueueEntry(
                        item.mediaId,
                        item.mediaMetadata.title?.toString().orEmpty(),
                        item.mediaMetadata.artist?.toString().orEmpty(),
                    )
                }
        }
    }

    fun resume() {
        controller?.let {
            if (it.mediaItemCount > 0) {
                if (it.playbackState == Player.STATE_IDLE) it.prepare()
                if (it.playbackState == Player.STATE_ENDED)
                    it.seekToDefaultPosition(it.currentMediaItemIndex)
                it.play()
            }
        }
    }

    private fun manualOrder(c: MediaController) {
        if (c.shuffleModeEnabled) {
            c.shuffleModeEnabled = false
            _message.value = text("Shuffle u çaktivizua për rendin e ri.")
        }
    }

    fun playNext(song: SongEntity) {
        if (song.offlineExcluded || song.localPath == null || !File(song.localPath).isFile) {
            _message.value = text("Shkarko këngën fillimisht")
            return
        }
        controller?.let { c ->
            if (c.currentMediaItem?.mediaId == song.id) {
                _message.value = text("Kjo këngë po luhet tashmë.")
                return
            }
            manualOrder(c)
            c.enqueueNext(song.mediaItem())
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            updateQueue()
        }
    }

    fun moveQueue(from: Int, to: Int) {
        controller?.let { c ->
            if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount) {
                manualOrder(c)
                c.moveMediaItem(from, to)
                updateQueue()
            }
        }
    }

    fun removeQueue(index: Int) {
        controller?.let {
            if (index in 0 until it.mediaItemCount) {
                it.removeMediaItem(index)
                updateQueue()
            }
        }
    }

    fun playQueue(index: Int) {
        controller?.let {
            if (index in 0 until it.mediaItemCount) {
                it.seekToDefaultPosition(index)
                it.wakeIfIdle()
                it.play()
            }
        }
    }

    private fun refreshStorage() {
        val music =
            File(app.filesDir, "music").walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val partial =
            File(app.filesDir, "downloads").walkTopDown().filter { it.isFile }.sumOf { it.length() }
        _storage.value =
            StorageState(
                music + partial,
                android.os.StatFs(app.filesDir.path).availableBytes,
                partial,
            )
    }

    fun play(queue: List<SongEntity>, id: String) {
        continueUntil = 0
        viewModelScope.launch {
            // File checks for the whole library stay off the main thread.
            val ready =
                withContext(Dispatchers.IO) {
                    OfflineLibrary.playable(queue).mapNotNull {
                        runCatching { it.mediaItem() }.getOrNull()
                    }
                }
            val index = ready.indexOfFirst { it.mediaId == id }
            if (index < 0) {
                _message.value = text("Shkarko këngën fillimisht")
                return@launch
            }
            controller?.let {
                it.setMediaItems(ready, index, 0)
                it.prepare()
                it.play()
            } ?: run { _message.value = text("Luajtësi po lidhet; provo përsëri") }
        }
    }

    fun toggle() {
        continueUntil = 0
        controller?.let { if (it.isPlaying) it.pause() else resume() }
    }

    fun next() {
        controller?.let {
            it.skipCircular(next = true)
            it.wakeIfIdle()
        }
    }

    fun previous() {
        controller?.let {
            it.skipCircular(next = false)
            it.wakeIfIdle()
        }
    }

    fun seek(position: Long) {
        controller?.seekTo(position)
    }

    fun shuffle() {
        controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    }

    fun repeat() {
        controller?.let {
            it.repeatMode =
                if (it.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_ALL
                else Player.REPEAT_MODE_ONE
        }
    }

    fun volume(delta: Int) {
        app.getSystemService(AudioManager::class.java)
            .adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                if (delta > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                AudioManager.FLAG_SHOW_UI,
            )
    }

    fun favorite(id: String) {
        viewModelScope.launch { app.db.music().toggleFavorite(id) }
    }

    fun clearMessage() {
        _message.value = ""
    }

    fun sync() {
        if (app.settings.refreshToken.isBlank())
            _message.value = text("Konfiguro serverin dhe hyr në llogari te Cilësimet")
        else {
            SyncScheduler.resume(app)
            _paused.value = false
        }
    }

    fun pauseSync() {
        SyncScheduler.pause(app)
        _paused.value = true
    }

    fun metered(value: Boolean) {
        app.settings.metered = value
        _metered.value = value
        WorkManager.getInstance(app)
            .cancelAllWorkByTag(SyncScheduler.TAG)
            .result
            .addListener(
                {
                    SyncScheduler.schedule(app)
                    SyncScheduler.now(app)
                },
                androidx.core.content.ContextCompat.getMainExecutor(app),
            )
    }

    fun login(url: String, user: String, password: String) = connecting {
        val clean = url.trim().trimEnd('/') + "/"
        val uri = URI(clean)
        require(
            uri.host != null &&
                uri.userInfo == null &&
                uri.query == null &&
                uri.fragment == null &&
                uri.path == "/" &&
                (uri.scheme == "https" || BuildConfig.ALLOW_HTTP && uri.scheme == "http")
        ) {
            text("Përdor URL bazë HTTPS, p.sh. https://music.example.com")
        }
        connect(clean) { login(mapOf("username" to user, "password" to password)) }
    }

    /** Finds the laptop on the network and signs in with the code shown in its panel. */
    fun pair(code: String) = connecting {
        val servers = ServerDiscovery.find(app.settings.baseUrl)
        check(servers.isNotEmpty()) {
            text("Laptopi nuk u gjet. Nise serverin dhe lidhi të dy në të njëjtin Wi-Fi.")
        }
        var rejected: Exception? = null
        for (server in servers) {
            try {
                connect(server) { pair(mapOf("code" to code)) }
                // The laptop is on the local network; hotspots are usually marked as metered.
                app.settings.metered = true
                _metered.value = true
                return@connecting
            } catch (e: retrofit2.HttpException) {
                rejected =
                    if (e.code() == 401)
                        IllegalStateException(text("Kodi është i gabuar ose ka skaduar."))
                    else e
            }
        }
        rejected?.let { throw it }
    }

    private fun connecting(block: suspend () -> Unit) {
        viewModelScope.launch {
            _busy.value = true
            try {
                block()
                _message.value = text("Lidhja u krye. Po fillon sinkronizimi.")
                sync()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = text("Lidhja dështoi: %1\$s", e.message.orEmpty())
            } finally {
                _busy.value = false
            }
        }
    }

    private suspend fun connect(clean: String, signIn: suspend MusicApi.() -> Tokens) =
        withContext(Dispatchers.IO) {
            // Cancel previous-server jobs before switching the source of manifests and downloads.
            WorkManager.getInstance(app).cancelAllWorkByTag(SyncScheduler.TAG).result.get()
            val old = app.settings.baseUrl
            app.settings.baseUrl = clean
            try {
                app.settings.saveTokens(app.network.api().signIn())
            } catch (e: Exception) {
                app.settings.baseUrl = old
                throw e
            }
            if (old != clean) {
                app.settings.manifestVersion = 0
                app.settings.lastSyncAt = ""
            }
        }

    private val _importing = MutableStateFlow<ImportProgress?>(null)
    val importing = _importing.asStateFlow()

    fun importFiles(uris: List<Uri>) = import { uris }

    fun importFolder(tree: Uri) = import { LocalImport.filesIn(app, tree) }

    private val _usbFound = MutableStateFlow<UsbMusic.Found?>(null)
    /** Songs found on USB, waiting for confirmation. */
    val usbFound = _usbFound.asStateFlow()

    fun scanUsb() {
        if (_importing.value != null) return
        _importing.value = ImportProgress(0, 0)
        viewModelScope.launch {
            val found =
                withContext(Dispatchers.IO) {
                    runCatching { UsbMusic.find(app) }
                        .getOrDefault(UsbMusic.Found(emptyList(), emptyList()))
                }
            _importing.value = null
            if (found.songs.isEmpty() && found.videos.isEmpty())
                _message.value = text("Nuk u gjet muzikë në USB. Kontrollo USB-në ose provo “Zgjidh skedarë”.")
            else _usbFound.value = found
        }
    }

    fun confirmUsb(add: Boolean, withVideos: Boolean = false) {
        val found = _usbFound.value ?: return
        _usbFound.value = null
        val files = if (withVideos) found.songs + found.videos else found.songs
        if (add) importFiles(files.map { Uri.fromFile(it) })
    }

    private var phoneServer: PhoneUpload? = null
    private val _phone = MutableStateFlow<PhoneUploadState?>(null)
    val phone = _phone.asStateFlow()

    fun startPhoneUpload() {
        if (_phone.value != null) return
        viewModelScope.launch {
            val address =
                withContext(Dispatchers.IO) {
                    runCatching { ServerDiscovery.ownAddresses().firstOrNull() }.getOrNull()
                }
            if (address == null) {
                _message.value = text("Lidhe autoradion me Wi-Fi ose hotspot fillimisht.")
                return@launch
            }
            if (phoneServer != null) return@launch
            try {
                val server =
                    PhoneUpload { name, input ->
                        runBlocking { LocalImport.add(app, name, input) }
                            .also { added ->
                                if (added)
                                    _phone.update { it?.copy(received = it.received + 1, last = name) }
                            }
                    }
                phoneServer = server
                _phone.value = PhoneUploadState("http://$address:${server.port}/${server.token}")
            } catch (e: Exception) {
                _message.value = text("Shtimi dështoi: %1\$s", e.message.orEmpty())
            }
        }
    }

    fun stopPhoneUpload() {
        phoneServer?.let { server -> app.scope.launch { server.close() } }
        phoneServer = null
        _phone.value = null
    }

    private val _shareSongs =
        MutableStateFlow(app.settings.shareSongs && PhoneShare.permitted(app))
    val shareSongs = _shareSongs.asStateFlow()
    private val _shareState = MutableStateFlow(ShareState())
    val shareState = _shareState.asStateFlow()

    fun shareSongs(value: Boolean) {
        app.settings.shareSongs = value
        _shareSongs.value = value
        if (value && app.settings.baseUrl.isBlank())
            _message.value = text("Lidhu me laptopin me kod")
    }

    init {
        viewModelScope.launch {
            _shareSongs.collectLatest { on ->
                _shareState.value = ShareState()
                if (!on) return@collectLatest
                val share = PhoneShare(app) { _shareState.value = it }
                withContext(Dispatchers.IO) {
                    while (isActive) {
                        val wait =
                            if (app.settings.baseUrl.isBlank() || app.settings.refreshToken.isBlank())
                                5_000L
                            else
                                try {
                                    share.round()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    // Laptop off or another network: try again quietly.
                                    _shareState.update { it.copy(connected = false) }
                                    10_000L
                                }
                        delay(wait)
                    }
                }
            }
        }
    }

    // Waits for "send to car" from the laptop panel while the app is open.
    init {
        viewModelScope.launch(Dispatchers.IO) {
            var before: String? = null // Last completed sync when the push began.
            while (isActive) {
                val wait =
                    try {
                        if (app.settings.baseUrl.isBlank() || app.settings.refreshToken.isBlank())
                            5_000L
                        else {
                            val last = app.settings.lastSyncAt
                            if (before != null) {
                                app.reportDevice() // Live progress in the panel.
                                if (last != before) before = null
                            }
                            val response =
                                app.network.api().pushPoll(PushPoll(app.settings.deviceId, last))
                            if (response.body()?.start == true) {
                                before = last
                                SyncScheduler.pushed(app)
                                _paused.value = false
                            }
                            // An older server does not know this request.
                            if (response.isSuccessful) 4_000L else 60_000L
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        10_000L // Laptop off or another network: try again quietly.
                    }
                delay(wait)
            }
        }
    }

    private val _autoPlay = MutableStateFlow(app.settings.autoPlay)
    val autoPlay = _autoPlay.asStateFlow()

    fun autoPlay(value: Boolean) {
        app.settings.autoPlay = value
        _autoPlay.value = value
    }

    // The service restores the last queue shortly after connecting; any user action cancels this.
    private var continueUntil =
        if (app.settings.autoPlay) android.os.SystemClock.elapsedRealtime() + 15_000 else 0L

    private fun continueLastSong() {
        val c = controller ?: return
        if (continueUntil == 0L) return
        if (android.os.SystemClock.elapsedRealtime() > continueUntil || c.isPlaying) continueUntil = 0
        else if (c.mediaItemCount > 0) {
            continueUntil = 0
            resume()
        }
    }

    private var giveServer: PhoneGive? = null
    private var giveJob: Job? = null
    private val _give = MutableStateFlow<PhoneGiveState?>(null)
    val give = _give.asStateFlow()

    /** On the phone: offer every downloaded song to the car until the window is closed. */
    fun startPhoneGive() {
        if (giveServer != null || giveJob?.isActive == true) return
        giveJob =
            viewModelScope.launch {
                try {
                    val ready =
                        withContext(Dispatchers.IO) {
                            app.db.music().songs().mapNotNull { song ->
                                val file = song.localPath?.let(::File)?.takeIf { it.isFile }
                                file?.let {
                                    PhoneSong(song.localSha256 ?: song.sha256, song.title, it.length()) to it
                                }
                            }
                        }
                    if (ready.isEmpty()) {
                        _message.value = text("Ky telefon nuk ka këngë në Car Music.")
                        return@launch
                    }
                    val server =
                        PhoneGive(ready) { title ->
                            _give.update { it?.copy(given = it.given + 1, last = title) }
                        }
                    giveServer = server
                    _give.value = PhoneGiveState(server.code, ready.size)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _message.value = text("Shtimi dështoi: %1\$s", e.message.orEmpty())
                }
            }
    }

    fun stopPhoneGive() {
        giveServer?.let { server -> app.scope.launch { server.close() } }
        giveServer = null
        _give.value = null
    }

    /** In the car: copy every song the phone has and this device does not. */
    fun takeFromPhone(code: String) {
        if (_importing.value != null) return
        _importing.value = ImportProgress(0, 0)
        viewModelScope.launch {
            try {
                _message.value =
                    withContext(Dispatchers.IO) {
                        val phones = ServerDiscovery.phones()
                        if (phones.isEmpty())
                            return@withContext text(
                                "Telefoni nuk u gjet. Hape “Jepi kerrit” në telefon dhe lidhi në të njëjtin hotspot."
                            )
                        var offer: Pair<String, List<PhoneSong>>? = null
                        for (phone in phones) {
                            try {
                                offer = phone to PhoneTake.songs(phone, code)
                                break
                            } catch (_: PhoneTake.WrongCode) {
                                // Another phone on the same Wi-Fi may own this code.
                            }
                        }
                        val (phone, songs) =
                            offer ?: return@withContext text("Kodi nuk është i saktë.")
                        val here =
                            app.db
                                .music()
                                .songs()
                                .filter { it.localPath?.let { path -> File(path).isFile } == true }
                                .flatMap { listOfNotNull(it.sha256, it.localSha256) }
                                .toSet()
                        val missing = songs.filter { it.sha !in here }
                        var added = 0
                        var existing = songs.size - missing.size
                        var failed = 0
                        for ((index, song) in missing.withIndex()) {
                            ensureActive()
                            _importing.value =
                                ImportProgress(index, missing.size, index * 100 / missing.size)
                            try {
                                val fresh =
                                    PhoneTake.song(phone, code, song) { input ->
                                        runBlocking { LocalImport.add(app, song.title + ".mp3", input) }
                                    }
                                if (fresh) added++ else existing++
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: java.net.ConnectException) {
                                // The window on the phone was closed; the rest would fail too.
                                failed += missing.size - index
                                break
                            } catch (e: Exception) {
                                android.util.Log.w("PhoneTake", "Copy failed", e)
                                failed++
                            }
                        }
                        refreshStorage()
                        text(
                            "U shtuan %1\$d · ekzistonin %2\$d · dështuan %3\$d",
                            added,
                            existing,
                            failed,
                        )
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = text("Shtimi dështoi: %1\$s", e.message.orEmpty())
            } finally {
                _importing.value = null
            }
        }
    }

    fun importLinks(pasted: String) {
        val links = LinkImport.links(pasted)
        if (links.isEmpty()) {
            _message.value = text("Ngjit një link që fillon me http ose https.")
            return
        }
        if (_importing.value != null) return
        _importing.value = ImportProgress(0, links.size, 0)
        viewModelScope.launch {
            var added = 0
            var existing = 0
            var failed = 0
            var pages = 0
            try {
                withContext(Dispatchers.IO) {
                    links.forEachIndexed { index, link ->
                        ensureActive()
                        try {
                            val fresh =
                                LinkImport.open(
                                    link,
                                    { _importing.value = ImportProgress(index, links.size, it) },
                                ) { name, input ->
                                    runBlocking { LocalImport.add(app, name, input) }
                                }
                            if (fresh) added++ else existing++
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: LinkImport.NotAFile) {
                            pages++
                        } catch (e: Exception) {
                            android.util.Log.w("LinkImport", "Download failed", e)
                            failed++
                        }
                    }
                    refreshStorage()
                }
                _message.value =
                    if (pages == links.size)
                        text("Ky link hap një faqe, jo një skedar. Duhet link direkt MP3, M4A ose MP4.")
                    else
                        text(
                            "U shtuan %1\$d · ekzistonin %2\$d · dështuan %3\$d",
                            added,
                            existing,
                            failed + pages,
                        )
            } finally {
                _importing.value = null
            }
        }
    }

    fun pickerMissing() {
        _message.value = text("Kjo autoradio nuk ka zgjedhës skedarësh. Përdor lidhjen me laptopin.")
    }

    private fun import(files: () -> List<Uri>) {
        if (_importing.value != null) return
        _importing.value = ImportProgress(0, 0)
        viewModelScope.launch {
            try {
                val result =
                    withContext(Dispatchers.IO) {
                        val uris = files()
                        if (uris.isEmpty()) null
                        else
                            LocalImport.run(app, uris) { _importing.value = it }
                                .also { refreshStorage() }
                    }
                if (result != null)
                    _message.value =
                        text(
                            "U shtuan %1\$d · ekzistonin %2\$d · dështuan %3\$d",
                            result.added,
                            result.existing,
                            result.failed,
                        )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = text("Shtimi dështoi: %1\$s", e.message.orEmpty())
            } finally {
                _importing.value = null
            }
        }
    }

    fun logout() {
        SyncScheduler.pause(app)
        _paused.value = true
        app.settings.logout()
        _message.value = text("Dole nga llogaria. Muzika lokale mbetet e disponueshme.")
    }

    fun createPlaylist(name: String) {
        if (name.trim().isBlank()) return
        viewModelScope.launch {
            app.db
                .music()
                .savePlaylist(
                    PlaylistEntity("local-" + UUID.randomUUID(), name.trim().take(100), "[]")
                )
        }
    }

    fun addToPlaylist(list: PlaylistEntity, song: String) {
        if (list.remote) {
            _message.value = text("Listat e serverit ndryshohen në panel")
            return
        }
        viewModelScope.launch {
            val current =
                app.db.music().playlists().firstOrNull { it.id == list.id } ?: return@launch
            val ids = playlistIds(current)
            if (song !in ids)
                app.db.music().savePlaylist(current.copy(songIds = Gson().toJson(ids + song)))
        }
    }

    fun removeFromPlaylist(list: PlaylistEntity, id: String) {
        if (list.remote) return
        viewModelScope.launch {
            app.db
                .music()
                .savePlaylist(
                    list.copy(songIds = Gson().toJson(playlistIds(list).filter { it != id }))
                )
        }
    }

    fun deletePlaylist(list: PlaylistEntity) {
        if (!list.remote) viewModelScope.launch { app.db.music().deletePlaylist(list.id) }
    }

    private val _storageBusy = MutableStateFlow(false)
    val storageBusy = _storageBusy.asStateFlow()

    fun offlineSelection(ids: Set<String>, keep: Boolean, only: Boolean = false) {
        if (_storageBusy.value) return
        _storageBusy.value = true
        viewModelScope.launch {
            val wasPaused = app.settings.paused
            SyncScheduler.pause(app)
            _paused.value = true
            try {
                withContext(Dispatchers.IO) {
                    WorkManager.getInstance(app).cancelAllWorkByTag(SyncScheduler.TAG).result.get()
                }
                SyncWorker.withLibraryLock {
                    val library = app.db.music().songs()
                    val affected = library.filter { !it.remoteRemoved && !it.isLocal && (only || it.id in ids) }
                    val excluded = OfflineStorage.excludedIds(library, ids, keep, only)
                    controller?.let { c ->
                        for (i in c.mediaItemCount - 1 downTo 0)
                            if (c.getMediaItemAt(i).mediaId in excluded) c.removeMediaItem(i)
                    }
                    withContext(Dispatchers.IO) {
                        // Persist exclusions first so a failed deletion cannot cause redownloads.
                        for (song in affected) app.db.music().excludeOffline(song.id, song.id in excluded)
                        val protectedPaths = library.filter { it.id !in excluded }
                            .flatMap { listOfNotNull(it.localPath, it.artworkPath) }.toSet()
                        for (song in affected.filter { it.id in excluded }) {
                            OfflineStorage.removeCopy(song, protectedPaths, File(app.filesDir, "downloads"))
                            app.db.music().clearLocal(song.id)
                        }
                        refreshStorage()
                    }
                }
                updateQueue()
                _message.value = text("Zgjedhja offline u ruajt.")
            } catch (error: Exception) {
                _message.value = text("Ndryshimi offline dështoi: %1\$s", error.message.orEmpty())
            } finally {
                if (!wasPaused) {
                    SyncScheduler.resume(app)
                    _paused.value = false
                }
                _storageBusy.value = false
            }
        }
    }

    fun deleteLocal(songs: List<SongEntity>) {
        val removable = songs.filter { it.remoteRemoved || it.isLocal }
        if (removable.isEmpty()) return
        val ids = removable.map { it.id }.toSet()
        viewModelScope.launch {
            controller?.let { c ->
                for (i in c.mediaItemCount - 1 downTo 0) if (c.getMediaItemAt(i).mediaId in ids)
                    c.removeMediaItem(i)
            }
            withContext(Dispatchers.IO) {
                val used =
                    app.db.music().songs().filter { it.id !in ids }.mapNotNull { it.localPath }.toSet()
                val partials = File(app.filesDir, "downloads").listFiles().orEmpty()
                for (song in removable) {
                    song.localPath?.let { if (it !in used) File(it).delete() }
                    song.artworkPath?.let { File(it).delete() }
                    partials.filter { it.name.startsWith(song.id + "-") }.forEach { it.delete() }
                    app.db.music().delete(song.id)
                }
                refreshStorage()
            }
        }
    }

    override fun onCleared() {
        stopPhoneUpload()
        stopPhoneGive()
        MediaController.releaseFuture(future)
        super.onCleared()
    }
}

fun playlistIds(list: PlaylistEntity): List<String> =
    try {
        Gson().fromJson(list.songIds, Array<String>::class.java).toList()
    } catch (_: Exception) {
        emptyList()
    }
