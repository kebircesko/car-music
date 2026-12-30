package al.car.music

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Turns GPS fixes into a speed, including chips that send no speed or always send zero. */
class SpeedCalculator {
    data class Fix(
        val latitude: Double,
        val longitude: Double,
        /** GPS time; correct relative to other fixes even when they arrive in a bunch. */
        val timeMs: Long,
        /** Our own clock: many head units report a wrong elapsedRealtimeNanos. */
        val receivedMs: Long,
        val speed: Float?,
        val accuracy: Float = 0f,
    )

    private var last: Fix? = null
    private var anchor: Fix? = null
    private var mps = 0f
    private var updatedMs = Long.MIN_VALUE
    private var intervalMs = 1000L
    private var zeroWhileMoving = 0

    fun add(fix: Fix) {
        val previous = last
        val reported = fix.speed?.takeIf { it.isFinite() && it >= 0 }
        if (
            reported == null &&
                previous != null &&
                previous.timeMs == fix.timeMs &&
                previous.latitude == fix.latitude &&
                previous.longitude == fix.longitude
        )
            return // The same fix delivered twice says nothing new.
        last = fix
        if (previous != null) {
            val gap = fix.receivedMs - previous.receivedMs
            if (gap in 500..6000) intervalMs = gap
        }
        val derived = derivedSpeed(fix)
        if (reported != null) {
            if (reported >= .5f) zeroWhileMoving = 0
            else if (zeroWhileMoving < BROKEN)
                zeroWhileMoving = if (derived != null && derived >= 3f) zeroWhileMoving + 1 else 0
        }
        val value = if (reported != null && zeroWhileMoving < BROKEN) reported else derived
        if (value != null) {
            mps = value
            updatedMs = fix.receivedMs
        }
    }

    private fun derivedSpeed(fix: Fix): Float? {
        val from = anchor
        if (from == null) {
            anchor = fix
            return null
        }
        val valid = 500L..15_000L
        val elapsed =
            (fix.timeMs - from.timeMs).takeIf { it in valid }
                ?: (fix.receivedMs - from.receivedMs).takeIf { it in valid }
        if (elapsed == null) {
            // Too close together: keep measuring from the older fix. Too far apart: start again.
            if (fix.receivedMs - from.receivedMs > valid.last) anchor = fix
            return null
        }
        anchor = fix
        if (fix.accuracy > 50 || from.accuracy > 50) return null
        val metersPerDegree = 6_371_000 * PI / 180
        val north = (fix.latitude - from.latitude) * metersPerDegree
        val east =
            (fix.longitude - from.longitude) * metersPerDegree * cos(fix.latitude * PI / 180)
        val speed = (hypot(north, east) * 1000 / elapsed).toFloat()
        return when {
            speed > 90f -> null // A position jump, not driving.
            speed < 1.5f -> 0f // Standing still: positions always wander a little.
            else -> speed
        }
    }

    /** Null when the last reading is too old; slow GPS chips get a little more time. */
    fun kmh(nowMs: Long): Int? =
        if (updatedMs == Long.MIN_VALUE) null
        else liveSpeedKmh(mps, true, nowMs - updatedMs, (intervalMs * 3).coerceIn(5_000, 12_000))

    private companion object {
        const val BROKEN = 3
    }
}

data class SpeedState(
    val kmh: Int? = null,
    val permitted: Boolean = true,
    val enabled: Boolean = true,
    val available: Boolean = true,
    val satellites: Int = 0,
)

/**
 * One GPS connection for the whole app while it is on screen. It survives switching screens, and
 * reconnects by itself when a head unit silently drops it (typically after sleep).
 */
class SpeedSource(private val context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)
    // Own thread: a slow location service must never freeze the screen.
    private val handler by lazy { Handler(HandlerThread("speed").apply { start() }.looper) }
    private val calculator = SpeedCalculator()
    private val _state = MutableStateFlow(SpeedState())
    val state = _state.asStateFlow()

    private var running = false
    private var listener: LocationListener? = null
    private var backup: LocationListener? = null
    private var connectedAt = 0L
    private var lastFixAt = 0L
    private var lastGpsAt = 0L
    private var satellites = 0
    private var ticks = 0

    private val gnss =
        object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                satellites = (0 until status.satelliteCount).count { status.usedInFix(it) }
            }
        }

    private val tick =
        object : Runnable {
            override fun run() {
                if (!running) return
                runCatching { update() }
                handler.postDelayed(this, 1000)
            }
        }

    fun start() {
        handler.removeCallbacks(pause)
        handler.post {
            if (running) return@post
            running = true
            ticks = 0
            tick.run()
        }
    }

    /** Waits a little: the reversing camera or a call must not cost a new satellite search. */
    fun stop() {
        handler.removeCallbacks(pause)
        handler.postDelayed(pause, KEEP_MS)
    }

    private val pause = Runnable {
        running = false
        handler.removeCallbacks(tick)
        disconnect()
    }

    private fun update() {
        val now = SystemClock.elapsedRealtime()
        val permitted =
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        val provider = provider()
        val recent = lastFixAt > 0 && now - lastFixAt < 15_000
        // Some units report GPS as off although it works: real fixes win.
        val enabled =
            if (recent) true
            else if (ticks++ % 3 == 0)
                provider != null && runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
            else _state.value.enabled
        if (permitted && provider != null) {
            // A connection that worked and went quiet is renewed sooner than a first search.
            val limit = if (lastFixAt > connectedAt) RECONNECT_WORKED_MS else RECONNECT_MS
            val silent = now - maxOf(lastFixAt, connectedAt) > limit
            if (listener == null || silent) connect(provider, now)
        } else if (listener != null) disconnect()
        _state.value =
            SpeedState(calculator.kmh(now), permitted, enabled, provider != null, satellites)
    }

    private fun provider(): String? {
        val all = manager?.allProviders.orEmpty()
        return listOf(LocationManager.GPS_PROVIDER, FUSED).firstOrNull { it in all }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun connect(provider: String, now: Long) {
        connectedAt = now
        val fresh = listener(direct = true)
        val old = listener
        // Connect the new one first, so the GPS chip is not switched off in between.
        val connected =
            runCatching { manager.requestLocationUpdates(provider, 1_000L, 0f, fresh, handler.looper) }
                .isSuccess
        if (old != null) runCatching { manager.removeUpdates(old) }
        listener = fresh.takeIf { connected }
        connectBackup(provider)
        runCatching { manager.unregisterGnssStatusCallback(gnss) }
        satellites = 0
        runCatching { manager.registerGnssStatusCallback(gnss, handler) }
    }

    private fun listener(direct: Boolean) =
        object : LocationListener {
            override fun onLocationChanged(location: Location) = receive(location, direct)

            override fun onProviderEnabled(provider: String) {}

            override fun onProviderDisabled(provider: String) {}

            @Deprecated("Required on older Android versions")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }

    /** Some units keep "fused" alive while plain GPS goes quiet. */
    @android.annotation.SuppressLint("MissingPermission")
    private fun connectBackup(main: String) {
        backup?.let { old -> runCatching { manager.removeUpdates(old) } }
        backup = null
        if (main == FUSED || FUSED !in manager.allProviders) return
        val fresh = listener(direct = false)
        if (
            runCatching { manager.requestLocationUpdates(FUSED, 1_000L, 0f, fresh, handler.looper) }
                .isSuccess
        )
            backup = fresh
    }

    private fun disconnect() {
        backup?.let { old -> runCatching { manager.removeUpdates(old) } }
        backup = null
        listener?.let { old -> runCatching { manager.removeUpdates(old) } }
        listener = null
        runCatching { manager.unregisterGnssStatusCallback(gnss) }
        satellites = 0
    }

    private fun receive(location: Location, direct: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (direct) lastGpsAt = now
        // The backup speaks only while GPS is quiet, and only with a measured speed: positions
        // from Wi-Fi or cell towers jump around and would invent movement.
        else if (
            now - lastGpsAt < 4_000 || !location.hasSpeed() || !location.hasAccuracy() ||
                location.accuracy > 50
        )
            return
        if (direct) lastFixAt = now
        calculator.add(
            SpeedCalculator.Fix(
                location.latitude,
                location.longitude,
                location.time,
                now,
                if (location.hasSpeed()) location.speed else null,
                if (location.hasAccuracy()) location.accuracy else 0f,
            )
        )
        _state.value = _state.value.copy(kmh = calculator.kmh(now), enabled = true)
    }

    private companion object {
        const val FUSED = "fused"
        const val RECONNECT_MS = 45_000L
        const val RECONNECT_WORKED_MS = 15_000L
        const val KEEP_MS = 120_000L
    }
}
