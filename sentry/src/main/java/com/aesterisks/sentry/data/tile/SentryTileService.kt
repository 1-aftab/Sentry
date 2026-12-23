package com.aesterisks.sentry.data.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.data.widget.SentryWidgetProvider

/** Quick Settings tile: one pull-down tap to pause/resume auto-reply. */
class SentryTileService : TileService() {

    private fun refresh() {
        SentryPreferences.init(applicationContext)
        val on = SentryPreferences.autoReplyEnabled.value
        qsTile?.let { tile ->
            tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            tile.label = if (on) "Sentry: on" else "Sentry: paused"
            tile.updateTile()
        }
    }

    override fun onStartListening() = refresh()

    override fun onClick() {
        SentryPreferences.init(applicationContext)
        SentryPreferences.autoReplyEnabled.set(!SentryPreferences.autoReplyEnabled.value)
        SentryWidgetProvider.updateAll(applicationContext)
        refresh()
    }
}
