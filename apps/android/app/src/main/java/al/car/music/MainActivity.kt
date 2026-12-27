package al.car.music

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.work.WorkInfo

class MainActivity : ComponentActivity() {
    private val notifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onStart() {
        super.onStart()
        musicApp.speed.start()
    }

    override fun onStop() {
        musicApp.speed.stop()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        setContent {
            var showIntro by rememberSaveable { mutableStateOf(false) }
            LaunchedEffect(showIntro) {
                if (!showIntro && Build.VERSION.SDK_INT >= 33)
                    notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            val vm: MusicViewModel = viewModel()
            val dark by vm.darkTheme.collectAsStateWithLifecycle()
            val language by vm.language.collectAsStateWithLifecycle()
            val carMode by vm.carMode.collectAsStateWithLifecycle()
            SideEffect {
                requestedOrientation =
                    if (carMode) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            CompositionLocalProvider(LocalAppLanguage provides language) {
                CarTheme(dark) {
                    val colors = MaterialTheme.colorScheme
                    SideEffect {
                        window.statusBarColor =
                            if (showIntro) android.graphics.Color.BLACK
                            else colors.background.toArgb()
                        window.navigationBarColor =
                            if (showIntro) android.graphics.Color.BLACK else colors.surface.toArgb()
                        WindowCompat.getInsetsController(window, window.decorView).apply {
                            isAppearanceLightStatusBars = !dark && !showIntro
                            isAppearanceLightNavigationBars = !dark && !showIntro
                            if (showIntro) hide(WindowInsetsCompat.Type.systemBars())
                            else show(WindowInsetsCompat.Type.systemBars())
                        }
                    }
                    Box(Modifier.fillMaxSize()) {
                        MusicApp(vm)
                    }
                }
            }
        }
    }
}

@Composable
fun SongList(
    songs: List<SongEntity>,
    playlists: List<PlaylistEntity>,
    vm: MusicViewModel,
    onPlay: () -> Unit,
    selectedList: PlaylistEntity? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val player by vm.nowPlaying.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var delete by remember { mutableStateOf<SongEntity?>(null) }
    val visible =
        remember(songs, query) {
            songs.filter { it.title.contains(query, true) || it.artist.contains(query, true) }
        }
    Column {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                query,
                { query = it },
                placeholder = { Text(tr("Kërko…"), maxLines = 1) },
                shape = RoundedCornerShape(18.dp),
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon =
                    if (query.isEmpty()) null
                    else {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Default.Close, tr("Mbyll"))
                            }
                        }
                    },
                modifier = Modifier.weight(1f),
            )
            actions()
        }
        Text(
            tr(
                "%1\$d këngë · %2\$d në pajisje",
                visible.size,
                visible.count { it.localPath != null },
            ),
            color = Muted,
            fontSize = 12.sp,
            modifier = Modifier.padding(vertical = 6.dp),
        )
        if (visible.isEmpty())
            Text(tr("Nuk ka këngë për të shfaqur."), modifier = Modifier.padding(20.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(visible, key = { it.id }) { song ->
                val labels = MetadataLabels.resolve(song.title, song.artist)
                Row(
                    Modifier.fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (player.id == song.id) Accent.copy(alpha = .1f) else Panel)
                        .heightIn(min = 72.dp)
                        .clickable {
                            vm.play(visible, song.id)
                            onPlay()
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = .1f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (player.id == song.id && player.playing) Icons.Default.GraphicEq
                            else if (song.localPath != null) Icons.Default.MusicNote
                            else Icons.Default.CloudDownload,
                            null,
                            Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(
                            labels.title,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            artistName(labels.artist),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                        if (song.remoteRemoved)
                            Text(
                                tr("Hequr nga serveri · kopja lokale ruhet"),
                                color = MaterialTheme.colorScheme.tertiary,
                                fontSize = 12.sp,
                            )
                    }
                    Text(time((song.duration * 1000).toLong()), fontSize = 12.sp, color = Muted)
                    IconButton(
                        onClick = { vm.favorite(song.id) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            if (song.favorite) Icons.Default.Favorite
                            else Icons.Default.FavoriteBorder,
                            tr("Preferuar"),
                            tint =
                                if (song.favorite) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { menu = true }, modifier = Modifier.size(52.dp)) {
                            Icon(Icons.Default.MoreVert, tr("Veprime"))
                        }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(tr("Luaje pas kësaj")) },
                                leadingIcon = { Icon(Icons.Default.PlaylistPlay, null) },
                                enabled = song.localPath != null,
                                onClick = {
                                    vm.playNext(song)
                                    menu = false
                                },
                            )
                            playlists
                                .filter { !it.remote }
                                .forEach { list ->
                                    DropdownMenuItem(
                                        text = { Text(tr("Shto te %1\$s", list.name)) },
                                        onClick = {
                                            vm.addToPlaylist(list, song.id)
                                            menu = false
                                        },
                                    )
                                }
                            if (selectedList != null && !selectedList.remote)
                                DropdownMenuItem(
                                    text = { Text(tr("Hiq nga lista")) },
                                    onClick = {
                                        vm.removeFromPlaylist(selectedList, song.id)
                                        menu = false
                                    },
                                )
                            if (song.remoteRemoved || song.isLocal)
                                DropdownMenuItem(
                                    text = { Text(tr("Fshi kopjen lokale")) },
                                    onClick = {
                                        delete = song
                                        menu = false
                                    },
                                )
                            if (playlists.none { !it.remote } && !song.remoteRemoved)
                                DropdownMenuItem(
                                    text = { Text(tr("Krijo një listë lokale te Listat")) },
                                    onClick = { menu = false },
                                )
                        }
                    }
                }
            }
        }
    }
    delete?.let { song ->
        AlertDialog(
            onDismissRequest = { delete = null },
            title = { Text(tr("Fshi kopjen lokale?")) },
            text = { Text(tr("%1\$s do të hiqet nga memorja e pajisjes.", song.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.deleteLocal(listOf(song))
                        delete = null
                    }
                ) {
                    Text(tr("Fshi"))
                }
            },
            dismissButton = { TextButton(onClick = { delete = null }) { Text(tr("Anulo")) } },
        )
    }
}

@Composable
fun PlaylistScreen(
    playlists: List<PlaylistEntity>,
    songs: List<SongEntity>,
    vm: MusicViewModel,
    onPlay: () -> Unit,
) {
    var selectedId by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    val automatic =
        remember(songs) {
            AutomaticPlaylists.names.mapIndexed { index, name ->
                PlaylistEntity(
                    "auto-$index",
                    name,
                    com.google.gson
                        .Gson()
                        .toJson(AutomaticPlaylists.songs(index, songs).map { it.id }),
                    remote = true,
                )
            }
        }
    val allLists = automatic + playlists
    val selected = allLists.firstOrNull { it.id == selectedId }
    Column {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selected != null)
                TextButton(onClick = { selectedId = null }) { Text(tr("← Listat")) }
            BigButton(tr("Krijo listë"), Icons.Default.Add, { creating = true })
        }
        if (selected != null && !selected.remote)
            TextButton(
                onClick = {
                    vm.deletePlaylist(selected)
                    selectedId = null
                }
            ) {
                Icon(Icons.Default.DeleteOutline, null)
                Text(tr(" Fshi listën"))
            }
        Spacer(Modifier.height(12.dp))
        if (selected == null) {
            Text(
                tr(
                    "Historiku llogaritet në këtë pajisje pas 30 sekondash dëgjimi ose gjysmës së një kënge më të shkurtër. Listat përditësohen vetë."
                ),
                modifier = Modifier.padding(vertical = 8.dp),
            )
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(allLists, key = { it.id }) { list ->
                    ListItem(
                        headlineContent = {
                            Text(
                                if (list.id.startsWith("auto-")) tr(list.name) else list.name,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        },
                        supportingContent = {
                            Text(
                                tr(
                                    "%1\$d këngë · %2\$s",
                                    playlistIds(list).size,
                                    tr(
                                        if (list.id.startsWith("auto-")) "Automatike"
                                        else if (list.remote) "Nga serveri" else "Në pajisje"
                                    ),
                                )
                            )
                        },
                        leadingContent = {
                            Box(
                                Modifier.size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        MaterialTheme.colorScheme.secondary.copy(alpha = .12f)
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Default.QueueMusic,
                                    null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                )
                            }
                        },
                        trailingContent = { Icon(Icons.Default.ChevronRight, null, tint = Muted) },
                        colors = ListItemDefaults.colors(containerColor = Panel),
                        modifier =
                            Modifier.clip(RoundedCornerShape(18.dp)).clickable {
                                selectedId = list.id
                            },
                    )
                }
            }
            if (playlists.isEmpty())
                Text(tr("Krijo një listë dhe shto këngët përmes menysë ⋮ në bibliotekë."))
        } else {
            Text(
                if (selected.id.startsWith("auto-")) tr(selected.name) else selected.name,
                fontSize = 23.sp,
                modifier = Modifier.padding(12.dp),
            )
            val indexed = songs.associateBy { it.id }
            val ordered = playlistIds(selected).mapNotNull { indexed[it] }
            SongList(ordered, playlists, vm, onPlay, selected)
        }
    }
    if (creating)
        AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text(tr("Listë e re")) },
            text = { OutlinedTextField(name, { name = it }, label = { Text(tr("Emri")) }) },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.createPlaylist(name)
                        name = ""
                        creating = false
                    },
                    enabled = name.isNotBlank(),
                ) {
                    Text(tr("Krijo"))
                }
            },
            dismissButton = { TextButton(onClick = { creating = false }) { Text(tr("Anulo")) } },
        )
}

@Composable
fun DownloadScreen(songs: List<SongEntity>, vm: MusicViewModel, showSongs: Boolean) {
    val storage by vm.storage.collectAsStateWithLifecycle()
    val work by vm.work.collectAsStateWithLifecycle()
    val paused by vm.paused.collectAsStateWithLifecycle()
    val active = songs.filter { !it.remoteRemoved && !it.offlineExcluded }
    val completed = active.count { it.localSha256 == it.sha256 && it.localPath != null }
    val total = active.sumOf { it.size }
    val downloaded =
        active.sumOf {
            if (it.localSha256 == it.sha256 && it.localPath != null) it.size
            else it.downloadedBytes.coerceIn(0, it.size)
        }
    val fraction = if (total == 0L) 0f else (downloaded.toDouble() / total).toFloat()
    val running = work.any { it.state == WorkInfo.State.RUNNING }
    val queued = work.any { it.state == WorkInfo.State.ENQUEUED }
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(bottom = 20.dp),
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Panel,
                border = BorderStroke(1.dp, Line),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(tr("Zgjedhja offline"), style = MaterialTheme.typography.titleSmall)
                    StatusPill(
                        when {
                            paused -> tr("Në pauzë")
                            running -> tr("Duke shkarkuar")
                            queued -> tr("Në pritje të rrjetit")
                            completed == active.size && active.isNotEmpty() ->
                                tr("Biblioteka është gati")
                            else -> tr("Gati për sinkronizim")
                        },
                        if (paused) Icons.Default.Pause else Icons.Default.Sync,
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "${(fraction * 100).toInt()}%",
                            fontSize = 46.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            tr("%1\$d / %2\$d këngë", completed, active.size),
                            color = Muted,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier =
                            Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(8.dp)),
                        color = Accent,
                        trackColor = Line,
                    )
                    Text(
                        tr(
                            "%1\$s nga %2\$s · %3\$d mbeten",
                            size(downloaded),
                            size(total),
                            active.size - completed,
                        ),
                        color = Muted,
                        fontSize = 13.sp,
                    )
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        if (maxWidth < 340.dp) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                BigButton(
                                    if (paused) tr("Vazhdo") else tr("Sinkronizo tani"),
                                    Icons.Default.Sync,
                                    vm::sync,
                                )
                                OutlinedButton(
                                    onClick = vm::pauseSync,
                                    modifier = Modifier.heightIn(min = 52.dp),
                                ) {
                                    Icon(Icons.Default.Pause, null)
                                    Text(tr(" Ndalo"))
                                }
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                BigButton(
                                    if (paused) tr("Vazhdo") else tr("Sinkronizo tani"),
                                    Icons.Default.Sync,
                                    vm::sync,
                                )
                                OutlinedButton(
                                    onClick = vm::pauseSync,
                                    modifier = Modifier.heightIn(min = 54.dp),
                                ) {
                                    Icon(Icons.Default.Pause, null)
                                    Text(tr(" Ndalo"))
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            Surface(shape = RoundedCornerShape(20.dp), color = Panel) {
                Column(
                    Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Storage,
                            null,
                            tint = MaterialTheme.colorScheme.secondary,
                        )
                        Text(
                            tr("Hapësira në pajisje"),
                            Modifier.padding(start = 10.dp),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    StorageRow(tr("Muzika e ruajtur"), size(storage.used))
                    StorageRow(tr("Shkarkime në vazhdim"), size(storage.partial))
                    StorageRow(tr("Hapësirë e lirë"), size(storage.free))
                }
            }
        }
        item {
            Text(
                tr(
                    "Shkarkimet e ndërprera vazhdojnë automatikisht kur rrjeti është i disponueshëm. Këngët e ruajtura luhen edhe pa internet."
                ),
                fontSize = 13.sp,
                color = Muted,
            )
        }
        val errors =
            work
                .mapNotNull { it.outputData.getString("error") ?: it.progress.getString("error") }
                .distinct()
        items(errors) { Text(tr(it), color = MaterialTheme.colorScheme.error, fontSize = 14.sp) }
        if (showSongs) {
            item { Text(tr("Këngët e bibliotekës"), style = MaterialTheme.typography.titleMedium) }
            items(active, key = { it.id }) { song ->
                val complete = song.localSha256 == song.sha256 && song.localPath != null
                Surface(shape = RoundedCornerShape(16.dp), color = Panel) {
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (complete) Icons.Default.CheckCircle else Icons.Default.Download,
                            null,
                            tint = if (complete) Accent else Muted,
                        )
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(
                                song.title,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                if (complete) tr("Në pajisje · %1\$s", size(song.size))
                                else
                                    tr(
                                        "%1\$s · %2\$s / %3\$s",
                                        downloadState(song.state),
                                        size(song.downloadedBytes),
                                        size(song.size),
                                    ),
                                fontSize = 12.sp,
                                color = Muted,
                            )
                            song.error?.let {
                                Text(
                                    tr(it),
                                    color = MaterialTheme.colorScheme.error,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
            }
        } else
            item {
                Text(
                    tr(
                        "Nëse serveri është në laptop, mbaje laptopin ndezur deri në përfundimin e shkarkimit."
                    ),
                    color = Muted,
                    fontSize = 13.sp,
                )
            }
    }
}

@Composable
private fun StorageRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(tr(label), color = Muted, fontSize = 13.sp)
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun SettingsScreen(vm: MusicViewModel) {
    var url by remember { mutableStateOf(vm.server) }
    var user by remember { mutableStateOf("admin") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    val metered by vm.metered.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val dark by vm.darkTheme.collectAsStateWithLifecycle()
    val language by vm.language.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        PairCard(vm)
        ShareCard(vm)
        AppearanceSettings(dark, language, vm)
        AudioSettings(vm)
        DeviceSettings(vm)
        StorageSettings(vm)
        SteeringSettings()
        Surface(shape = RoundedCornerShape(24.dp), color = Panel) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Dns, null, tint = Accent)
                    Text(
                        tr("Lidhe bibliotekën"),
                        Modifier.padding(start = 10.dp),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Text(
                    tr("Hyr me llogarinë e adminpanelit për t'i marrë këngët në pajisje."),
                    color = Muted,
                    fontSize = 13.sp,
                )
                OutlinedTextField(
                    url,
                    { url = it },
                    label = { Text(tr("Adresa e serverit")) },
                    placeholder = { Text("http://192.168.100.12:3000") },
                    leadingIcon = { Icon(Icons.Default.Link, null) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    user,
                    { user = it },
                    label = { Text(tr("Përdoruesi")) },
                    leadingIcon = { Icon(Icons.Default.PersonOutline, null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    password,
                    { password = it },
                    label = { Text(tr("Fjalëkalimi")) },
                    leadingIcon = { Icon(Icons.Default.Lock, null) },
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                if (showPassword) Icons.Default.VisibilityOff
                                else Icons.Default.Visibility,
                                if (showPassword) tr("Fshih fjalëkalimin")
                                else tr("Shfaq fjalëkalimin"),
                            )
                        }
                    },
                    visualTransformation =
                        if (showPassword) VisualTransformation.None
                        else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        vm.login(url, user, password)
                        password = ""
                    },
                    enabled = !busy && url.isNotBlank() && password.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Default.Sync, null)
                    Text(
                        if (busy) tr("  Duke u lidhur…") else tr("  Lidhu dhe sinkronizo"),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        Surface(shape = RoundedCornerShape(20.dp), color = Panel) {
            Row(
                Modifier.fillMaxWidth().padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        tr("Shkarkim përmes hotspotit"),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                    )
                    Text(
                        tr("Lejo edhe rrjetet që Android i shënon me pagesë."),
                        color = Muted,
                        fontSize = 12.sp,
                    )
                }
                Switch(metered, { vm.metered(it) })
            }
        }
        AutoPlaySetting(vm)
        ProblemReport()
        Text(
            tr(
                "Muzika ruhet në pajisje dhe luhet offline. Çinstalimi ose pastrimi i të dhënave i fshin këngët e shkarkuara."
            ),
            color = Muted,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        OutlinedButton(onClick = vm::logout, modifier = Modifier.heightIn(min = 52.dp)) {
            Icon(Icons.Default.Logout, null)
            Text(tr("  Dil nga llogaria"))
        }
        Text(
            "CAR MUSIC  ·  ${BuildConfig.VERSION_NAME}",
            color = Muted,
            fontSize = 11.sp,
            letterSpacing = 2.sp,
            modifier = Modifier.padding(vertical = 12.dp),
        )
    }
}

private fun time(ms: Long) = "${ms/60000}:${((ms/1000)%60).toString().padStart(2,'0')}"

private fun size(bytes: Long) =
    if (bytes >= 1024L * 1024 * 1024) "%.2f GB".format(bytes.toDouble() / 1024 / 1024 / 1024)
    else "%.1f MB".format(bytes.toDouble() / 1024 / 1024)
