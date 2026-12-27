package al.car.music

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Some head units have no such settings screen; that must not crash the app. */
private fun Context.openSettings(intent: Intent) {
    runCatching { startActivity(intent) }
}

/** Never turn an absent, stale, or invalid speed into a stationary reading. */
internal fun liveSpeedKmh(speedMps: Float, hasSpeed: Boolean, ageMs: Long): Int? =
    if (!hasSpeed || !speedMps.isFinite() || speedMps < 0 || ageMs !in 0..5_000) null
    else (speedMps * 3.6f).roundToInt()

@Composable
fun CarDashboard(banner: Boolean = false) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val manager =
        remember(context) { context.getSystemService(Context.LOCATION_SERVICE) as LocationManager }
    var permitted by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf(false) }
    var fix by remember { mutableStateOf<Location?>(null) }
    // Receipt time on our own clock: many head units report a wrong elapsedRealtimeNanos.
    var receivedAt by remember { mutableLongStateOf(0L) }
    // Fallback for GPS chips that send positions without a speed value.
    var derivedMps by remember { mutableStateOf<Float?>(null) }
    var resumed by remember {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var permissionRequested by rememberSaveable { mutableStateOf(false) }
    var permissionRevision by remember { mutableIntStateOf(0) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            permissionRequested = true
            permissionRevision++
        }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    DisposableEffect(resumed, permissionRevision, manager) {
        fix = null
        failure = false
        permitted =
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        enabled =
            runCatching { manager.isProviderEnabled(LocationManager.GPS_PROVIDER) }
                .getOrDefault(false)
        val listener =
            object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    val now = SystemClock.elapsedRealtime()
                    val previous = fix
                    val seconds = (now - receivedAt) / 1000f
                    derivedMps =
                        if (location.hasSpeed()) null
                        else if (previous != null && seconds in 0.5f..10f)
                            previous.distanceTo(location) / seconds
                        else null
                    fix = location
                    receivedAt = now
                }

                override fun onProviderEnabled(provider: String) {
                    enabled = true
                    fix = null
                }

                override fun onProviderDisabled(provider: String) {
                    enabled = false
                    fix = null
                }

                @Deprecated("Required on older Android versions")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            }
        if (resumed && permitted) {
            try {
                manager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    1_000L,
                    0f,
                    listener,
                    Looper.getMainLooper(),
                )
            } catch (_: SecurityException) {
                permitted = false
            } catch (_: RuntimeException) {
                failure = true
            }
        }
        onDispose { runCatching { manager.removeUpdates(listener) } }
    }
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    var elapsed by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(resumed) {
        while (resumed) {
            now = ZonedDateTime.now()
            elapsed = SystemClock.elapsedRealtime()
            delay(1_000)
        }
    }
    val speed =
        if (resumed && permitted && enabled && !failure)
            fix?.let {
                val derived = derivedMps
                liveSpeedKmh(
                    if (it.hasSpeed()) it.speed else derived ?: 0f,
                    it.hasSpeed() || derived != null,
                    maxOf(elapsed, SystemClock.elapsedRealtime()) - receivedAt,
                )
            }
        else null
    val english = LocalAppLanguage.current == "en"
    val status =
        when {
            !permitted -> if (english) "Allow precise location" else "Lejo vendndodhjen e saktë"
            !enabled -> if (english) "GPS is off" else "GPS është i fikur"
            failure -> if (english) "GPS unavailable" else "GPS nuk është në dispozicion"
            speed == null -> if (english) "Waiting for GPS…" else "Duke pritur GPS…"
            else -> if (english) "LIVE · GPS" else "LIVE · GPS"
        }
    val locationAction = {
        if (!permitted) {
            if (permissionRequested) {
                context.openSettings(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}"),
                    )
                )
            } else
                permission.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                    )
                )
        } else if (!enabled) context.openSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
    }
    if (banner) {
        Surface(shape = RoundedCornerShape(18.dp), color = Panel) {
            Row(
                Modifier.fillMaxWidth()
                    .clickable(enabled = !permitted || !enabled, onClick = locationAction)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            speed?.toString() ?: "—",
                            color = Accent,
                            fontSize = 30.sp,
                            lineHeight = 32.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "km/h",
                            color = Muted,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(start = 5.dp, bottom = 4.dp),
                        )
                    }
                    Text(
                        status,
                        color = if (!permitted || !enabled) Accent else Muted,
                        fontSize = 10.sp,
                        maxLines = 2,
                    )
                }
                FordLogo(Modifier.weight(1.15f), small = true)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        now.format(DateTimeFormatter.ofPattern("HH:mm")),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Text(
                        now.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")),
                        color = Muted,
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }
            }
        }
        return
    }
    Surface(shape = RoundedCornerShape(18.dp), color = Panel) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (english) "SPEED" else "SHPEJTËSIA",
                        color = Muted,
                        fontSize = 9.sp,
                        letterSpacing = 1.sp,
                    )
                    Text(
                        speed?.toString() ?: "—",
                        color = Accent,
                        fontSize = 34.sp,
                        lineHeight = 38.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text("km/h", color = Muted, fontSize = 11.sp)
                }
                FordLogo(Modifier.weight(1.15f))
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        now.format(DateTimeFormatter.ofPattern("HH:mm")),
                        fontSize = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Text(
                        now.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")),
                        color = Muted,
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                    Text(
                        now.format(
                            DateTimeFormatter.ofPattern(
                                "EEEE",
                                Locale.forLanguageTag(if (english) "en" else "sq"),
                            )
                        ),
                        color = Muted,
                        fontSize = 10.sp,
                        maxLines = 1,
                    )
                }
            }
            if (!permitted || !enabled) {
                TextButton(
                    onClick = {
                        if (!permitted) {
                            if (permissionRequested) {
                                context.openSettings(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.parse("package:${context.packageName}"),
                                    )
                                )
                            } else
                                permission.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                    )
                                )
                        } else
                            context.openSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                    },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text(status, fontSize = 11.sp)
                }
            } else
                Text(
                    status,
                    color = Muted,
                    fontSize = 10.sp,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
        }
    }
}

/** User-provided SVG logo, rendered with its original colors and transparent background. */
@Composable
private fun FordLogo(modifier: Modifier, small: Boolean = false) {
    Box(modifier.height(if (small) 66.dp else 82.dp), contentAlignment = Alignment.Center) {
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
