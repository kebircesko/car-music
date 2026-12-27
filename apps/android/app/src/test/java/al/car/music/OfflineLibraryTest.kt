package al.car.music

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class OfflineLibraryTest {
    private fun track(id: String, path: String?, removed: Boolean = false) =
        SongEntity(
            id,
            "Song $id",
            "Artist",
            "",
            1.0,
            10,
            "hash",
            1,
            "now",
            localPath = path,
            localSha256 = "hash",
            remoteRemoved = removed,
        )

    @Test
    fun `offline queue contains 100 existing files without server or credentials`() {
        val root = Files.createTempDirectory("offline-library-").toFile()
        try {
            val songs =
                (0 until 100).map { index ->
                    val file = File(root, "$index.mp3")
                    file.writeBytes(ByteArray(10))
                    track("$index", file.path)
                }
            assertEquals(100, OfflineLibrary.playable(songs).size)
            assertEquals(
                listOf("30", "2", "19"),
                OfflineLibrary.playlist(songs, listOf("30", "2", "missing", "19")).map { it.id },
            )
            assertEquals(
                100,
                OfflineLibrary.playable(
                        songs +
                            track("pending", null) +
                            track("lost", File(root, "absent.mp3").path)
                    )
                    .size,
            )
            assertEquals(100, OfflineLibrary.playable(songs + songs).size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `remote removal preserves downloaded song in offline playlist until explicit local deletion`() {
        val root = Files.createTempDirectory("offline-removal-").toFile()
        try {
            val file = File(root, "retained.mp3").apply { writeBytes(ByteArray(10)) }
            val retained = track("removed", file.path, true)
            assertEquals(listOf(retained), OfflineLibrary.playable(listOf(retained)))
            file.delete()
            assertTrue(OfflineLibrary.playable(listOf(retained)).isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }
}
