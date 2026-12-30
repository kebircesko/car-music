package al.car.music

import android.Manifest
import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One place for every way of adding music, plus deleting several songs at once. */
@Composable
fun MusicActions(vm: MusicViewModel, songs: List<SongEntity>, wide: Boolean) {
    val progress by vm.importing.collectAsStateWithLifecycle()
    val phone by vm.phone.collectAsStateWithLifecycle()
    val give by vm.give.collectAsStateWithLifecycle()
    val usb by vm.usbFound.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    FilledTonalIconButton(
        onClick = { deleting = true },
        enabled = progress == null,
        modifier = Modifier.size(56.dp),
    ) {
        Icon(Icons.Default.DeleteOutline, tr("Fshi këngë"))
    }
    Button(
        onClick = { adding = true },
        enabled = progress == null,
        modifier = Modifier.height(56.dp),
    ) {
        Icon(Icons.Default.Add, tr("Shto muzikë"))
        if (wide) Text(tr("Shto muzikë"), Modifier.padding(start = 8.dp), maxLines = 1)
    }
    AddMusicDialog(vm, adding) { adding = false }
    phone?.let { PhoneDialog(it, vm::stopPhoneUpload) }
    give?.let { GiveDialog(it, vm::stopPhoneGive) }
    usb?.let { found ->
        // Films on the stick are never taken without asking, unless there is nothing else.
        var videos by remember(found) { mutableStateOf(found.songs.isEmpty()) }
        AlertDialog(
            onDismissRequest = { vm.confirmUsb(false) },
            title = { Text(tr("Nga USB")) },
            text = {
                Column {
                    Text(
                        tr(
                            "U gjetën %1\$d këngë në USB. Kopjoji në autoradio? Të dyfishtat kapërcehen.",
                            found.songs.size,
                        )
                    )
                    if (found.videos.isNotEmpty())
                        Row(
                            Modifier.fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable { videos = !videos },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(videos, { videos = it })
                            Text(tr("Merr zërin edhe nga %1\$d video", found.videos.size))
                        }
                }
            },
            confirmButton = {
                Button(
                    onClick = { vm.confirmUsb(true, videos) },
                    enabled = found.songs.isNotEmpty() || videos,
                ) {
                    Text(tr("Kopjo"))
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.confirmUsb(false) }) { Text(tr("Anulo")) }
            },
        )
    }
    if (deleting)
        DeleteDialog(songs.filter { it.isLocal || it.remoteRemoved }, vm) { deleting = false }
}

@Composable
private fun AddMusicDialog(vm: MusicViewModel, open: Boolean, close: () -> Unit) {
    // Launchers stay registered while the dialog is closed, otherwise their result is lost.
    val simplePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) {
            if (it.isNotEmpty()) vm.importFiles(it)
        }
    val filePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
            if (it.isNotEmpty()) vm.importFiles(it)
        }
    val folderPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
            if (it != null) vm.importFolder(it)
        }
    val storagePermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            vm.scanUsb()
        }
    var linking by remember { mutableStateOf(false) }
    if (linking) LinkDialog(vm) { linking = false }
    var taking by remember { mutableStateOf(false) }
    if (taking) TakeDialog(vm) { taking = false }
    if (!open) return
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("Shto muzikë")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AddOption(
                    Icons.Default.PhoneAndroid,
                    tr("Merr nga Car Music në telefon"),
                    tr("Këtë shtype në kerr"),
                ) {
                    close()
                    taking = true
                }
                AddOption(
                    Icons.Default.DirectionsCar,
                    tr("Jepi kerrit"),
                    tr("Këtë shtype në telefon"),
                ) {
                    close()
                    vm.startPhoneGive()
                }
                AddOption(
                    Icons.Default.QrCode2,
                    tr("Nga telefoni (QR)"),
                    tr("Dërgo këngë ose video pa kabllo"),
                ) {
                    close()
                    vm.startPhoneUpload()
                }
                AddOption(
                    Icons.Default.Usb,
                    tr("Nga USB"),
                    tr("Gjen vetë të gjitha këngët në USB"),
                ) {
                    close()
                    storagePermission.launch(
                        if (Build.VERSION.SDK_INT >= 33)
                            arrayOf(
                                Manifest.permission.READ_MEDIA_AUDIO,
                                Manifest.permission.READ_MEDIA_VIDEO,
                            )
                        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                    )
                }
                AddOption(
                    Icons.Default.Link,
                    tr("Nga linku"),
                    tr("Link direkt i një skedari MP3, M4A ose MP4"),
                ) {
                    close()
                    linking = true
                }
                AddOption(
                    Icons.Default.AudioFile,
                    tr("Zgjidh skedarë"),
                    tr("Këngë ose video; nga videoja merret vetëm zëri"),
                ) {
                    close()
                    // Some head units ship without Android's standard file picker.
                    try {
                        filePicker.launch(arrayOf("audio/*", "video/*"))
                    } catch (_: ActivityNotFoundException) {
                        try {
                            simplePicker.launch("*/*")
                        } catch (_: ActivityNotFoundException) {
                            vm.pickerMissing()
                        }
                    }
                }
                AddOption(Icons.Default.CreateNewFolder, tr("Zgjidh dosje"), null) {
                    close()
                    try {
                        folderPicker.launch(null)
                    } catch (_: ActivityNotFoundException) {
                        vm.pickerMissing()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(tr("Mbyll")) } },
    )
}

@Composable
private fun TakeDialog(vm: MusicViewModel, close: () -> Unit) {
    var code by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("Merr nga Car Music në telefon")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    code,
                    { value -> code = value.filter { it in '0'..'9' }.take(6) },
                    label = { Text(tr("Kodi nga telefoni")) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    tr("Në telefon hap Car Music → Shto muzikë → Jepi kerrit dhe shkruaj këtu kodin. Të dyja duhet të jenë në të njëjtin hotspot ose Wi-Fi."),
                    color = Muted,
                    fontSize = 13.sp,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    vm.takeFromPhone(code)
                    close()
                },
                enabled = code.length == 6,
            ) {
                Text(tr("Merri këngët"))
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(tr("Anulo")) } },
    )
}

@Composable
private fun GiveDialog(state: PhoneGiveState, close: () -> Unit) {
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    AlertDialog(
        onDismissRequest = {}, // A stray touch must not stop a transfer in progress.
        title = { Text(tr("Jepi kerrit")) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(state.code, fontSize = 44.sp, fontWeight = FontWeight.Bold, color = Accent)
                Text(tr("Të dërguara: %1\$d · në telefon: %2\$d", state.given, state.songs))
                if (state.last.isNotEmpty())
                    Text(state.last, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    tr("Në kerr hap Shto muzikë → Merr nga Car Music në telefon dhe shkruaj këtë kod. Mbaje këtë dritare hapur."),
                    color = Muted,
                    fontSize = 13.sp,
                )
            }
        },
        confirmButton = { Button(onClick = close) { Text(tr("Përfundo")) } },
    )
}

@Composable
private fun LinkDialog(vm: MusicViewModel, close: () -> Unit) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var link by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("Nga linku")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    link,
                    { link = it },
                    label = { Text("https://…") },
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = {
                        // Reading the clipboard can fail on modified Android builds.
                        runCatching { clipboard.getText()?.text }.getOrNull()?.let { link = it }
                    },
                    modifier = Modifier.heightIn(min = 52.dp),
                ) {
                    Icon(Icons.Default.ContentPaste, null)
                    Text(tr("Ngjit"), Modifier.padding(start = 8.dp))
                }
                Text(
                    tr("Punon me linqe direkte, Google Drive dhe Dropbox. Përdor vetëm muzikë që ke leje ta shkarkosh."),
                    color = Muted,
                    fontSize = 13.sp,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    vm.importLinks(link)
                    close()
                },
                enabled = link.isNotBlank(),
            ) {
                Text(tr("Shkarko"))
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(tr("Anulo")) } },
    )
}

@Composable
private fun AddOption(icon: ImageVector, title: String, detail: String?, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(30.dp), tint = Accent)
            Column(Modifier.padding(start = 14.dp)) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                if (detail != null) Text(detail, fontSize = 12.sp, color = Muted)
            }
        }
    }
}

@Composable
private fun PhoneDialog(state: PhoneUploadState, close: () -> Unit) {
    val qr = remember(state.url) { qrBitmap(state.url).asImageBitmap() }
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    AlertDialog(
        onDismissRequest = {}, // A stray touch must not stop an upload in progress.
        title = { Text(tr("Nga telefoni (QR)")) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Image(qr, state.url, Modifier.size(210.dp), filterQuality = FilterQuality.None)
                Text(state.url, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    tr("Të pranuara: %1\$d", state.received),
                    color = Accent,
                    fontWeight = FontWeight.Bold,
                )
                if (state.last.isNotEmpty())
                    Text(state.last, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    tr(
                        "Lidhe telefonin në të njëjtin Wi-Fi ose hotspot, skano kodin dhe zgjidh këngët. Mbaje këtë dritare hapur."
                    ),
                    color = Muted,
                    fontSize = 13.sp,
                )
            }
        },
        confirmButton = { Button(onClick = close) { Text(tr("Përfundo")) } },
    )
}

private fun qrBitmap(text: String): Bitmap {
    // One pixel per module; the image is scaled up without smoothing.
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0)
    val pixels =
        IntArray(matrix.width * matrix.height) {
            if (matrix[it % matrix.width, it / matrix.width]) android.graphics.Color.BLACK
            else android.graphics.Color.WHITE
        }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
}

@Composable
private fun DeleteDialog(songs: List<SongEntity>, vm: MusicViewModel, close: () -> Unit) {
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    var confirm by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("Fshi këngë")) },
        text = {
            Column {
                Text(
                    tr(
                        "Vetëm këngët e shtuara në këtë pajisje ose të hequra nga serveri mund të fshihen këtu."
                    ),
                    color = Muted,
                    fontSize = 13.sp,
                )
                if (songs.isNotEmpty())
                    TextButton(
                        onClick = {
                            chosen =
                                if (chosen.size == songs.size) emptySet()
                                else songs.map { it.id }.toSet()
                        }
                    ) {
                        Text(
                            if (chosen.size == songs.size) tr("Hiqi zgjedhjet")
                            else tr("Zgjidh të gjitha")
                        )
                    }
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(songs, key = { it.id }) { song ->
                        val toggle = {
                            chosen =
                                if (song.id in chosen) chosen - song.id else chosen + song.id
                        }
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = toggle),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(song.id in chosen, { toggle() })
                            Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { confirm = true }, enabled = chosen.isNotEmpty()) {
                Text(tr("Fshi %1\$d këngë", chosen.size))
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(tr("Mbyll")) } },
    )
    if (confirm)
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(tr("Fshi %1\$d këngë", chosen.size)) },
            text = { Text(tr("Këngët e zgjedhura fshihen përgjithmonë nga kjo pajisje.")) },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.deleteLocal(songs.filter { it.id in chosen })
                        close()
                    }
                ) {
                    Text(tr("Fshi"))
                }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(tr("Anulo")) } },
        )
}

@Composable
fun AutoPlaySetting(vm: MusicViewModel) {
    val enabled by vm.autoPlay.collectAsStateWithLifecycle()
    Surface(shape = RoundedCornerShape(20.dp), color = Panel) {
        Row(
            Modifier.fillMaxWidth().padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    tr("Vazhdo muzikën automatikisht"),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                )
                Text(
                    tr("Kur hapet aplikacioni, vazhdon kënga e fundit aty ku ka mbetur."),
                    color = Muted,
                    fontSize = 12.sp,
                )
            }
            Switch(enabled, { vm.autoPlay(it) })
        }
    }
}

@Composable
fun ImportStatus(vm: MusicViewModel) {
    val progress by vm.importing.collectAsStateWithLifecycle()
    progress?.let {
        Column(Modifier.padding(bottom = 8.dp)) {
            Text(
                if (it.percent != null)
                    tr("Duke shkarkuar %1\$d / %2\$d · %3\$d%%", it.done + 1, it.total, it.percent)
                else if (it.total == 0) tr("Duke kërkuar…")
                else tr("Duke shtuar %1\$d / %2\$d…", it.done, it.total),
                fontSize = 13.sp,
                color = Muted,
            )
            LinearProgressIndicator(
                progress = {
                    if (it.total == 0) 0f else (it.done + (it.percent ?: 0) / 100f) / it.total
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** One code instead of address, user name and password. */
@Composable
fun PairCard(vm: MusicViewModel) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    var code by remember { mutableStateOf("") }
    Surface(shape = RoundedCornerShape(24.dp), color = Panel) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(tr("Lidhu me laptopin me kod"), style = MaterialTheme.typography.titleMedium)
            Text(
                tr("Në panelin e laptopit shtyp “Lidh autoradion” dhe shkruaje kodin këtu. Serveri gjendet vetë në të njëjtin Wi-Fi ose hotspot."),
                color = Muted,
                fontSize = 13.sp,
            )
            OutlinedTextField(
                code,
                { value -> code = value.filter { it in '0'..'9' }.take(6) },
                label = { Text(tr("Kodi 6-shifror")) },
                singleLine = true,
                textStyle = TextStyle(fontSize = 26.sp, letterSpacing = 6.sp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    vm.pair(code)
                    code = ""
                },
                enabled = !busy && code.length == 6,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(
                    if (busy) tr("  Duke u lidhur…") else tr("Lidhu"),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/** Lets the laptop panel ask for songs that exist only on this phone. */
@Composable
fun ShareCard(vm: MusicViewModel) {
    val context = LocalContext.current
    val enabled by vm.shareSongs.collectAsStateWithLifecycle()
    val state by vm.shareState.collectAsStateWithLifecycle()
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            vm.shareSongs(it)
        }
    Surface(shape = RoundedCornerShape(20.dp), color = Panel) {
        Row(
            Modifier.fillMaxWidth().padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    tr("Ofro këngët e këtij telefoni në panel"),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                )
                Text(
                    when {
                        !enabled ->
                            tr("Paneli i laptopit sheh listën e MP3-ve dhe ti zgjedh aty cilat ngarkohen.")
                        !state.connected -> tr("Duke pritur laptopin…")
                        state.sending > 0 -> tr("Duke dërguar · mbeten %1\$d", state.sending)
                        else -> tr("E lidhur · %1\$d këngë në listë", state.offered)
                    },
                    color = if (state.connected) Accent else Muted,
                    fontSize = 12.sp,
                )
            }
            Switch(
                enabled,
                {
                    if (!it || PhoneShare.permitted(context)) vm.shareSongs(it)
                    else permission.launch(PhoneShare.permission)
                },
            )
        }
    }
}

@Composable
fun ProblemReport() {
    val context = LocalContext.current
    val report by
        produceState("") { value = withContext(Dispatchers.IO) { CrashLog.report(context) } }
    Surface(shape = RoundedCornerShape(20.dp), color = Panel) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(tr("Raporti i problemeve"), style = MaterialTheme.typography.titleMedium)
            if (report.isEmpty())
                Text(tr("Nuk është regjistruar asnjë crash ose ngrirje."), color = Muted, fontSize = 13.sp)
            else SelectionContainer { Text(report, fontSize = 11.sp, lineHeight = 15.sp) }
        }
    }
}
