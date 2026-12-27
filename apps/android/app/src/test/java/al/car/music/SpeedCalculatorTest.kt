package al.car.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpeedCalculatorTest {
    /** 0.00018 degrees of latitude is about 20 m: 72 km/h when covered in one second. */
    private fun fix(step: Int, speed: Float?, received: Long = step * 1000L, moving: Boolean = true) =
        SpeedCalculator.Fix(
            if (moving) 42.0 + step * 0.00018 else 42.0, 21.0, step * 1000L, received, speed, 5f)

    @Test
    fun usesReportedSpeedAndExpires() {
        val c = SpeedCalculator()
        assertNull(c.kmh(0))
        c.add(fix(1, 10f))
        assertEquals(36, c.kmh(1500))
        assertNull(c.kmh(7000))
    }

    @Test
    fun calculatesSpeedWhenChipSendsNone() {
        val c = SpeedCalculator()
        c.add(fix(1, null))
        assertNull(c.kmh(1000))
        c.add(fix(2, null))
        assertEquals(72, c.kmh(2000))
    }

    @Test
    fun fixesArrivingInABunchStillWork() {
        val c = SpeedCalculator()
        for (i in 1..4) c.add(fix(i, null, received = 5000L + i))
        assertEquals(72, c.kmh(5100))
    }

    @Test
    fun chipStuckAtZeroIsReplacedByMeasuredSpeed() {
        val c = SpeedCalculator()
        for (i in 1..3) c.add(fix(i, 0f))
        assertEquals(0, c.kmh(3000))
        for (i in 4..5) c.add(fix(i, 0f))
        assertEquals(72, c.kmh(5000))
        c.add(fix(6, 15f)) // The chip works after all.
        assertEquals(54, c.kmh(6000))
    }

    @Test
    fun standingStillIsZeroAndJumpsAreIgnored() {
        val c = SpeedCalculator()
        for (i in 1..6) c.add(fix(i, 0f, moving = false))
        assertEquals(0, c.kmh(6000))
        val d = SpeedCalculator()
        d.add(fix(1, null))
        d.add(fix(2, null))
        d.add(SpeedCalculator.Fix(43.0, 21.0, 3000, 3000, null, 5f))
        assertEquals(72, d.kmh(3000))
    }

    @Test
    fun slowChipsGetMoreTime() {
        val c = SpeedCalculator()
        c.add(fix(1, 10f, received = 1000))
        c.add(fix(4, 10f, received = 4000))
        assertEquals(36, c.kmh(11000))
        assertNull(c.kmh(14000))
    }
}
