package br.relogiofalante

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Atalho nas configuracoes rapidas: liga e cancela o sono com o ultimo tempo usado. */
class SleepTile : TileService() {
    override fun onStartListening() = refresh()

    override fun onClick() {
        val c = Store.load(this)
        val now = System.currentTimeMillis()
        if (c.enabled) {
            val until = if (c.paused(now)) 0L else now + c.lastPause * 60_000L
            Store.save(this, c.copy(pauseUntil = until))
        }
        refresh()
    }

    private fun refresh() {
        val t = qsTile ?: return
        val c = Store.load(this)
        val paused = c.paused(System.currentTimeMillis())
        t.state = when {
            !c.enabled -> Tile.STATE_UNAVAILABLE
            paused -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        if (Build.VERSION.SDK_INT >= 29) {
            t.subtitle = when {
                !c.enabled -> "Relógio desligado"
                paused -> "Volta às ${clock(c.pauseUntil)}"
                else -> "Pausar ${duration(c.lastPause)}"
            }
        }
        t.updateTile()
    }
}
