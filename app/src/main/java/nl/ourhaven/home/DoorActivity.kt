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
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val REOLINK = "com.mcu.reolink"

private class Heading(val title: String, val count: String)

/** De voordeur: live kijken via Reolink en de opnames, per dag. */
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

    /** Gekozen dag (jjjjMMdd); null = altijd de nieuwste. */
    private var chosen: String? = null
    private var calendarOpen = false

    private lateinit var subtitle: TextView
    private lateinit var dayScroll: HorizontalScrollView
    private lateinit var dayButtons: LinearLayout
    private lateinit var calendarBox: LinearLayout

    /** Een regel in de lijst: melding, grote opname, kopje of rij opnames. */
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

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) verbergBovenbalk()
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

    private fun columns() = if (resources.configuration.screenWidthDp >= 600) 6 else 3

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
            setPadding(dp(18), dp(24), dp(18), 0)
        }

        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(label("Voordeur", 30f, textColor, bold))
        subtitle = label("", 13f, muted, regular)
        titles.addView(subtitle)
        top.addView(titles, LinearLayout.LayoutParams(0, WRAP, 1f))
        val live = label("\u25CF Live", 14f, onOrange, bold).apply {
            gravity = Gravity.CENTER
            setPadding(dp(20), 0, dp(20), 0)
            background = pressable(orange, 22)
            isClickable = true
            isFocusable = true
            contentDescription = "Live kijken in de Reolink-app"
            setOnClickListener { openReolink() }
        }
        top.addView(live, LinearLayout.LayoutParams(WRAP, dp(44)))
        root.addView(top)

        // Dagknoppen en kalender schuiven mee met de lijst.
        dayButtons = LinearLayout(this)
        dayScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(dayButtons)
        }
        calendarBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(dayScroll, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
            addView(calendarBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })
        }

        list = ListView(this).apply {
            divider = null
            selector = rounded(0, 0)
            clipToPadding = false
            setPadding(0, 0, 0, dp(16))
            isVerticalScrollBarEnabled = false
        }
        list.addHeaderView(header, null, false)
        list.adapter = adapter
        root.addView(list, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.vrijVanCamera()
        setContentView(root)
        refresh()
    }

    private fun key(time: Date) = SimpleDateFormat("yyyyMMdd", Locale.US).format(time)

    private fun selected(): Day? = days.firstOrNull { key(it.recordings[0].time) == chosen } ?: days.firstOrNull()

    private fun choose(day: Day) {
        chosen = if (day === days.firstOrNull()) null else key(day.recordings[0].time)
        calendarOpen = false
        refresh()
        list.setSelection(0)
    }

    private fun ago(time: Date): String {
        val minutes = (System.currentTimeMillis() - time.time) / 60_000
        return when {
            minutes < 1 -> "zojuist"
            minutes == 1L -> "1 minuut geleden"
            minutes < 60 -> "$minutes minuten geleden"
            minutes < 24 * 60 -> "${minutes / 60} uur geleden"
            minutes < 48 * 60 -> "1 dag geleden"
            else -> "${minutes / (24 * 60)} dagen geleden"
        }
    }

    private fun refresh() {
        val day = selected()
        val newest = days.firstOrNull()?.recordings?.firstOrNull()
        subtitle.text = if (newest == null) "" else "Laatste beweging: ${ago(newest.time)}"
        showDayButtons(day)
        showCalendar(day)

        val result = mutableListOf<Any>()
        if (message.isNotEmpty()) result.add(message)
        if (day != null) {
            val count = day.recordings.size
            result.add(day.recordings[0])
            result.add(Heading(day.title, if (count == 1) "1 opname" else "$count opnames"))
            result.addAll(day.recordings.drop(1).chunked(columns()))
        }
        rows = result
        adapter.notifyDataSetChanged()
    }

    private fun showDayButtons(day: Day?) {
        dayButtons.removeAllViews()
        dayScroll.visibility = if (days.isEmpty()) View.GONE else View.VISIBLE
        if (days.isEmpty()) return

        val calendar = ImageView(this).apply {
            setImageResource(R.drawable.ic_calendar)
            setPadding(dp(14), dp(19), dp(14), dp(19))
            imageTintList = ColorStateList.valueOf(if (calendarOpen) onOrange else textColor)
            background = pressable(if (calendarOpen) orange else surface, 18)
            isClickable = true
            isFocusable = true
            contentDescription = "Kalender"
            setOnClickListener {
                calendarOpen = !calendarOpen
                refresh()
            }
        }
        dayButtons.addView(calendar, LinearLayout.LayoutParams(dp(52), dp(62)))

        for (d in days) {
            val time = d.recordings[0].time
            val name = when (d.title) {
                "Vandaag" -> "Vandaag"
                "Gisteren" -> "Gist."
                else -> SimpleDateFormat("EE d", Locale("nl", "NL")).format(time).replace(".", "")
            }
            val on = d === day
            val button = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                minimumWidth = dp(74)
                setPadding(dp(10), 0, dp(10), 0)
                background = pressable(if (on) orange else surface, 18)
                isClickable = true
                isFocusable = true
                contentDescription = "${d.title}, ${d.recordings.size} opnames"
                setOnClickListener { choose(d) }
            }
            button.addView(label(name, 13f, if (on) onOrange else textColor, bold).apply { gravity = Gravity.CENTER })
            button.addView(label("${d.recordings.size}", 11f, if (on) onOrange else muted, regular).apply { gravity = Gravity.CENTER })
            dayButtons.addView(button, LinearLayout.LayoutParams(WRAP, dp(62)).apply { leftMargin = dp(8) })
        }
    }

    // Alle dagen tot en met vandaag (minstens twee weken); dagen zonder opnames zijn grijs.
    private fun showCalendar(day: Day?) {
        calendarBox.removeAllViews()
        calendarBox.visibility = if (calendarOpen && days.isNotEmpty()) View.VISIBLE else View.GONE
        if (!calendarOpen || days.isEmpty()) return

        val today = key(Date())
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 12)
            add(Calendar.DAY_OF_MONTH, -13)
        }
        val oldest = key(days.last().recordings[0].time)
        while (key(start.time) > oldest) start.add(Calendar.DAY_OF_MONTH, -1)

        val dates = mutableListOf<Date>()
        while (key(start.time) <= today) {
            dates.add(start.time)
            start.add(Calendar.DAY_OF_MONTH, 1)
        }

        fun row(views: List<View>, height: Int) {
            val line = LinearLayout(this)
            for (i in 0 until 7) {
                val view = views.getOrNull(i) ?: View(this)
                line.addView(view, LinearLayout.LayoutParams(0, height, 1f).apply { if (i > 0) leftMargin = dp(6) })
            }
            calendarBox.addView(line, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(6) })
        }

        val weekday = SimpleDateFormat("EE", Locale("nl", "NL"))
        row(dates.take(7).map {
            label(weekday.format(it).replace(".", ""), 11f, muted, regular).apply { gravity = Gravity.CENTER }
        }, dp(18))

        val number = SimpleDateFormat("d", Locale.US)
        for (week in dates.chunked(7)) {
            row(week.map { date ->
                val found = days.firstOrNull { key(it.recordings[0].time) == key(date) }
                val on = found != null && found === day
                val color = when {
                    on -> onOrange
                    found != null -> textColor
                    else -> 0x668FB0B6
                }
                label(number.format(date), 14f, color, semibold).apply {
                    gravity = Gravity.CENTER
                    background = pressable(if (on) orange else if (found != null) surface else page, 14)
                    if (found != null) {
                        isClickable = true
                        isFocusable = true
                        contentDescription = "${found.title}, ${found.recordings.size} opnames"
                        setOnClickListener { choose(found) }
                    }
                }
            }, dp(42))
        }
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
            return when (val row = rows[position]) {
                is String -> label(row, 14f, muted, semibold).apply {
                    setPadding(0, dp(16), 0, dp(10))
                    layoutParams = AbsListView.LayoutParams(MATCH, WRAP)
                    setOnClickListener {
                        message = "Opnames ophalen..."
                        refresh()
                        load()
                    }
                }
                is Recording -> LinearLayout(this@DoorActivity).apply {
                    setPadding(0, dp(12), 0, 0)
                    addView(tile(row, true), LinearLayout.LayoutParams(MATCH, dp(230)))
                }
                is Heading -> LinearLayout(this@DoorActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(16), 0, dp(10))
                    addView(label(row.title, 14f, textColor, semibold), LinearLayout.LayoutParams(0, WRAP, 1f))
                    addView(label(row.count, 12f, muted, regular))
                }
                else -> {
                    val recordings = (row as List<*>).filterIsInstance<Recording>()
                    val line = LinearLayout(this@DoorActivity).apply { setPadding(0, 0, 0, dp(6)) }
                    for (i in 0 until columns()) {
                        val view = if (i < recordings.size) tile(recordings[i], false) else View(this@DoorActivity)
                        val height = if (i < recordings.size) dp(88) else 1
                        line.addView(view, LinearLayout.LayoutParams(0, height, 1f).apply { if (i > 0) leftMargin = dp(6) })
                    }
                    line
                }
            }
        }
    }

    /** Plaatje met de tijd erop; de grote heeft ook een afspeelknop. */
    private fun tile(recording: Recording, large: Boolean): View {
        val time = SimpleDateFormat(if (large) "HH:mm:ss" else "HH:mm", Locale.US).format(recording.time)
        val radius = if (large) 24 else 12
        val frame = FrameLayout(this).apply {
            background = rounded(0xFF2F4048.toInt(), radius)
            foreground = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, rounded(-1, radius))
            clipToOutline = true
            isClickable = true
            isFocusable = true
            contentDescription = "Opname van $time afspelen"
            setOnClickListener { play(recording) }
        }
        val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        frame.addView(image, FrameLayout.LayoutParams(MATCH, MATCH))
        if (large) {
            val play = ImageView(this).apply {
                setImageResource(R.drawable.ic_play)
                setPadding(dp(15), dp(15), dp(15), dp(15))
                background = rounded(0x8C000000.toInt(), 26)
            }
            frame.addView(play, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER))
        }
        val stamp = label(time, if (large) 14f else 12f, -1, semibold).apply {
            setPadding(dp(8), dp(2), dp(8), dp(2))
            background = rounded(0x99000000.toInt(), 10)
        }
        frame.addView(
            stamp,
            FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START)
                .apply { setMargins(dp(6), 0, 0, dp(6)) }
        )
        recording.picture?.let { showPicture(image, it, dp(if (large) 360 else 120)) }
        return frame
    }

    private fun showPicture(image: ImageView, address: String, width: Int) {
        val name = "$width $address"
        val known = pictures.get(name)
        if (known != null) {
            image.setImageBitmap(known)
            return
        }
        workers.execute {
            val bitmap = try {
                Recordings.picture(address, width)
            } catch (e: Exception) {
                null
            } ?: return@execute
            pictures.put(name, bitmap)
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
