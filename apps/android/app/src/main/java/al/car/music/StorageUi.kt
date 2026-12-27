package al.car.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private fun diskSize(bytes: Long): String = java.text.DecimalFormat("0.0").format(bytes / (1024.0 * 1024)) + " MB"

@Composable
fun StorageSettings(vm: MusicViewModel) {
    val storage by vm.storage.collectAsStateWithLifecycle()
    val songs by vm.songs.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val busy by vm.storageBusy.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var removal by remember { mutableStateOf<Set<String>?>(null) }
    var onlyPlaylist by remember { mutableStateOf<PlaylistEntity?>(null) }
    Surface(shape = MaterialTheme.shapes.large, color = Panel) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("Menaxho hapësirën"), style = MaterialTheme.typography.titleMedium)
            Text(tr("Muzika e ruajtur") + ": " + diskSize((storage.used - storage.partial).coerceAtLeast(0)))
            Text(tr("Shkarkime në vazhdim") + ": " + diskSize(storage.partial))
            Text(tr("Hapësirë e lirë") + ": " + diskSize(storage.free))
            Text(tr("Zgjidh këngët ose playlistën që dëshiron offline. Zgjedhja ruhet vetëm në këtë pajisje."))
            Button(onClick = { open = true }, enabled = !busy) { Text(tr("Zgjedhja offline")) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
    if (open) AlertDialog(
        onDismissRequest = { if (!busy) open = false },
        title = { Text(tr("Zgjedhja offline")) },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, label = { Text(tr("Kërko titull ose artist…")) })
                LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        OutlinedButton(onClick = {
                            vm.offlineSelection(songs.filter { !it.remoteRemoved && !it.isLocal }.map { it.id }.toSet(), true)
                        }, enabled = !busy) { Text(tr("Aktivizo të gjitha")) }
                        Text(tr("Zgjedhja e playlistës zbatohet për këngët aktuale. Këngët e reja nga serveri shkarkohen si zakonisht."))
                        Text(tr("Mbaj vetëm një playlist offline"), style = MaterialTheme.typography.titleSmall)
                    }
                    items(playlists, key = { "list-" + it.id }) { list ->
                        OutlinedButton(onClick = { onlyPlaylist = list }, enabled = !busy) { Text(list.name) }
                    }
                    item {
                        Text(tr("Këngët"), style = MaterialTheme.typography.titleSmall)
                        Text(tr("Çaktivizimi liron kopjen lokale; kënga mbetet në server."))
                    }
                    items(songs.filter { !it.remoteRemoved && !it.isLocal && (it.title.contains(query, true) || it.artist.contains(query, true)) }, key = { it.id }) { song ->
                        ListItem(
                            headlineContent = { Text(song.title) },
                            supportingContent = {
                                Text(song.artist + " · " + diskSize(song.size) + " · " + tr(
                                    if (song.offlineExcluded) "Vetëm në server"
                                    else if (song.localPath != null) "Në pajisje" else "Në pritje për shkarkim"))
                            },
                            trailingContent = {
                                Switch(checked = !song.offlineExcluded, enabled = !busy,
                                    onCheckedChange = { keep ->
                                        if (keep) vm.offlineSelection(setOf(song.id), true)
                                        else removal = setOf(song.id)
                                    })
                            },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }, enabled = !busy) { Text(tr("Mbyll")) } },
    )
    if (removal != null || onlyPlaylist != null) AlertDialog(
        onDismissRequest = { removal = null; onlyPlaylist = null },
        title = { Text(tr("Ndrysho zgjedhjen offline?")) },
        text = {
            Text(tr(if (onlyPlaylist != null)
                "Këngët jashtë kësaj playliste hiqen nga pajisja. Playlistat dhe këngët në server ruhen. Luajtja e tyre ndalet nëse janë në radhë."
                else "Kopja lokale hiqet dhe kënga largohet nga radha. Nuk shkarkohet përsëri derisa ta aktivizosh."))
        },
        confirmButton = {
            TextButton(onClick = {
                val list = onlyPlaylist
                if (list != null) vm.offlineSelection(playlistIds(list).toSet(), true, only = true)
                else removal?.let { vm.offlineSelection(it, false) }
                removal = null; onlyPlaylist = null
            }) { Text(tr("Konfirmo")) }
        },
        dismissButton = { TextButton(onClick = { removal = null; onlyPlaylist = null }) { Text(tr("Anulo")) } },
    )
}

@Composable
fun SteeringSettings() {
    Surface(shape = MaterialTheme.shapes.large, color = Panel) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("Butonat e timonit"), style = MaterialTheme.typography.titleMedium)
            Text(tr("Play/Pause, Next dhe Previous përdorin komandat media të Android edhe në sfond. Next/Previous kalojnë rreth gjithë radhës."))
            Text(tr("Nis një këngë dhe provo butonat kur makina është e ndalur. Nëse nuk reagojnë, kontrollo lidhjen e butonave në cilësimet e autoradios; pajisja duhet t’i dërgojë si komanda media."))
        }
    }
}
