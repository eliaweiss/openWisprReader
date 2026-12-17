package app.openwisprreader

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * A Quick Settings tile that opens the pop-up on the clipboard, for apps that only allow Copy.
 *
 * The tile never touches the clipboard itself: since Android 10 only the focused app may read
 * it, so the pop-up reads it once it has window focus ([SummarizeActivity.onWindowFocusChanged]).
 */
abstract class ClipboardTileService : TileService() {

    /** The pop-up component to open: SummarizeActivity or its ReadAloud alias. */
    protected abstract val target: String

    /** A stable, distinct request code per tile, so the two PendingIntents never replace each other. */
    protected abstract val requestCode: Int

    override fun onStartListening() {
        super.onStartListening()
        // An action button, not a toggle: always shown as inactive.
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { open() } else open()
    }

    private fun open() {
        val intent = Intent()
            .setComponent(ComponentName(this, target))
            .putExtra(EXTRA_SOURCE, SOURCE_CLIPBOARD)
            // A fresh pop-up every time, in its own task, never on top of an old one.
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14+: only the PendingIntent overload is allowed.
            val pending = PendingIntent.getActivity(
                this,
                requestCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

/** "Summarize": summarizes the clipboard and reads the summary. */
class SummarizeTileService : ClipboardTileService() {
    override val target = "app.openwisprreader.SummarizeActivity"
    override val requestCode = 1
}

/** "Read aloud": reads the clipboard as is. */
class ReadAloudTileService : ClipboardTileService() {
    override val target = "app.openwisprreader.ReadAloud"
    override val requestCode = 2
}
