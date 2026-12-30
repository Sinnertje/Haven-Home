package nl.ourhaven.home

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executors

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val REOLINK = "com.mcu.reolink"

/** De voordeur: live kijken via Reolink en daaronder de opnames. */
class DoorActivity : Activity() {

    private val page = 0xFF08161C.toInt()
    private val surface = 0xFF112933.toInt()
    private val orange = 0xFFFFB86B.toInt()
    private val onOrange = 0xFF2E1700.toInt()
    private val textColor = 0xFFEAF6F6.toInt()
    private val muted = 0xFF8FB0B6.toInt()

    private var address = ""
    private var days: List<Day> = emptyList()
    private var message = "Opnames ophalen..."
    private var loading = false

    /** Een regel in de lijst: een dagnaam of een rij opnames. */
    private var rows: List<Any> = emptyList()
    private lateinit var list: ListView

    private val workers = Executors.newFixedThreadPool(3)
    private val pictures = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private val semibold: Typeface by lazy { resources.getFont(R.font.sora_semibold) }
    private val bold: Typeface by lazy { resources.getFont(R.font.sora_bold) }
    private val regular: Typeface by lazy { resources.getFont(R.font.sora_regular) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        address = intent.getStringExtra("url").orEmpty()
        render()
    }

    // Elke keer dat het scherm weer in beeld komt: opnieuw ophalen.
    override fun onResume() {
        super.onResume()
        load()
    }

    override fun onDestroy() {
        workers.shutdownNow()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        render()
    }

    private fun load() {
        if (loading) return
        loading = true
        workers.execute {
            val result = try {
                Result.success(Recordings.load(address))
            } catch (e: Exception) {
                Result.failure(e)
            }
            runOnUiThread {
                loading = false
                if (isDestroyed) return@runOnUiThread
                result.onSuccess {
                    days = it
                    message = if (it.isEmpty()) "Nog geen opnames" else ""
                }.onFailure {
                    days = emptyList()
                    message = "Geen verbinding met de opnames.\nBen je niet thuis? Zet dan de VPN aan en tik hier."
                }
                refresh()
            }
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun columns() = if (resources.configuration.screenWidthDp >= 600) 4 else 2

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun pressable(color: Int, radius: Int) =
        RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), rounded(color, radius), null)

    private fun label(text: String, size: Float, color: Int, face: Typeface) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        typeface = face
    }

    private fun render() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(page)
            setPadding(dp(20), dp(24), dp(20), 0)
        }
        root.addView(label("Voordeur", 34f, textColor, bold))

        val live = label("Live kijken (Reolink)", 17f, onOrange, bold).apply {
            gravity = Gravity.CENTER
            background = pressable(orange, 28)
            isClickable = true
            isFocusable = true
            setOnClickListener { openReolink() }
        }
        root.addView(live, LinearLayout.LayoutParams(MATCH, dp(72)).apply { topMargin = dp(14); bottomMargin = dp(8) })

        list = ListView(this).apply {
            divider = null
            selector = rounded(0, 0)
            clipToPadding = false
            setPadding(0, 0, 0, dp(16))
            isVerticalScrollBarEnabled = false
        }
        list.adapter = adapter
        root.addView(list, LinearLayout.LayoutParams(MATCH, 0, 1f))
        setContentView(root)
        refresh()
    }

    private fun refresh() {
        val columns = columns()
        val result = mutableListOf<Any>()
        if (message.isNotEmpty()) result.add(message)
        for (day in days) {
            result.add(day.title)
            result.addAll(day.recordings.chunked(columns))
        }
        rows = result
        adapter.notifyDataSetChanged()
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 1
        override fun getItemViewType(position: Int) = IGNORE_ITEM_VIEW_TYPE
        override fun areAllItemsEnabled() = false
        override fun isEnabled(position: Int) = false

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = rows[position]
            if (row is String) {
                return label(row, 14f, muted, semibold).apply {
                    setPadding(0, dp(12), 0, dp(10))
                    layoutParams = AbsListView.LayoutParams(MATCH, WRAP)
                    if (row == message) setOnClickListener {
                        message = "Opnames ophalen..."
                        refresh()
                        load()
                    }
                }
            }
            val recordings = (row as List<*>).filterIsInstance<Recording>()
            val line = LinearLayout(this@DoorActivity).apply { setPadding(0, 0, 0, dp(12)) }
            for (i in 0 until columns()) {
                val view = if (i < recordings.size) card(recordings[i]) else View(this@DoorActivity)
                val height = if (i < recordings.size) WRAP else 1
                line.addView(view, LinearLayout.LayoutParams(0, height, 1f).apply { if (i > 0) leftMargin = dp(12) })
            }
            return line
        }
    }

    private fun card(recording: Recording): View {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(recording.time)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pressable(surface, 22)
            setPadding(dp(8), dp(8), dp(8), dp(12))
            isClickable = true
            isFocusable = true
            contentDescription = "Opname van $time afspelen"
            setOnClickListener {
                play(recording)
            }
        }
        val frame = FrameLayout(this).apply {
            background = rounded(0xFF2F4048.toInt(), 16)
            clipToOutline = true
        }
        val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        frame.addView(image, FrameLayout.LayoutParams(MATCH, MATCH))
        val play = ImageView(this).apply {
            setImageResource(R.drawable.ic_play)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = rounded(0x8C000000.toInt(), 20)
        }
        frame.addView(play, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER))
        box.addView(frame, LinearLayout.LayoutParams(MATCH, dp(96)))
        box.addView(
            label(time, 15f, textColor, semibold).apply { setPadding(dp(6), dp(8), dp(6), 0) }
        )
        recording.picture?.let { showPicture(image, it) }
        return box
    }

    private fun showPicture(image: ImageView, address: String) {
        val known = pictures.get(address)
        if (known != null) {
            image.setImageBitmap(known)
            return
        }
        workers.execute {
            val bitmap = try {
                Recordings.picture(address, dp(180))
            } catch (e: Exception) {
                null
            } ?: return@execute
            pictures.put(address, bitmap)
            runOnUiThread { image.setImageBitmap(bitmap) }
        }
    }

    // De speler krijgt de hele lijst mee, zodat je daar kunt bladeren.
    private fun play(recording: Recording) {
        val all = days.flatMap { it.recordings }
        startActivity(
            Intent(this, PlayerActivity::class.java)
                .putStringArrayListExtra("urls", ArrayList(all.map { it.video }))
                .putExtra("times", all.map { it.time.time }.toLongArray())
                .putExtra("index", all.indexOf(recording))
        )
    }

    private fun openReolink() {
        val launch = packageManager.getLaunchIntentForPackage(REOLINK)
        if (launch != null) startActivity(launch)
        else Toast.makeText(this, "De Reolink-app staat niet op deze telefoon", Toast.LENGTH_LONG).show()
    }
}
