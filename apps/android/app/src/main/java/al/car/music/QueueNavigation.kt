package al.car.music

import androidx.media3.common.C
import androidx.media3.common.Player

/** After a playback error the player is idle: without prepare() it looks frozen. */
fun Player.wakeIfIdle() {
    if (playbackState == Player.STATE_IDLE && mediaItemCount > 0) prepare()
}

/** Manual skipping wraps the active queue without changing automatic repeat behavior. */
fun Player.skipCircular(next: Boolean) {
    if (mediaItemCount == 0) return
    val adjacent = if (next) nextMediaItemIndex else previousMediaItemIndex
    val target =
        if (adjacent != C.INDEX_UNSET) adjacent
        else {
            if (next) currentTimeline.getFirstWindowIndex(shuffleModeEnabled)
            else currentTimeline.getLastWindowIndex(shuffleModeEnabled)
        }
    if (target != C.INDEX_UNSET) seekToDefaultPosition(target)
}
