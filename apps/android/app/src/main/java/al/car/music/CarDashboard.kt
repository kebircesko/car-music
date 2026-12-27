package al.car.music

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Some head units have no such settings screen; that must not crash the app. */
private fun Context.openSettings(intent: Intent) {
    runCatching { startActivity(intent) }
}

/** Never turn an absent, stale, or invalid speed into a stationary reading. */
internal fun liveSpeedKmh(
    speedMps: Float,
    hasSpeed: Boolean,
    ageMs: Long,
    maxAgeMs: Long = 5_000,
): Int? =
    if (!hasSpeed || !speedMps.isFinite() || speedMps < 0 || ageMs !in 0..maxAgeMs) null
    else (speedMps * 3.6f).roundToInt()

private class SpeedView(val value: String, val status: String, val action: (() -> Unit)?)

@Composable
private fun rememberSpeed(): SpeedView {
    val context = LocalContext.current
    val state by context.musicApp.speed.state.collectAsStateWithLifecycle()
    var asked by rememberSaveable { mutableStateOf(false) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            asked = true
        }
    val status =
        when {
            !state.available -> tr("GPS nuk është në dispozicion")
            !state.permitted -> tr("Prek për të lejuar GPS-in")
            state.kmh != null -> "GPS"
            !state.enabled -> tr("GPS është i fikur · prek")
            else -> tr("Duke kërkuar GPS · %1\$d satelitë", state.satellites)
        }
    val action: (() -> Unit)? =
        when {
            !state.available -> null
            !state.permitted -> {
                {
                    if (asked)
                        context.openSettings(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${context.packageName}"),
                            )
                        )
                    else
                        permission.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                            )
                        )
                }
            }
            !state.enabled -> {
                { context.openSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
            }
            else -> null
        }
    return SpeedView(state.kmh?.toString() ?: "—", status, action)
}

@Composable
private fun rememberClock(): State<ZonedDateTime> =
    produceState(ZonedDateTime.now()) {
        while (true) {
            value = ZonedDateTime.now()
            delay(1_000)
        }
    }

private val hours = DateTimeFormatter.ofPattern("HH:mm")
private val days = DateTimeFormatter.ofPattern("dd.MM.yyyy")

@Composable
private fun SpeedText(value: String, size: TextUnit) {
    Row {
        Text(
            value,
            Modifier.alignByBaseline(),
            color = Accent,
            fontSize = size,
            lineHeight = size,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Text(
            "km/h",
            Modifier.alignByBaseline().padding(start = 6.dp),
            color = Muted,
            fontSize = if (size > 60.sp) 20.sp else 14.sp,
        )
    }
}

/** Speed, logo and time in one strip above the player. */
@Composable
fun CarDashboard() {
    val speed = rememberSpeed()
    val now by rememberClock()
    Surface(shape = RoundedCornerShape(18.dp), color = Panel) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(enabled = speed.action != null) { speed.action?.invoke() }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                SpeedText(speed.value, 44.sp)
                Text(
                    speed.status,
                    color = if (speed.action != null) Accent else Muted,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
            }
            FordLogo(Modifier.weight(1f).height(66.dp))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    now.format(hours),
                    fontSize = 32.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(now.format(days), color = Muted, fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

/** Car mode: speed readable at a glance. */
@Composable
fun SpeedPanel(modifier: Modifier) {
    val speed = rememberSpeed()
    val now by rememberClock()
    Surface(modifier, shape = RoundedCornerShape(24.dp), color = Panel) {
        BoxWithConstraints {
            val roomy = maxHeight >= 330.dp
            Column(
                Modifier.fillMaxSize()
                    .clickable(enabled = speed.action != null) { speed.action?.invoke() }
                    .padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceEvenly,
            ) {
                if (roomy) FordLogo(Modifier.fillMaxWidth().height(70.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    SpeedText(speed.value, if (roomy) 112.sp else 76.sp)
                    Text(
                        speed.status,
                        color = if (speed.action != null) Accent else Muted,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                    )
                }
                Text(now.format(hours), fontSize = 40.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** User-provided SVG logo, rendered with its original colors and transparent background. */
@Composable
private fun FordLogo(modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Image(
            painter = painterResource(R.drawable.ford_logo),
            contentDescription = "Ford",
            modifier =
                Modifier.widthIn(max = 150.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp)
                    .aspectRatio(8f / 3f),
            contentScale = ContentScale.Fit,
        )
    }
}
