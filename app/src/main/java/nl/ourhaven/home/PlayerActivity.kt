@file:Suppress("UnsafeOptInUsageError")

package nl.ourhaven.home

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.io.File
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.abs

/** Speelt een opname af, met zoomen, bladeren, opslaan, delen en foto maken. */
class PlayerActivity : Activity() {

    private lateinit var view: PlayerView
    private lateinit var bar: LinearLayout
    private lateinit var title: TextView
    private lateinit var older: TextView
    private lateinit var newer: TextView
    private var player: ExoPlayer? = null

    private var urls: List<String> = emptyList()
    private var times = LongArray(0)
    private var index = 0 // 0 = de nieuwste
    private var position = 0L
    private var speed = 1f
    private var muted = false
    private var landscape = false

    private var zoom = 1f
    private var zoomedDuringTouch = false

    private val speeds = floatArrayOf(0.5f, 1f, 1.5f, 2f)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        urls = intent.getStringArrayListExtra("urls").orEmpty()
        times = intent.getLongArrayExtra("times") ?: LongArray(0)
        index = savedInstanceState?.getInt("index") ?: intent.getIntExtra("index", 0)
        position = savedInstanceState?.getLong("position") ?: 0L
        if (urls.isEmpty() || times.size != urls.size) {
            finish()
            return
        }
        index = index.coerceIn(0, urls.size - 1)

        view = layoutInflater.inflate(R.layout.player_view, null) as PlayerView
        view.setShowPreviousButton(false)
        view.setShowNextButton(false)
        view.controllerShowTimeoutMs = 4000

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        val full = ViewGroup.LayoutParams.MATCH_PARENT
        root.addView(view, FrameLayout.LayoutParams(full, full))
        bar = buildBar()
        root.addView(bar, FrameLayout.LayoutParams(full, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        setContentView(root)

        // De knoppen bovenin verschijnen en verdwijnen samen met de afspeelknoppen.
        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { bar.visibility = it })
        addGestures()
        updateTitle()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun button(text: String, action: (TextView) -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            setColor(0xCC112933.toInt())
            cornerRadius = dp(22).toFloat()
        }
        isClickable = true
        isFocusable = true
        setOnClickListener {
            action(this)
            view.showController()
        }
    }

    private fun buttonRow(vararg buttons: View) = LinearLayout(this).apply {
        for (item in buttons) {
            addView(item, LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
        }
    }

    private fun buildBar(): LinearLayout {
        title = TextView(this).apply {
            textSize = 17f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
        }
        older = button("‹ Ouder") { step(1) }
        newer = button("Nieuwer ›") { step(-1) }
        val speedButton = button("Snelheid 1×") { speedButton ->
            speed = speeds[(speeds.indexOfFirst { it == speed } + 1) % speeds.size]
            player?.setPlaybackSpeed(speed)
            speedButton.text = "Snelheid ${if (speed % 1f == 0f) speed.toInt().toString() else speed.toString().replace('.', ',')}×"
        }
        val sound = button("Geluid aan") { sound ->
            muted = !muted
            player?.volume = if (muted) 0f else 1f
            sound.text = if (muted) "Geluid uit" else "Geluid aan"
        }
        val photo = button("Foto") { takePhoto() }
        val save = button("Opslaan") { saveVideo() }
        val share = button("Delen") { shareVideo() }
        val turn = button("Draaien") { turn() }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), 0)
            addView(title)
            addView(buttonRow(older, speedButton, sound, newer))
            addView(buttonRow(photo, save, share, turn))
        }
    }

    private fun updateTitle() {
        title.text = SimpleDateFormat("EEEE d MMMM, HH:mm:ss", Locale("nl", "NL")).format(Date(times[index]))
            .replaceFirstChar { it.uppercase() }
        older.alpha = if (index < urls.size - 1) 1f else 0.4f
        newer.alpha = if (index > 0) 1f else 0.4f
    }

    private fun step(direction: Int) {
        val target = index + direction
        if (target < 0 || target >= urls.size) {
            toast(if (direction > 0) "Dit is de oudste opname" else "Dit is de nieuwste opname")
            return
        }
        index = target
        position = 0L
        resetZoom()
        updateTitle()
        player?.let {
            it.setMediaItem(MediaItem.fromUri(urls[index]))
            it.prepare()
            it.play()
        }
    }

    // Knijpen = zoomen, schuiven = rondkijken, dubbel tikken = heel beeld, vegen = andere opname.
    @SuppressLint("ClickableViewAccessibility")
    private fun addGestures() {
        val pinch = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoom = (zoom * detector.scaleFactor).coerceIn(1f, 4f)
                move(0f, 0f)
                return true
            }
        })
        val taps = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (view.isControllerFullyVisible) view.hideController() else view.showController()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (zoom > 1f) resetZoom() else {
                    zoom = 2f
                    move(0f, 0f)
                }
                return true
            }

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                if (zoom > 1f) move(-distanceX, -distanceY)
                return true
            }

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (zoom > 1f || zoomedDuringTouch || e1 == null) return false
                val across = e2.x - e1.x
                if (abs(across) > dp(80) && abs(across) > abs(e2.y - e1.y) * 2) step(if (across < 0) -1 else 1)
                return true
            }
        })
        view.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) zoomedDuringTouch = false
            if (event.pointerCount > 1) zoomedDuringTouch = true
            pinch.onTouchEvent(event)
            taps.onTouchEvent(event)
            true
        }
    }

    private fun move(x: Float, y: Float) {
        val video = view.videoSurfaceView ?: return
        video.scaleX = zoom
        video.scaleY = zoom
        val maxX = ((video.width * zoom - view.width) / 2f).coerceAtLeast(0f)
        val maxY = ((video.height * zoom - view.height) / 2f).coerceAtLeast(0f)
        video.translationX = (video.translationX + x).coerceIn(-maxX, maxX)
        video.translationY = (video.translationY + y).coerceIn(-maxY, maxY)
    }

    private fun resetZoom() {
        zoom = 1f
        move(0f, 0f)
    }

    private fun turn() {
        landscape = !landscape
        requestedOrientation =
            if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (landscape) {
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        } else 0
        view.post { resetZoom() }
    }

    private fun fileName(extension: String) =
        "Voordeur " + SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(Date(times[index])) + "." + extension

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun download(address: String, output: OutputStream) {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 30000
        try {
            connection.inputStream.use { it.copyTo(output) }
        } finally {
            connection.disconnect()
        }
    }

    /** Zet een nieuw bestand in de galerij van de telefoon, in de map "Haven Home". */
    private fun toGallery(name: String, video: Boolean, write: (OutputStream) -> Unit) {
        if (Build.VERSION.SDK_INT < 29) throw UnsupportedOperationException()
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else "image/jpeg")
            val folder = if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/Haven Home")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection =
            if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val uri = contentResolver.insert(collection, values) ?: throw IllegalStateException()
        try {
            contentResolver.openOutputStream(uri)!!.use(write)
            contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            throw e
        }
    }

    private fun inBackground(done: String, failed: String, work: () -> Unit) {
        val app = applicationContext
        thread {
            val text = try {
                work()
                done
            } catch (e: Exception) {
                failed
            }
            runOnUiThread { if (text.isNotEmpty()) Toast.makeText(app, text, Toast.LENGTH_LONG).show() }
        }
    }

    private fun takePhoto() {
        val texture = view.videoSurfaceView as? TextureView
        val size = player?.videoSize
        val bitmap = if (texture != null && size != null && size.width > 0) {
            texture.getBitmap(size.width, size.height)
        } else null
        if (bitmap == null) {
            toast("Nog geen beeld om te bewaren")
            return
        }
        val name = fileName("jpg")
        inBackground("Foto staat in je galerij (Haven Home)", "Foto bewaren is niet gelukt") {
            toGallery(name, false) { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        }
    }

    private fun saveVideo() {
        val address = urls[index]
        val name = fileName("mp4")
        toast("Opslaan...")
        inBackground("Filmpje staat in je galerij (Haven Home)", "Opslaan is niet gelukt") {
            toGallery(name, true) { download(address, it) }
        }
    }

    private fun shareVideo() {
        val address = urls[index]
        val name = fileName("mp4")
        toast("Klaarzetten om te delen...")
        inBackground("", "Delen is niet gelukt") {
            val folder = File(cacheDir, "share")
            folder.mkdirs()
            folder.listFiles()?.forEach { it.delete() }
            val file = File(folder, name)
            file.outputStream().use { download(address, it) }
            runOnUiThread {
                val uri = Uri.parse("content://$packageName.files/share/${Uri.encode(name)}")
                val send = Intent(Intent.ACTION_SEND)
                    .setType("video/mp4")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                send.clipData = android.content.ClipData.newRawUri(name, uri)
                if (!isFinishing) startActivity(Intent.createChooser(send, "Opname delen"))
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (urls.isEmpty()) return
        val created = ExoPlayer.Builder(this).build()
        created.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                toast("Afspelen lukt niet (${error.errorCodeName})")
            }
        })
        view.player = created
        created.setMediaItem(MediaItem.fromUri(urls[index]))
        created.seekTo(position)
        created.setPlaybackSpeed(speed)
        created.volume = if (muted) 0f else 1f
        created.playWhenReady = true
        created.prepare()
        player = created
        view.showController()
    }

    override fun onStop() {
        super.onStop()
        player?.let {
            position = it.currentPosition
            it.release()
            view.player = null
        }
        player = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("index", index)
        outState.putLong("position", player?.currentPosition ?: position)
    }
}
