package al.car.music

import java.io.File

// Both the foreground controller and background service use the same offline-only queue policy.
object OfflineLibrary {
    fun playable(songs: List<SongEntity>): List<SongEntity> =
        songs
            .distinctBy { it.id }
            .filter { song -> !song.offlineExcluded && song.localPath?.let { File(it).isFile } == true }

    fun playlist(songs: List<SongEntity>, orderedIds: List<String>): List<SongEntity> {
        val indexed = songs.associateBy { it.id }
        return playable(orderedIds.mapNotNull { indexed[it] })
    }
}
