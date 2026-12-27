package al.car.music

import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/** Move an existing item rather than adding a duplicate; preserve the playing item and position. */
fun Player.enqueueNext(item: MediaItem): Boolean {
    if (currentMediaItem?.mediaId == item.mediaId) return false
    val current = currentMediaItemIndex
    val existing =
        (0 until mediaItemCount).firstOrNull { getMediaItemAt(it).mediaId == item.mediaId }
    if (existing != null) moveMediaItem(existing, if (existing < current) current else current + 1)
    else addMediaItem((current + 1).coerceIn(0, mediaItemCount), item)
    return true
}
