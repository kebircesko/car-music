package al.car.music

import org.junit.Assert.*
import org.junit.Test

class LiveSpeedTest {
    @Test
    fun convertsGpsMetersPerSecondToKmh() {
        assertEquals(72, liveSpeedKmh(20f, true, 1000))
        assertEquals(0, liveSpeedKmh(0f, true, 0))
    }

    @Test
    fun missingOrOldFixIsNotDisplayedAsZeroOrLiveSpeed() {
        assertNull(liveSpeedKmh(20f, false, 0))
        assertNull(liveSpeedKmh(20f, true, 5001))
        assertNull(liveSpeedKmh(20f, true, -1))
        assertEquals(72, liveSpeedKmh(20f, true, 5000))
    }

    @Test
    fun invalidSpeedIsUnavailable() {
        assertNull(liveSpeedKmh(-1f, true, 0))
        assertNull(liveSpeedKmh(Float.NaN, true, 0))
        assertNull(liveSpeedKmh(Float.POSITIVE_INFINITY, true, 0))
    }
}
