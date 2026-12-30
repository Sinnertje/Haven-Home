@file:Suppress("UnsafeOptInUsageError")

package nl.ourhaven.home

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/** Speelt één opname af met ExoPlayer; die kan de in blokjes opgeslagen bestanden van de deurbel aan. */
class PlayerActivity : Activity() {

    private lateinit var view: PlayerView
    private var player: ExoPlayer? = null
    private var position = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        position = savedInstanceState?.getLong("position") ?: 0L
        view = PlayerView(this)
        view.setBackgroundColor(Color.BLACK)
        view.setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
        setContentView(view)
    }

    override fun onStart() {
        super.onStart()
        val created = ExoPlayer.Builder(this).build()
        created.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(
                    this@PlayerActivity, "Afspelen lukt niet (${error.errorCodeName})", Toast.LENGTH_LONG
                ).show()
                finish()
            }
        })
        view.player = created
        created.setMediaItem(MediaItem.fromUri(intent.getStringExtra("url").orEmpty()))
        created.seekTo(position)
        created.playWhenReady = true
        created.prepare()
        player = created
    }

    override fun onStop() {
        super.onStop()
        player?.let {
            position = it.currentPosition
            it.release()
        }
        player = null
        view.player = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong("position", player?.currentPosition ?: position)
    }
}
