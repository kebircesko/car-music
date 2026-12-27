package al.car.music

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val Ink: Color
    @Composable get() = MaterialTheme.colorScheme.background
internal val Panel: Color
    @Composable get() = MaterialTheme.colorScheme.surface
internal val Accent: Color
    @Composable get() = MaterialTheme.colorScheme.primary
internal val Muted: Color
    @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal val Line: Color
    @Composable get() = MaterialTheme.colorScheme.outline

@Composable
fun CarTheme(dark: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme =
            if (dark)
                darkColorScheme(
                    primary = Color(0xFFB9F56B),
                    onPrimary = Color(0xFF090D14),
                    primaryContainer = Color(0xFF31451D),
                    onPrimaryContainer = Color(0xFFB9F56B),
                    secondary = Color(0xFFB5B2FF),
                    background = Color(0xFF090D14),
                    surface = Color(0xFF151C28),
                    surfaceVariant = Color(0xFF202A38),
                    onSurface = Color(0xFFF3F5F8),
                    onSurfaceVariant = Color(0xFF929EAF),
                    outline = Color(0xFF263141),
                )
            else
                lightColorScheme(
                    primary = Color(0xFF426A21),
                    onPrimary = Color.White,
                    primaryContainer = Color(0xFFDEF2C8),
                    onPrimaryContainer = Color(0xFF284710),
                    secondary = Color(0xFF6252AA),
                    background = Color(0xFFF4F6F9),
                    surface = Color.White,
                    surfaceVariant = Color(0xFFE6ECF2),
                    onSurface = Color(0xFF18202B),
                    onSurfaceVariant = Color(0xFF5E6A79),
                    outline = Color(0xFFD9E1E9),
                ),
        shapes =
            Shapes(
                small = RoundedCornerShape(12.dp),
                medium = RoundedCornerShape(20.dp),
                large = RoundedCornerShape(28.dp),
            ),
        typography =
            Typography(
                bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 25.sp),
                bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
                titleLarge = TextStyle(fontSize = 27.sp, fontWeight = FontWeight.Bold),
                titleMedium = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
            ),
        content = content,
    )
}

private val destinations =
    listOf(
        "Tani luhet" to Icons.Default.PlayCircle,
        "Këngët" to Icons.Default.LibraryMusic,
        "Listat" to Icons.Default.QueueMusic,
        "Cilësimet" to Icons.Default.Settings,
    )

/** Which main button a sub-screen belongs to. */
private fun section(screen: String) = if (screen == "Radha") "Tani luhet" else screen

@Composable
fun MusicApp(vm: MusicViewModel = viewModel()) {
    var screen by rememberSaveable { mutableStateOf("Tani luhet") }
    var onlyFavorites by rememberSaveable { mutableStateOf(false) }
    var settingsTab by rememberSaveable { mutableStateOf("Sinkronizimi") }
    val songs by vm.songs.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        if (message.isNotBlank()) {
            snackbar.showSnackbar(message)
            vm.clearMessage()
        }
    }
    val carMode by vm.carMode.collectAsStateWithLifecycle()
    if (carMode) {
        Scaffold(containerColor = Ink, snackbarHost = { SnackbarHost(snackbar) }) { insets ->
            Box(Modifier.fillMaxSize().padding(insets)) { CarModeScreen(vm) }
        }
        return
    }
    // Back always returns to the player instead of closing the app.
    androidx.activity.compose.BackHandler(enabled = screen != "Tani luhet") {
        screen = "Tani luhet"
    }
    Scaffold(containerColor = Ink, snackbarHost = { SnackbarHost(snackbar) }) { insets ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(insets)) {
            val wide = maxWidth >= 560.dp || maxWidth > maxHeight
            Row(Modifier.fillMaxSize()) {
                if (wide) SideRail(section(screen), { screen = it }) { vm.carMode(true) }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(horizontal = if (wide) 24.dp else 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            tr(screen),
                            Modifier.weight(1f),
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        if (screen == "Tani luhet")
                            FilledTonalButton(
                                onClick = { screen = "Radha" },
                                modifier = Modifier.heightIn(min = 52.dp),
                            ) {
                                Icon(Icons.Default.PlaylistPlay, null)
                                Text(tr("Radha"), Modifier.padding(start = 8.dp))
                            }
                        if (!wide)
                            FilledTonalIconButton(
                                onClick = { vm.carMode(true) },
                                modifier = Modifier.padding(start = 8.dp).size(52.dp),
                            ) {
                                Icon(Icons.Default.DirectionsCar, tr("Hap Car mode"))
                            }
                    }
                    Column(
                        Modifier.weight(1f).padding(horizontal = if (wide) 24.dp else 16.dp)
                    ) {
                        when (screen) {
                            "Tani luhet" -> NowPlaying(vm)
                            "Radha" -> QueueScreen(vm)
                            "Këngët" -> {
                                ImportStatus(vm)
                                SongList(
                                    if (onlyFavorites) songs.filter { it.favorite } else songs,
                                    playlists,
                                    vm,
                                    onPlay = { screen = "Tani luhet" },
                                    actions = {
                                        FilledTonalIconToggleButton(
                                            onlyFavorites,
                                            { onlyFavorites = it },
                                            Modifier.size(56.dp),
                                        ) {
                                            Icon(
                                                if (onlyFavorites) Icons.Default.Favorite
                                                else Icons.Default.FavoriteBorder,
                                                tr("Të preferuarat"),
                                            )
                                        }
                                        MusicActions(vm, songs, wide)
                                    },
                                )
                            }
                            "Listat" ->
                                PlaylistScreen(playlists, songs, vm) { screen = "Tani luhet" }
                            "Cilësimet" -> {
                                Choices(
                                    listOf("Sinkronizimi", "Shkarkimet", "Cilësimet"),
                                    settingsTab,
                                ) { settingsTab = it }
                                when (settingsTab) {
                                    "Cilësimet" -> SettingsScreen(vm)
                                    else -> DownloadScreen(songs, vm, settingsTab == "Shkarkimet")
                                }
                            }
                        }
                    }
                    if (section(screen) != "Tani luhet")
                        MiniPlayer(vm) { screen = "Tani luhet" }
                    if (!wide) CompactNavigation(section(screen)) { screen = it }
                }
            }
        }
    }
}

/** Large touch targets: easy to hit on a car screen while driving. */
@Composable
private fun SideRail(selected: String, navigate: (String) -> Unit, carMode: () -> Unit) {
    Column(
        Modifier.width(112.dp)
            .fillMaxHeight()
            .background(Panel)
            .verticalScroll(rememberScrollState())
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        destinations.forEach { (label, icon) ->
            RailButton(tr(label), icon, selected == label) { navigate(label) }
        }
        Spacer(Modifier.weight(1f))
        RailButton("Car mode", Icons.Default.DirectionsCar, false, carMode)
    }
}

@Composable
private fun RailButton(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) Accent.copy(alpha = .16f) else Color.Transparent)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .heightIn(min = 84.dp)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(34.dp), tint = if (selected) Accent else Muted)
        Text(
            label,
            Modifier.padding(top = 4.dp),
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Accent else Muted,
        )
    }
}

/** Simple large toggle buttons used instead of separate screens. */
@Composable
private fun Choices(options: List<String>, selected: String, choose: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            val active = option == selected
            Surface(
                onClick = { choose(option) },
                shape = RoundedCornerShape(16.dp),
                color = if (active) Accent else Panel,
                contentColor = if (active) Color.Black else Muted,
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        tr(option),
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactNavigation(screen: String, navigate: (String) -> Unit) {
    Surface(color = Panel) {
        Column {
            HorizontalDivider(color = Line, thickness = .5.dp)
            Row(Modifier.fillMaxWidth().height(72.dp)) {
                destinations.forEach { (label, icon) ->
                    val selected = screen == label
                    Column(
                        Modifier.weight(1f)
                            .fillMaxHeight()
                            .selectable(
                                selected = selected,
                                role = Role.Tab,
                                onClick = { navigate(label) },
                            )
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                    ) {
                        Icon(icon, null, Modifier.size(28.dp), tint = if (selected) Accent else Muted)
                        Text(
                            tr(label),
                            fontSize = 12.sp,
                            maxLines = 1,
                            color = if (selected) Accent else Muted,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun StatusPill(
    text: String,
    icon: ImageVector = Icons.Default.OfflinePin,
    darkBackdrop: Boolean = false,
) {
    val pillAccent = if (darkBackdrop) Color(0xFFB9F56B) else Accent
    Row(
        Modifier.clip(CircleShape)
            .background(pillAccent.copy(alpha = .12f))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, Modifier.size(15.dp), tint = pillAccent)
        Text(tr(text), color = pillAccent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun MiniPlayer(vm: MusicViewModel, open: () -> Unit) {
    val player by vm.player.collectAsStateWithLifecycle()
    Surface(
        Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(20.dp),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.clickable(onClick = open)) {
                    Artwork(player.artwork, Modifier.size(42.dp), seed = player.id)
                }
                Column(Modifier.weight(1f).clickable(onClick = open).padding(horizontal = 12.dp)) {
                    Text(
                        player.title.ifEmpty { tr("Zgjidh një këngë") },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        artistName(player.artist).ifEmpty {
                            if (player.id.isEmpty()) tr("Muzika jote, gjithmonë me ty") else ""
                        },
                        fontSize = 12.sp,
                        color = Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FilledIconButton(
                    onClick = vm::toggle,
                    modifier = Modifier.size(48.dp),
                    colors =
                        IconButtonDefaults.filledIconButtonColors(
                            containerColor = Accent,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                ) {
                    Icon(
                        if (player.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        if (player.playing) tr("Pauzë") else tr("Luaj"),
                    )
                }
                IconButton(onClick = vm::next, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.SkipNext, tr("Kënga tjetër"))
                }
            }
            if (player.duration > 0)
                LinearProgressIndicator(
                    // Read again after the check above: duration may already be 0 (0/0 = NaN crashes).
                    progress = {
                        (player.position.toFloat() / player.duration.coerceAtLeast(1))
                            .coerceIn(0f, 1f)
                    },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = Accent,
                    trackColor = Line,
                )
        }
    }
}

@Composable
fun BigButton(text: String, icon: ImageVector, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 54.dp),
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Icon(icon, null, Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Text(tr(text), fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun Control(label: String, icon: ImageVector, onClick: () -> Unit, active: Boolean = false) {
    FilledTonalIconButton(
        onClick = onClick,
        modifier = Modifier.size(60.dp),
        colors =
            IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = if (active) Accent.copy(alpha = .15f) else Panel,
                contentColor = if (active) Accent else MaterialTheme.colorScheme.onSurface,
            ),
    ) {
        Icon(icon, label, Modifier.size(30.dp))
    }
}

@Composable
fun Artwork(path: String?, modifier: Modifier = Modifier, seed: String = "") {
    val bitmap by
        produceState<android.graphics.Bitmap?>(null, path) {
            value =
                withContext(Dispatchers.IO) {
                    try {
                        path?.let {
                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeFile(it, bounds)
                            val options =
                                BitmapFactory.Options().apply {
                                    inSampleSize =
                                        (maxOf(bounds.outWidth, bounds.outHeight) / 500)
                                            .coerceAtLeast(1)
                                }
                            BitmapFactory.decodeFile(it, options)
                        }
                    } catch (_: Exception) {
                        null
                    }
                }
        }
    BoxWithConstraints(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        listOf(
                            Color(0xFF344C49),
                            Color(0xFF473C58),
                            Color(0xFF31505B),
                            Color(0xFF514A35),
                        )[(seed.hashCode() and Int.MAX_VALUE) % 4],
                        Color(0xFF2A345A),
                        Color(0xFF171E32),
                    )
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        val artworkWidth = maxWidth
        val cover = bitmap
        if (cover != null)
            Image(
                cover.asImageBitmap(),
                tr("Kopertina"),
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        else {
            Box(
                Modifier.size(artworkWidth * .77f)
                    .clip(CircleShape)
                    .background(Color(0xFF090D14).copy(alpha = .45f)),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(artworkWidth * .53f)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = .04f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(artworkWidth * .25f)
                            .clip(CircleShape)
                            .background(Color(0xFFB9F56B)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Default.MusicNote,
                            null,
                            Modifier.size(artworkWidth * .15f),
                            tint = Color(0xFF090D14),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun NowPlaying(vm: MusicViewModel, showDashboard: Boolean = true) {
    val player by vm.player.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        if (showDashboard) {
            CarDashboard()
            Spacer(Modifier.height(8.dp))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val availableWidth = maxWidth
            val artworkSize =
                minOf(availableWidth * .70f, maxHeight * .36f, 260.dp).coerceAtLeast(100.dp)
            val wide = availableWidth >= 560.dp
            if (wide) {
                Row(
                    Modifier.fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(
                        player.artwork,
                        Modifier.width((availableWidth * .36f).coerceAtMost(310.dp))
                            .aspectRatio(1f),
                        seed = player.id,
                    )
                    PlayerDetails(player, vm, Modifier.weight(1f))
                }
            } else {
                Column(
                    Modifier.fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 6.dp, bottom = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Artwork(player.artwork, Modifier.size(artworkSize), seed = player.id)
                    Spacer(Modifier.height(16.dp))
                    PlayerDetails(player, vm, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerDetails(player: PlayerState, vm: MusicViewModel, modifier: Modifier) {
    val labels = MetadataLabels.resolve(player.title, player.artist)
    Column(modifier) {
        Text(
            labels.title.ifEmpty { tr("Zgjidh muzikën tënde") },
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            artistName(labels.artist).ifEmpty {
                if (player.id.isEmpty()) tr("Hape bibliotekën për të filluar") else ""
            },
            Modifier.padding(top = 5.dp, bottom = 8.dp),
            color = Muted,
            fontSize = 19.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        var dragging by remember(player.id) { mutableStateOf<Float?>(null) }
        Slider(
            value =
                dragging
                    ?: player.position
                        .toFloat()
                        .coerceIn(0f, player.duration.coerceAtLeast(1).toFloat()),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { vm.seek(it.toLong()) }
                dragging = null
            },
            valueRange = 0f..player.duration.coerceAtLeast(1).toFloat(),
            enabled = player.duration > 0,
            modifier = Modifier.fillMaxWidth().height(44.dp),
            thumb = { Box(Modifier.size(22.dp).clip(CircleShape).background(Accent)) },
            track = { state ->
                SliderDefaults.Track(sliderState = state, modifier = Modifier.height(6.dp))
            },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(playTime(player.position), color = Muted, fontSize = 15.sp)
            Text(playTime(player.duration), color = Muted, fontSize = 15.sp)
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Control(tr("Renditje rastësore"), Icons.Default.Shuffle, vm::shuffle, player.shuffle)
            IconButton(onClick = vm::previous, modifier = Modifier.size(76.dp)) {
                Icon(Icons.Default.SkipPrevious, tr("Mëparshme"), Modifier.size(52.dp))
            }
            FilledIconButton(
                onClick = vm::toggle,
                modifier = Modifier.size(92.dp),
                colors =
                    IconButtonDefaults.filledIconButtonColors(
                        containerColor = Accent,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
            ) {
                Icon(
                    if (player.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    if (player.playing) tr("Pauzë") else tr("Luaj"),
                    Modifier.size(56.dp),
                )
            }
            IconButton(onClick = vm::next, modifier = Modifier.size(76.dp)) {
                Icon(Icons.Default.SkipNext, tr("Tjetra"), Modifier.size(52.dp))
            }
            Control(
                tr(
                    when (player.repeat) {
                        Player.REPEAT_MODE_ONE -> "Përsërit këngën"
                        Player.REPEAT_MODE_ALL -> "Përsërit të gjitha"
                        else -> "Përsëritje e fikur"
                    }
                ),
                if (player.repeat == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne
                else Icons.Default.Repeat,
                vm::repeat,
                player.repeat != Player.REPEAT_MODE_OFF,
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Control(tr("Ul zërin"), Icons.Default.VolumeDown, { vm.volume(-1) })
            Text(tr("Zëri"), Modifier.padding(horizontal = 24.dp), color = Muted, fontSize = 15.sp)
            Control(tr("Rrit zërin"), Icons.Default.VolumeUp, { vm.volume(1) })
        }
    }
}

@Composable
internal fun AppearanceSettings(dark: Boolean, language: String, vm: MusicViewModel) {
    Surface(shape = RoundedCornerShape(20.dp), color = Panel) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(tr("Pamja"), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(
                    selected = dark,
                    onClick = { vm.appearance(true) },
                    label = { Text(tr("E errët")) },
                    leadingIcon = { Icon(Icons.Default.DarkMode, null, Modifier.size(19.dp)) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
                FilterChip(
                    selected = !dark,
                    onClick = { vm.appearance(false) },
                    label = { Text(tr("E çelët")) },
                    leadingIcon = { Icon(Icons.Default.LightMode, null, Modifier.size(19.dp)) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
            }
            HorizontalDivider(color = Line)
            Text(tr("Gjuha"), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(
                    selected = language == "sq",
                    onClick = { vm.language("sq") },
                    label = { Text("Shqip") },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
                FilterChip(
                    selected = language == "en",
                    onClick = { vm.language("en") },
                    label = { Text("English") },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
            }
            Text(tr("Zgjedhjet ruhen automatikisht."), fontSize = 12.sp, color = Muted)
        }
    }
}

private fun playTime(ms: Long) = "${ms / 60000}:${((ms / 1000) % 60).toString().padStart(2, '0')}"
