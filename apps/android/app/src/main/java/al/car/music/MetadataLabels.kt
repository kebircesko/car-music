package al.car.music

object MetadataLabels {
    data class Labels(val title: String, val artist: String)

    private val separator = Regex("\\s[-–—]\\s")

    fun resolve(title: String, artist: String): Labels {
        val clean = title.replace('_', ' ').removeSuffix(".mp3").trim()
        val unknown = artist.isBlank() || artist.equals("Unknown artist", true)
        val parts = clean.split(separator, limit = 2)
        return if (unknown && parts.size == 2 && parts.all { it.isNotBlank() })
            Labels(parts[1], parts[0])
        else Labels(clean, artist)
    }
}

data class QueueEntry(val id: String, val title: String, val artist: String)

data class AudioPreferences(
    val preset: String,
    val normalize: Boolean,
    val equalizerAvailable: Boolean,
    val boostAvailable: Boolean,
)
