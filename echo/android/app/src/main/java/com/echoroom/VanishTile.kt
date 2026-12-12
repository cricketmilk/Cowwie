package com.echoroom

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlin.concurrent.thread

/**
 * A quick-settings tile: lit while the room is live, and one tap takes it down, from the
 * lock screen's shade or anywhere else, without opening the app. Add it by editing the
 * quick-settings panel and dragging "Vanish room" in.
 */
class VanishTile : TileService() {
    override fun onStartListening() = ask(Control.STATUS)

    override fun onClick() {
        if (qsTile?.state == Tile.STATE_ACTIVE) ask(Control.VANISH) else ask(Control.STATUS)
    }

    private fun ask(action: String) {
        val p = Store(this).pairing()
        if (p == null) {
            show(Tile.STATE_UNAVAILABLE, "Not paired")
            return
        }
        thread {
            val live = runCatching { Control.call(p, action).live }.getOrNull()
            when (live) {
                true -> show(Tile.STATE_ACTIVE, "Live: tap to vanish")
                false -> show(Tile.STATE_INACTIVE, "Not there")
                null -> show(Tile.STATE_INACTIVE, "No answer")
            }
        }
    }

    private fun show(state: Int, line: String) {
        val t = qsTile ?: return
        t.state = state
        t.label = "Vanish room"
        if (android.os.Build.VERSION.SDK_INT >= 29) t.subtitle = line
        t.updateTile()
    }
}
