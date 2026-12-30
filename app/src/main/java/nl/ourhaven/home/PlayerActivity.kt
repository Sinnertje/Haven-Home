@file:Suppress("UnsafeOptInUsageError")

package nl.ourhaven.home

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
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
    private lateinit var controls: View
    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var older: ImageView
    private lateinit var newer: ImageView
    private lateinit var playButton: ImageView
    private lateinit var timeline: SeekBar
    private lateinit var elapsed: TextView
    private lateinit var total: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var seeking = false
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
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        val full = ViewGroup.LayoutParams.MATCH_PARENT
        root.addView(view, FrameLayout.LayoutParams(full, full))
        controls = buildControls()
        root.addView(controls, FrameLayout.LayoutParams(full, full))
        controls.vrijVanCamera()
        setContentView(root)

        addGestures()
        updateTitle()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) verbergBovenbalk()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private val regular: Typeface by lazy { resources.getFont(R.font.sora_regular) }
    private val semibold: Typeface by lazy { resources.getFont(R.font.sora_semibold) }

    private fun text(value: String, size: Float, color: Int, face: Typeface) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        typeface = face
        maxLines = 1
    }

    private fun circle(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    /** Ronde knop met alleen een pictogram. */
    private fun iconButton(icon: Int, label: String, pad: Int, back: Int, action: () -> Unit) =
        ImageView(this).apply {
            setImageResource(icon)
            setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
            background = RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), circle(back), circle(Color.WHITE))
            contentDescription = label
            isClickable = true
            isFocusable = true
            setOnClickListener {
                action()
                show()
            }
        }

    /** Terug- of vooruitspoelen: een draaipijl met het aantal seconden erin. */
    private fun skipButton(icon: Int, seconds: Int, label: String) = FrameLayout(this).apply {
        background = RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), null, circle(Color.WHITE))
        contentDescription = label
        isClickable = true
        isFocusable = true
        addView(
            ImageView(this@PlayerActivity).apply { setImageResource(icon) },
            FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER)
        )
        addView(
            text(abs(seconds).toString(), 10f, Color.WHITE, semibold),
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
                .apply { topMargin = dp(4) }
        )
        setOnClickListener {
            player?.let { p ->
                val end = if (p.duration > 0) p.duration else Long.MAX_VALUE
                p.seekTo((p.currentPosition + seconds * 1000L).coerceIn(0L, end))
            }
            show()
        }
    }

    /** Knop onderin: klein pictogram met een woord eronder. */
    private fun tool(icon: Int, label: String, action: (ImageView, TextView) -> Unit): View {
        val image = ImageView(this).apply { setImageResource(icon) }
        val caption = text(label, 11f, 0xFFD5E6E8.toInt(), regular)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), null, circle(Color.WHITE))
            isClickable = true
            isFocusable = true
            addView(image, LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(
                caption,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(4) }
            )
            setOnClickListener {
                action(image, caption)
                show()
            }
        }
    }

    private fun shade(fromTop: Boolean) = GradientDrawable(
        if (fromTop) GradientDrawable.Orientation.TOP_BOTTOM else GradientDrawable.Orientation.BOTTOM_TOP,
        intArrayOf(0xCC000000.toInt(), 0x00000000)
    )

    private fun speedText() =
        (if (speed % 1f == 0f) speed.toInt().toString() else speed.toString().replace('.', ',')) + "×"

    private fun buildControls(): View {
        val full = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val layer = FrameLayout(this)

        // Bovenin: terug, datum en tijd.
        title = text("", 16f, Color.WHITE, semibold)
        subtitle = text("", 12f, 0xFFB7CDD1.toInt(), regular)
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(subtitle)
        }
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = shade(true)
            setPadding(dp(8), dp(8), dp(16), dp(28))
            addView(iconButton(R.drawable.ic_back, "Terug", 12, 0) { finish() }, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(texts, LinearLayout.LayoutParams(0, wrap, 1f).apply { leftMargin = dp(8) })
        }
        layer.addView(top, FrameLayout.LayoutParams(full, wrap, Gravity.TOP))

        // Midden: ouder, 5 terug, pauze, 15 vooruit, nieuwer.
        older = iconButton(R.drawable.ic_older, "Oudere opname", 10, 0x66000000) { step(1) }
        newer = iconButton(R.drawable.ic_newer, "Nieuwere opname", 10, 0x66000000) { step(-1) }
        playButton = iconButton(R.drawable.ic_pause, "Pauze of afspelen", 18, 0x99000000.toInt()) { togglePlay() }
        val middle = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            fun add(item: View, size: Int) =
                addView(item, LinearLayout.LayoutParams(dp(size), dp(size)).apply { setMargins(dp(8), 0, dp(8), 0) })
            add(older, 40)
            add(skipButton(R.drawable.ic_replay, -5, "5 seconden terug"), 48)
            add(playButton, 68)
            add(skipButton(R.drawable.ic_forward, 15, "15 seconden vooruit"), 48)
            add(newer, 40)
        }
        layer.addView(middle, FrameLayout.LayoutParams(full, wrap, Gravity.CENTER))

        // Onderin: de gereedschappen en daaronder de tijdbalk.
        val tools = LinearLayout(this).apply {
            val buttons = listOf(
                tool(R.drawable.ic_speed, speedText()) { _, caption ->
                    speed = speeds[(speeds.indexOfFirst { it == speed } + 1) % speeds.size]
                    player?.setPlaybackSpeed(speed)
                    caption.text = speedText()
                },
                tool(R.drawable.ic_sound_on, "Geluid") { image, _ ->
                    muted = !muted
                    player?.volume = if (muted) 0f else 1f
                    image.setImageResource(if (muted) R.drawable.ic_sound_off else R.drawable.ic_sound_on)
                },
                tool(R.drawable.ic_camera, "Foto") { _, _ -> takePhoto() },
                tool(R.drawable.ic_save, "Opslaan") { _, _ -> saveVideo() },
                tool(R.drawable.ic_share, "Delen") { _, _ -> shareVideo() },
                tool(R.drawable.ic_rotate, "Draaien") { _, _ -> turn() }
            )
            for (button in buttons) addView(button, LinearLayout.LayoutParams(0, dp(56), 1f))
        }

        elapsed = text("00:00", 12f, Color.WHITE, regular)
        total = text("00:00", 12f, 0xFFB7CDD1.toInt(), regular)
        timeline = SeekBar(this).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(0xFF2DD4BF.toInt())
            thumbTintList = ColorStateList.valueOf(0xFF2DD4BF.toInt())
            progressBackgroundTintList = ColorStateList.valueOf(0x66FFFFFF)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    val length = player?.duration ?: 0L
                    if (fromUser && length > 0) player?.seekTo(length * progress / 1000)
                }

                override fun onStartTrackingTouch(bar: SeekBar) {
                    seeking = true
                }

                override fun onStopTrackingTouch(bar: SeekBar) {
                    seeking = false
                    show()
                }
            })
        }
        val timeRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(elapsed)
            addView(timeline, LinearLayout.LayoutParams(0, dp(40), 1f))
            addView(total)
        }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shade(false)
            setPadding(dp(16), dp(32), dp(16), dp(12))
            addView(tools)
            addView(timeRow)
        }
        layer.addView(bottom, FrameLayout.LayoutParams(full, wrap, Gravity.BOTTOM))
        return layer
    }

    private fun clock(millis: Long): String {
        val seconds = (millis / 1000).coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60)
    }

    // Vier keer per seconde de tijdbalk en de pauzeknop bijwerken.
    private val tick = object : Runnable {
        override fun run() {
            player?.let {
                val length = it.duration.coerceAtLeast(0L)
                elapsed.text = clock(it.currentPosition)
                total.text = clock(length)
                if (!seeking && length > 0) timeline.progress = (it.currentPosition * 1000 / length).toInt()
                val playing = it.playWhenReady && it.playbackState != Player.STATE_ENDED
                playButton.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            }
            handler.postDelayed(this, 250)
        }
    }

    private val hide = Runnable {
        // Tijdens pauze of spoelen blijven de knoppen staan.
        if (player?.isPlaying == true && !seeking) controls.visibility = View.GONE
    }

    private fun show() {
        controls.visibility = View.VISIBLE
        handler.removeCallbacks(hide)
        handler.postDelayed(hide, 4000)
    }

    private fun togglePlay() {
        val p = player ?: return
        if (p.playbackState == Player.STATE_ENDED) {
            p.seekTo(0L)
            p.play()
        } else if (p.playWhenReady) p.pause() else p.play()
    }

    private fun updateTitle() {
        val dutch = Locale("nl", "NL")
        title.text = SimpleDateFormat("EEEE d MMMM", dutch).format(Date(times[index]))
            .replaceFirstChar { it.uppercase() }
        subtitle.text = SimpleDateFormat("HH:mm:ss", dutch).format(Date(times[index]))
        older.alpha = if (index < urls.size - 1) 1f else 0.3f
        newer.alpha = if (index > 0) 1f else 0.3f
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
                if (controls.visibility == View.VISIBLE) controls.visibility = View.GONE else show()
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
        show()
        handler.post(tick)
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(hide)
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
