package al.car.music

import android.view.KeyEvent
import androidx.media3.common.Player

object SteeringButtons {
    fun handle(player: Player, keyCode: Int, action: Int, repeatCount: Int): Boolean {
        val next = when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_NEXT -> true
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> false
            else -> return false
        }
        if (action == KeyEvent.ACTION_DOWN && repeatCount == 0) player.skipCircular(next)
        return true
    }
}
