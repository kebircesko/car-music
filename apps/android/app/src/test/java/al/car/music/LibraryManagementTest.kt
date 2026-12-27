package al.car.music

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class LibraryManagementTest {
    private fun song(id: String, count: Long = 0, added: Long = 0, last: Long = 0) =
        SongEntity(id, id, "artist", "album", 120.0, 3, "hash", 1, "2026-01-01T00:00:00Z",
            playCount = count, addedAt = added, lastPlayedAt = last)

    @Test fun automaticListsUseLocalHistoryAndExcludeRemovedSongs() {
        val songs = listOf(song("a", 2, 10, 40), song("b", 2, 20, 50), song("c", added = 30),
            song("removed", 99, 100).copy(remoteRemoved = true))
        assertEquals(listOf("c", "b", "a"), AutomaticPlaylists.songs(0, songs).map { it.id })
        assertEquals(listOf("b", "a"), AutomaticPlaylists.songs(1, songs).map { it.id })
        assertEquals(listOf("c"), AutomaticPlaylists.songs(2, songs).map { it.id })
        assertEquals(50, AutomaticPlaylists.songs(0, (0..70).map { song("$it", added = it.toLong()) }).size)
    }

    @Test fun listeningExcludesPausesAndCountsOnlyOnceUntilRepeat() {
        val counter = ListeningCounter()
        assertNull(counter.sample("a", true, 120000, 0))
        assertNull(counter.sample("a", false, 120000, 10000))
        assertNull(counter.sample("a", true, 120000, 100000))
        assertNull(counter.sample("a", true, 120000, 119999))
        assertEquals("a", counter.sample("a", true, 120000, 120000))
        assertNull(counter.sample("a", true, 120000, 200000))
        counter.restartOccurrence()
        assertEquals("a", counter.sample("a", true, 120000, 230000))
    }

    @Test fun shortSongsAndTransitionsAttributeTimeToThePreviousTrack() {
        val counter = ListeningCounter()
        counter.sample("short", true, 10000, 0)
        assertEquals("short", counter.sample("next", true, 120000, 5000))
        assertNull(counter.sample("other", true, 120000, 6000))
        assertNull(counter.sample("other", true, 120000, 35000))
        assertEquals("other", counter.sample("other", false, 120000, 36000))
    }

    @Test fun playlistSelectionExcludesOtherSongsButPreservesRemovedEntries() {
        val library = listOf(song("a"), song("b"), song("old").copy(remoteRemoved = true))
        assertEquals(setOf("b"), OfflineStorage.excludedIds(library, setOf("a"), true, true))
        assertEquals(setOf("a"), OfflineStorage.excludedIds(library, setOf("a"), false, false))
        assertTrue(OfflineStorage.excludedIds(library, setOf("a"), true, false).isEmpty())
        assertEquals(setOf("a", "b"), OfflineStorage.excludedIds(library, emptySet(), true, true))
    }

    @Test fun freeingCopiesPreservesSharedAudioAndOtherPartialDownloads() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val shared = File(root, "shared.mp3").apply { writeText("mp3") }
            val artwork = File(root, "a.art").apply { writeText("art") }
            val partial = File(root, "a-hash.part").apply { writeText("part") }
            val other = File(root, "b-hash.part").apply { writeText("keep") }
            val song = song("a").copy(localPath = shared.path, artworkPath = artwork.path)
            OfflineStorage.removeCopy(song, setOf(shared.path), root)
            assertTrue(shared.exists()); assertTrue(other.exists())
            assertFalse(artwork.exists()); assertFalse(partial.exists())
            assertTrue(OfflineLibrary.playable(listOf(song.copy(offlineExcluded = true))).isEmpty())
            OfflineStorage.removeCopy(song, emptySet(), root)
            assertFalse(shared.exists())
            OfflineStorage.removeCopy(song, emptySet(), root) // Repeated cleanup is safe.
        } finally { root.deleteRecursively() }
    }
}
