package nl.ourhaven.home

import android.app.Activity
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.MediaController
import android.widget.ProgressBar
import android.widget.Toast
import android.widget.VideoView

/** Speelt één opname af. */
class PlayerActivity : Activity() {

    private lateinit var video: VideoView
    private var position = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        position = savedInstanceState?.getInt("position") ?: 0

        video = VideoView(this)
        val wait = ProgressBar(this)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val full = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        root.addView(video, FrameLayout.LayoutParams(full, full, Gravity.CENTER))
        root.addView(wait, FrameLayout.LayoutParams(wrap, wrap, Gravity.CENTER))
        setContentView(root)

        val controls = MediaController(this)
        controls.setAnchorView(video)
        video.setMediaController(controls)
        video.setOnPreparedListener {
            wait.visibility = View.GONE
            video.seekTo(position)
            video.start()
        }
        video.setOnErrorListener { _, _, _ ->
            wait.visibility = View.GONE
            Toast.makeText(this, "Deze opname kan niet worden afgespeeld", Toast.LENGTH_LONG).show()
            finish()
            true
        }
        video.setVideoURI(Uri.parse(intent.getStringExtra("url").orEmpty()))
    }

    override fun onPause() {
        super.onPause()
        position = video.currentPosition
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("position", position)
    }
}
