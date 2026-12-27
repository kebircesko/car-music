package al.car.music

import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.pow

/** Effects attach to this player's session only; unsupported effects never stop playback. */
class AudioEffects(private val player: ExoPlayer, private val settings: Settings) {
    private var equalizer: Equalizer? = null
    private var enhancer: LoudnessEnhancer? = null
    private var gainDb: Double? = null
    private var sessionId = 0
    private val subscription = settings.onAudioChanged { apply() }

    fun attach(id: Int) {
        if (id <= 0 || id == sessionId) return
        releaseEffects()
        sessionId = id
        apply()
    }

    fun track(gain: Double?) {
        val valid = gain?.takeIf { it.isFinite() }
        if (gainDb != valid) {
            gainDb = valid
            apply()
        }
    }

    private fun apply() {
        val preset = settings.equalizerPreset
        // Created only when used: audio effects are unstable on some head units.
        if (equalizer == null && preset != "off" && sessionId > 0) {
            equalizer = runCatching { Equalizer(0, sessionId) }.getOrNull()
            settings.equalizerAvailable = equalizer != null
        }
        val eq = equalizer
        var maximumBoost = 0.0
        runCatching {
                eq?.let {
                    val range = it.bandLevelRange
                    for (band in 0 until it.numberOfBands.toInt()) {
                        val frequency = it.getCenterFreq(band.toShort()) / 1000.0
                        val db = AudioTuning.bandGain(preset, frequency)
                        maximumBoost = maxOf(maximumBoost, db)
                        it.setBandLevel(
                            band.toShort(),
                            (db * 100)
                                .toInt()
                                .coerceIn(range[0].toInt(), range[1].toInt())
                                .toShort(),
                        )
                    }
                    it.enabled = preset != "off"
                }
            }
            .onFailure { settings.equalizerAvailable = false }
        val gain = if (settings.normalizeVolume) (gainDb ?: 0.0) - maximumBoost else -maximumBoost
        player.volume = 10.0.pow(minOf(gain, 0.0) / 20.0).toFloat()
        if (enhancer == null && settings.normalizeVolume && gain > 0 && sessionId > 0) {
            enhancer = runCatching { LoudnessEnhancer(sessionId) }.getOrNull()
            settings.boostAvailable = enhancer != null
        }
        runCatching {
                enhancer?.let {
                    it.setTargetGain((maxOf(gain, 0.0) * 100).toInt())
                    it.enabled = settings.normalizeVolume && gain > 0
                }
            }
            .onFailure { settings.boostAvailable = false }
    }

    fun release() {
        subscription.close()
        releaseEffects()
    }

    private fun releaseEffects() {
        runCatching { equalizer?.release() }
        runCatching { enhancer?.release() }
        equalizer = null
        enhancer = null
    }
}
