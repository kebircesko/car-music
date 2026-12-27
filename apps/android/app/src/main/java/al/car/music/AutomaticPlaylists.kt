package al.car.music

object AutomaticPlaylists {
    val names = listOf("Të shtuara së fundmi", "Më të dëgjuarat", "Ende të padëgjuara")

    fun songs(kind: Int, library: List<SongEntity>): List<SongEntity> {
        val available = library.filter { !it.remoteRemoved }
        return when (kind) {
            0 -> available.sortedWith(compareByDescending<SongEntity> {
                if (it.addedAt > 0) it.addedAt
                else runCatching { java.time.Instant.parse(it.updatedAt).toEpochMilli() }.getOrDefault(0)
            }.thenBy { it.id }).take(50)
            1 -> available.filter { it.playCount > 0 }
                .sortedWith(compareByDescending<SongEntity> { it.playCount }
                    .thenByDescending { it.lastPlayedAt }.thenBy { it.id }).take(50)
            2 -> available.filter { it.playCount == 0L }.sortedBy { it.title.lowercase() }
            else -> emptyList()
        }
    }
}

/** Counts listening time, not seeks or taps; at most one play per queue occurrence. */
class ListeningCounter {
    private var id = ""
    private var playing = false
    private var since = 0L
    private var elapsed = 0L
    private var threshold = 30000L
    private var counted = false

    fun sample(newId: String, isPlaying: Boolean, duration: Long, now: Long): String? {
        if (playing) elapsed += (now - since).coerceAtLeast(0)
        val result = if (!counted && id.isNotEmpty() && elapsed >= threshold) {
            counted = true
            id
        } else null
        if (newId != id) {
            id = newId
            elapsed = 0
            counted = false
        }
        threshold = if (duration > 0) minOf(30000L, (duration / 2).coerceAtLeast(1)) else 30000L
        playing = isPlaying
        since = now
        return result
    }

    fun restartOccurrence() {
        elapsed = 0
        counted = false
    }
}
