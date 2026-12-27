package al.car.music

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class ExtraFeaturesTest {
    private class Fixture(ids: List<String>, private val currentId: String? = null) {
        val items = ids.map { MediaItem.Builder().setMediaId(it).build() }.toMutableList()
        val player =
            Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) {
                _,
                method,
                args ->
                when (method.name) {
                    "getCurrentMediaItem" -> items.firstOrNull { it.mediaId == currentId }
                    "getCurrentMediaItemIndex" ->
                        items
                            .indexOfFirst { it.mediaId == currentId }
                            .let { if (it < 0) C.INDEX_UNSET else it }
                    "getMediaItemCount" -> items.size
                    "getMediaItemAt" -> items[args!![0] as Int]
                    "addMediaItem" -> {
                        items.add(args!![0] as Int, args[1] as MediaItem)
                        null
                    }
                    "moveMediaItem" -> {
                        items.add(args!![1] as Int, items.removeAt(args[0] as Int))
                        null
                    }
                    else -> error("Queue edit changed playback state: ${method.name}")
                }
            } as Player

        fun ids() = items.map { it.mediaId }
    }

    private fun item(id: String) = MediaItem.Builder().setMediaId(id).build()

    @Test
    fun playNextMovesAnEarlierSongBehindTheCurrentSong() {
        val original = listOf("A", "B", "C", "D")
        val fixture = Fixture(original, "C")
        assertTrue(fixture.player.enqueueNext(item("A")))
        assertEquals(listOf("B", "C", "A", "D"), fixture.ids())
        assertEquals("C", fixture.player.currentMediaItem?.mediaId)
        assertEquals(listOf("A", "B", "C", "D"), original)
    }

    @Test
    fun playNextMovesAFutureSongWithoutDuplicatingIt() {
        val fixture = Fixture(listOf("A", "B", "C", "D"), "A")
        fixture.player.enqueueNext(item("D"))
        fixture.player.enqueueNext(item("D"))
        assertEquals(listOf("A", "D", "B", "C"), fixture.ids())
    }

    @Test
    fun playNextAfterLastSongAppendsTheRequestedSong() {
        val fixture = Fixture(listOf("A", "B", "C"), "C")
        fixture.player.enqueueNext(item("A"))
        assertEquals(listOf("B", "C", "A"), fixture.ids())
        assertEquals("C", fixture.player.currentMediaItem?.mediaId)
    }

    @Test
    fun playNextInsertsNewSongsWithoutChangingTheCurrentItem() {
        val fixture = Fixture(listOf("A", "B", "C"), "B")
        fixture.player.enqueueNext(item("D"))
        assertEquals(listOf("A", "B", "D", "C"), fixture.ids())
    }

    @Test
    fun currentSongIsNotDuplicatedOrRestarted() {
        val fixture = Fixture(listOf("A", "B"), "A")
        assertFalse(fixture.player.enqueueNext(item("A")))
        assertEquals(listOf("A", "B"), fixture.ids())
    }

    @Test
    fun anEmptyQueueAcceptsItsFirstSong() {
        val fixture = Fixture(emptyList())
        fixture.player.enqueueNext(item("A"))
        assertEquals(listOf("A"), fixture.ids())
    }

    @Test
    fun missingArtistCanBeInferredWithoutOverwritingTaggedMetadata() {
        assertEquals(
            MetadataLabels.Labels("My song", "Artist"),
            MetadataLabels.resolve("Artist - My_song.mp3", "Unknown artist"),
        )
        assertEquals(
            MetadataLabels.Labels("Artist - Song", "Tagged artist"),
            MetadataLabels.resolve("Artist - Song", "Tagged artist"),
        )
        assertEquals(MetadataLabels.Labels("Song", ""), MetadataLabels.resolve("Song", ""))
    }

    @Test
    fun equalizerPresetsUseFrequencySpecificBoundedGains() {
        assertEquals(4.0, AudioTuning.bandGain("bass", 100.0), 0.0)
        assertEquals(0.0, AudioTuning.bandGain("bass", 1000.0), 0.0)
        assertEquals(3.0, AudioTuning.bandGain("vocal", 2000.0), 0.0)
        assertEquals(-2.0, AudioTuning.bandGain("vocal", 80.0), 0.0)
        assertEquals(2.0, AudioTuning.bandGain("road", 2000.0), 0.0)
        assertEquals(0.0, AudioTuning.bandGain("off", 2000.0), 0.0)
    }
}
