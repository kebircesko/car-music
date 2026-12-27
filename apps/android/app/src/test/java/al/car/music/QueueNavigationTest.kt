package al.car.music

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Test

class QueueNavigationTest {
    private class QueueTimeline(private val order: List<Int>) : Timeline() {
        override fun getWindowCount() = order.size

        override fun getPeriodCount() = order.size

        override fun getFirstWindowIndex(shuffleModeEnabled: Boolean) =
            if (order.isEmpty()) C.INDEX_UNSET else if (shuffleModeEnabled) order.first() else 0

        override fun getLastWindowIndex(shuffleModeEnabled: Boolean) =
            if (order.isEmpty()) C.INDEX_UNSET
            else if (shuffleModeEnabled) order.last() else order.lastIndex

        override fun getWindow(index: Int, window: Window, projection: Long): Window =
            error("Not needed for skipping")

        override fun getPeriod(index: Int, period: Period, ids: Boolean): Period =
            error("Not needed for skipping")

        override fun getIndexOfPeriod(uid: Any) = C.INDEX_UNSET

        override fun getUidOfPeriod(index: Int): Any = index
    }

    private class PlayerFixture(
        count: Int,
        next: Int = C.INDEX_UNSET,
        previous: Int = C.INDEX_UNSET,
        shuffle: Boolean = false,
        order: List<Int> = (0 until count).toList(),
    ) {
        val seeks = mutableListOf<Int>()
        val player =
            Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) {
                _,
                method,
                args ->
                when (method.name) {
                    "getMediaItemCount" -> count
                    "getNextMediaItemIndex" -> next
                    "getPreviousMediaItemIndex" -> previous
                    "getShuffleModeEnabled" -> shuffle
                    "getCurrentTimeline" -> QueueTimeline(order)
                    "seekToDefaultPosition" -> {
                        seeks.add(args!![0] as Int)
                        null
                    }
                    else -> error("Skipping must not change playback/repeat state: ${method.name}")
                }
            } as Player
    }

    @Test
    fun nextFromLastWrapsToFirst() {
        val fixture = PlayerFixture(11)
        fixture.player.skipCircular(next = true)
        assertEquals(listOf(0), fixture.seeks)
    }

    @Test
    fun previousFromFirstWrapsToLast() {
        val fixture = PlayerFixture(11)
        fixture.player.skipCircular(next = false)
        assertEquals(listOf(10), fixture.seeks)
    }

    @Test
    fun ordinarySkipsUseThePlayersAdjacentItem() {
        val fixture = PlayerFixture(11, next = 5, previous = 3)
        fixture.player.skipCircular(next = true)
        fixture.player.skipCircular(next = false)
        assertEquals(listOf(5, 3), fixture.seeks)
    }

    @Test
    fun shuffleWrapsToTheEndpointsOfTheShuffleOrder() {
        val fixture = PlayerFixture(4, shuffle = true, order = listOf(2, 0, 3, 1))
        fixture.player.skipCircular(next = true)
        fixture.player.skipCircular(next = false)
        assertEquals(listOf(2, 1), fixture.seeks)
    }

    @Test
    fun aSingleSongCanBeRestartedInEitherDirection() {
        val fixture = PlayerFixture(1)
        fixture.player.skipCircular(next = true)
        fixture.player.skipCircular(next = false)
        assertEquals(listOf(0, 0), fixture.seeks)
    }

    @Test
    fun anEmptyQueueDoesNotSeek() {
        val fixture = PlayerFixture(0)
        fixture.player.skipCircular(next = true)
        fixture.player.skipCircular(next = false)
        assertEquals(emptyList<Int>(), fixture.seeks)
    }

    @Test
    fun aTemporarilyEmptyTimelineDoesNotSeekToAnInvalidIndex() {
        val fixture = PlayerFixture(1, order = emptyList())
        fixture.player.skipCircular(next = true)
        fixture.player.skipCircular(next = false)
        assertEquals(emptyList<Int>(), fixture.seeks)
    }
    @Test
    fun steeringPressSkipsOnceAndLeavesOtherMediaCommandsToAndroid() {
        val fixture = PlayerFixture(3, next = 1, previous = 2)
        org.junit.Assert.assertTrue(SteeringButtons.handle(fixture.player, 87, 0, 0))
        org.junit.Assert.assertTrue(SteeringButtons.handle(fixture.player, 87, 0, 1))
        org.junit.Assert.assertTrue(SteeringButtons.handle(fixture.player, 87, 1, 0))
        org.junit.Assert.assertTrue(SteeringButtons.handle(fixture.player, 88, 0, 0))
        assertEquals(listOf(1, 2), fixture.seeks)
        for (key in listOf(85, 126, 127, 86, 24, 25))
            org.junit.Assert.assertFalse(SteeringButtons.handle(fixture.player, key, 0, 0))
    }

}
