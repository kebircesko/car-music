package al.car.music

import java.io.File

object OfflineStorage {
    fun excludedIds(library: List<SongEntity>, ids: Set<String>, keep: Boolean, only: Boolean): Set<String> =
        library.filter { !it.remoteRemoved && !it.isLocal && (only || it.id in ids) }
            .filter { if (only) it.id !in ids else !keep }.map { it.id }.toSet()

    fun removeCopy(song: SongEntity, protectedPaths: Set<String>, partialRoot: File) {
        for (path in listOfNotNull(song.localPath, song.artworkPath).distinct()) {
            if (path !in protectedPaths) {
                val file = File(path)
                check(!file.exists() || file.delete()) { "Nuk u lirua skedari lokal" }
            }
        }
        partialRoot.listFiles()?.filter { it.name.startsWith(song.id + "-") }?.forEach {
            check(!it.exists() || it.delete()) { "Nuk u lirua skedari lokal" }
        }
    }
}
