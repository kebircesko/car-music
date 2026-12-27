package al.car.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun QueueScreen(vm: MusicViewModel) {
    val queue by vm.queue.collectAsStateWithLifecycle()
    val player by vm.nowPlaying.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Text(
            tr("Ndrysho vetëm radhën e dëgjimit. Playlistat mbeten të njëjta."),
            color = Muted,
            fontSize = 13.sp,
            modifier = Modifier.padding(bottom = 12.dp),
        )
        if (queue.isEmpty())
            Text(
                tr("Radha është bosh. Zgjidh një këngë nga biblioteka."),
                modifier = Modifier.padding(20.dp),
            )
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(queue) { index, item ->
                val labels = MetadataLabels.resolve(item.title, item.artist)
                val active = index == player.queueIndex
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (active) Accent.copy(alpha = .12f) else Panel,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            Modifier.weight(1f).clickable { vm.playQueue(index) }.padding(8.dp)
                        ) {
                            Text(
                                "${index+1}. ${labels.title}",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (active) Accent else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                if (active) tr("Tani luhet") else artistName(labels.artist),
                                color = Muted,
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        }
                        IconButton(
                            onClick = { vm.moveQueue(index, index - 1) },
                            enabled = index > 0,
                        ) {
                            Icon(Icons.Default.KeyboardArrowUp, tr("Lëvize lart"))
                        }
                        IconButton(
                            onClick = { vm.moveQueue(index, index + 1) },
                            enabled = index < queue.lastIndex,
                        ) {
                            Icon(Icons.Default.KeyboardArrowDown, tr("Lëvize poshtë"))
                        }
                        IconButton(onClick = { vm.removeQueue(index) }) {
                            Icon(Icons.Default.Close, tr("Hiq nga radha"))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AudioSettings(vm: MusicViewModel) {
    val audio by vm.audio.collectAsStateWithLifecycle()
    Surface(shape = RoundedCornerShape(20.dp), color = Panel) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(tr("Zëri dhe equalizer"), style = MaterialTheme.typography.titleMedium)
            val presets =
                listOf(
                    "off" to "I fikur",
                    "flat" to "Neutral",
                    "bass" to "Bas",
                    "vocal" to "Vokal",
                    "road" to "Udhëtim",
                )
            presets.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (id, label) ->
                        FilterChip(
                            selected = audio.preset == id,
                            onClick = { vm.equalizer(id) },
                            label = { Text(tr(label)) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        )
                    }
                }
            }
            if (audio.preset != "off" && !audio.equalizerAvailable)
                Text(
                    tr(
                        "Equalizer-i nuk është i disponueshëm për këtë sesion audio. Provo pasi të nisë muzika."
                    ),
                    color = Muted,
                    fontSize = 12.sp,
                )
            HorizontalDivider(color = Line)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        tr("Nivel i njëtrajtshëm i zërit"),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                    )
                    Text(
                        tr("Përdor matjen e çdo këngë për të zbutur ndryshimet në volum."),
                        color = Muted,
                        fontSize = 12.sp,
                    )
                }
                Switch(audio.normalize, vm::normalize)
            }
            Text(
                tr(
                    "Këngët pa matje luhen me nivelin origjinal. Fuqizimi i këngëve të qeta varet nga mbështetja e pajisjes."
                ),
                fontSize = 12.sp,
                color = Muted,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.DirectionsCar, null, tint = Accent)
                TextButton(onClick = { vm.carMode(true) }) { Text(tr("Hap Car mode")) }
            }
        }
    }
}

@Composable
fun DeviceSettings(vm: MusicViewModel) {
    val stored by vm.deviceName.collectAsStateWithLifecycle()
    var name by remember(stored) { mutableStateOf(stored) }
    Surface(shape = RoundedCornerShape(20.dp), color = Panel) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(tr("Kjo pajisje"), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                name,
                { name = it.take(120) },
                label = { Text(tr("Emri në adminpanel")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
                onClick = { vm.deviceName(name) },
                enabled = name.isNotBlank() && name != stored,
            ) {
                Text(tr("Ruaj emrin"))
            }
            Text(
                tr("Gjendja e shkarkimeve raportohet vetëm kur serveri është i arritshëm."),
                fontSize = 12.sp,
                color = Muted,
            )
        }
    }
}

/** Three things only while driving: speed, what is playing, and controls impossible to miss. */
@Composable
fun CarModeScreen(vm: MusicViewModel) {
    BackHandler { vm.carMode(false) }
    BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp)) {
        if (maxWidth >= 560.dp)
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                SpeedPanel(Modifier.weight(.36f).fillMaxHeight())
                CarControls(vm, Modifier.weight(.64f).fillMaxHeight())
            }
        else
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SpeedPanel(Modifier.weight(.4f).fillMaxWidth())
                CarControls(vm, Modifier.weight(.6f).fillMaxWidth())
            }
    }
}

@Composable
private fun CarControls(vm: MusicViewModel, modifier: Modifier) {
    val player by vm.player.collectAsStateWithLifecycle()
    val labels = MetadataLabels.resolve(player.title, player.artist)
    BoxWithConstraints(modifier) {
        val big = minOf(maxHeight * .28f, maxWidth * .26f, 150.dp).coerceAtLeast(76.dp)
        val cover = minOf(maxHeight * .32f, 170.dp)
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Artwork(player.artwork, Modifier.size(cover), seed = player.id)
                Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                    Text(
                        labels.title.ifBlank { tr("Zgjidh një këngë") },
                        fontSize = 30.sp,
                        lineHeight = 35.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        artistName(labels.artist),
                        color = Muted,
                        fontSize = 20.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FilledTonalIconButton(
                    onClick = { vm.carMode(false) },
                    modifier = Modifier.align(Alignment.Top).size(60.dp),
                ) {
                    Icon(Icons.Default.Close, tr("Dil nga Car mode"), Modifier.size(30.dp))
                }
            }
            Column {
                LinearProgressIndicator(
                    progress = {
                        (player.position.toFloat() / player.duration.coerceAtLeast(1))
                            .coerceIn(0f, 1f)
                    },
                    modifier = Modifier.fillMaxWidth().height(8.dp),
                    color = Accent,
                    trackColor = Line,
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(clockTime(player.position), color = Muted, fontSize = 16.sp)
                    Text(clockTime(player.duration), color = Muted, fontSize = 16.sp)
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(vm::previous, Modifier.size(big * .85f)) {
                    Icon(Icons.Default.SkipPrevious, tr("Mëparshme"), Modifier.size(big * .5f))
                }
                FilledIconButton(vm::toggle, Modifier.size(big)) {
                    Icon(
                        if (player.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        if (player.playing) tr("Pauzë") else tr("Luaj"),
                        Modifier.size(big * .6f),
                    )
                }
                FilledTonalIconButton(vm::next, Modifier.size(big * .85f)) {
                    Icon(Icons.Default.SkipNext, tr("Tjetra"), Modifier.size(big * .5f))
                }
            }
        }
    }
}

private fun clockTime(ms: Long) = "${ms/60000}:${((ms/1000)%60).toString().padStart(2,'0')}"
