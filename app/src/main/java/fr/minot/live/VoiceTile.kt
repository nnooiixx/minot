package fr.minot.live

import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import fr.minot.Quick
import fr.minot.quickIntent

/** Bouton « Parler à Minot » du volet des réglages rapides. */
@RequiresApi(24)
class VoiceTile : TileService() {
    override fun onStartListening() { qsTile?.run { state = Tile.STATE_INACTIVE; updateTile() } }
    override fun onClick() {
        val go = quickIntent(this, Quick.VOICE)
        // Le micro ne s’ouvre qu’une fois le téléphone déverrouillé.
        unlockAndRun {
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 7, go, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            else @Suppress("DEPRECATION") @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated") startActivityAndCollapse(go)
        }
    }
}
