package al.car.music

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Adds music straight from USB or device storage; no server needed. */
@Composable
fun ImportButtons(vm: MusicViewModel) {
    val progress by vm.importing.collectAsStateWithLifecycle()
    val simplePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) {
            vm.importFiles(it)
        }
    val filePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
            vm.importFiles(it)
        }
    val folderPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
            if (it != null) vm.importFolder(it)
        }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilledTonalButton(
            onClick = {
                // Some head units ship without Android's standard file picker.
                try {
                    filePicker.launch(arrayOf("audio/*"))
                } catch (_: ActivityNotFoundException) {
                    try {
                        simplePicker.launch("audio/*")
                    } catch (_: ActivityNotFoundException) {
                        vm.pickerMissing()
                    }
                }
            },
            enabled = progress == null,
            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
        ) {
            Icon(Icons.Default.Add, null)
            Text(tr("Shto këngë"), Modifier.padding(start = 8.dp), maxLines = 1)
        }
        FilledTonalButton(
            onClick = {
                try {
                    folderPicker.launch(null)
                } catch (_: ActivityNotFoundException) {
                    vm.pickerMissing()
                }
            },
            enabled = progress == null,
            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
        ) {
            Icon(Icons.Default.CreateNewFolder, null)
            Text(tr("Shto dosje"), Modifier.padding(start = 8.dp), maxLines = 1)
        }
    }
    progress?.let {
        Column(Modifier.padding(bottom = 12.dp)) {
            Text(tr("Duke shtuar %1\$d / %2\$d…", it.done, it.total), fontSize = 13.sp, color = Muted)
            LinearProgressIndicator(
                progress = { if (it.total == 0) 0f else it.done.toFloat() / it.total },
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
