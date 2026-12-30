package nl.ourhaven.home

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

private class Tab(val title: String, val subtitle: String, val icon: Int, val accent: Int, val onAccent: Int)

class MainActivity : Activity() {

    private val tabs = listOf(
        Tab("Huis", "Alles in en om het huis", R.drawable.ic_house, 0xFFFFB86B.toInt(), 0xFF2E1700.toInt()),
        Tab("Server", "Alles van je thuisserver", R.drawable.ic_server, 0xFF2DD4BF.toInt(), 0xFF032B27.toInt()),
        Tab("Bestanden", "Foto's, notities en recepten", R.drawable.ic_folder, 0xFF8AB4FF.toInt(), 0xFF07183A.toInt())
    )

    private val page = 0xFF08161C.toInt()
    private val surface = 0xFF112933.toInt()
    private val selected = 0xFF1D4650.toInt()
    private val textColor = 0xFFEAF6F6.toInt()
    private val muted = 0xFF8FB0B6.toInt()

    private lateinit var tiles: MutableList<Tile>
    private var current = 0

    private val regular: Typeface by lazy { resources.getFont(R.font.sora_regular) }
    private val semibold: Typeface by lazy { resources.getFont(R.font.sora_semibold) }
    private val bold: Typeface by lazy { resources.getFont(R.font.sora_bold) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tiles = TileStore.load(this)
        current = savedInstanceState?.getInt("tab") ?: 0
        render()
        Updater.checkOnStart(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", current)
    }

    // Open- en dichtvouwen: het scherm opnieuw opbouwen met het juiste aantal kolommen.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        render()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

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
        val tab = tabs[current]
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(page)
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(32), dp(20), dp(16))
        }
        content.addView(label(tab.title, 40f, textColor, bold))
        content.addView(
            label(tab.subtitle, 14f, muted, regular),
            LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(18) }
        )
        addTiles(content, tab)

        val add = label("+  Tegel toevoegen", 14f, muted, semibold).apply {
            gravity = Gravity.CENTER
            background = pressable(page, 28)
            setOnClickListener { chooseKind() }
        }
        content.addView(add, LinearLayout.LayoutParams(MATCH, dp(56)))

        val version = label("Versie ${Updater.installedBuild(this)}  ·  Zoek naar update", 12f, muted, regular).apply {
            gravity = Gravity.CENTER
            setOnClickListener { Updater.check(this@MainActivity) }
        }
        content.addView(version, LinearLayout.LayoutParams(MATCH, dp(48)))

        val scroll = ScrollView(this).apply { addView(content) }
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(
            navigation(),
            LinearLayout.LayoutParams(MATCH, dp(76)).apply { setMargins(dp(20), 0, dp(20), dp(16)) }
        )
        setContentView(root)
    }

    private fun addTiles(content: LinearLayout, tab: Tab) {
        val own = tiles.filter { it.tab == current }
        if (own.isEmpty()) return

        // De eerste tegel is groot en gekleurd.
        content.addView(
            tileView(own[0], 190, tab.accent, tab.onAccent, 52, 24f, false),
            LinearLayout.LayoutParams(MATCH, dp(190)).apply { bottomMargin = dp(14) }
        )

        val columns = if (resources.configuration.screenWidthDp >= 600) 4 else 2
        for (group in own.drop(1).chunked(columns)) {
            // Blijft er op een smal scherm één tegel over, dan wordt het een lage, brede balk.
            if (group.size == 1 && columns == 2) {
                content.addView(
                    tileView(group[0], 84, surface, textColor, 34, 16f, true),
                    LinearLayout.LayoutParams(MATCH, dp(84)).apply { bottomMargin = dp(14) }
                )
                continue
            }
            val row = LinearLayout(this)
            for (i in 0 until columns) {
                val view = if (i < group.size) tileView(group[i], 150, surface, textColor, 42, 16f, false) else View(this)
                row.addView(view, LinearLayout.LayoutParams(0, dp(150), 1f).apply { if (i > 0) leftMargin = dp(14) })
            }
            content.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(14) })
        }
    }

    private fun tileView(
        tile: Tile, height: Int, color: Int, foreground: Int, iconSize: Int, nameSize: Float, wide: Boolean
    ): View {
        val box = LinearLayout(this).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = if (wide) Gravity.CENTER_VERTICAL else Gravity.NO_GRAVITY
            val pad = if (height >= 190) dp(24) else dp(20)
            setPadding(pad, if (wide) 0 else pad, pad, if (wide) 0 else pad)
            background = pressable(color, if (height >= 190) 32 else 30)
            isClickable = true
            isFocusable = true
            setOnClickListener { open(tile) }
            setOnLongClickListener { tileMenu(tile); true }
        }
        val icon = ImageView(this).apply {
            val (drawable, tinted) = iconFor(tile)
            setImageDrawable(drawable)
            if (tinted) imageTintList = ColorStateList.valueOf(foreground)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        box.addView(icon, LinearLayout.LayoutParams(dp(iconSize), dp(iconSize)))

        val name = label(tile.name, nameSize, foreground, if (nameSize > 20f) bold else semibold).apply { maxLines = 2 }
        if (wide) {
            box.addView(name, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(16) })
        } else {
            box.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
            box.addView(name)
        }
        return box
    }

    /** Geeft het plaatje van een tegel, en of het meegekleurd moet worden (lijntekening). */
    private fun iconFor(tile: Tile): Pair<Drawable?, Boolean> {
        if (tile.logo == "door") return Pair(getDrawable(R.drawable.ic_door), true)
        val logo = when (tile.logo) {
            "immich" -> R.drawable.logo_immich
            "opencloud" -> R.drawable.logo_opencloud
            "trilium" -> R.drawable.logo_trilium
            "tandoor" -> R.drawable.logo_tandoor
            "proxmox" -> R.drawable.logo_proxmox
            "cosmos" -> R.drawable.logo_cosmos
            "uptime_kuma" -> R.drawable.logo_uptime_kuma
            else -> 0
        }
        if (logo != 0) return Pair(getDrawable(logo), false)
        if (tile.pkg.isNotEmpty()) {
            try {
                return Pair(packageManager.getApplicationIcon(tile.pkg), false)
            } catch (e: Exception) {
                // App staat niet op de telefoon: hieronder het algemene plaatje.
            }
        }
        return Pair(getDrawable(R.drawable.ic_link), true)
    }

    private fun navigation(): View {
        val bar = LinearLayout(this).apply {
            background = rounded(surface, 38)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        tabs.forEachIndexed { index, tab ->
            val active = index == current
            val color = if (active) Color.WHITE else muted
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = pressable(if (active) selected else surface, 30)
                isClickable = true
                isFocusable = true
                isSelected = active
                setOnClickListener {
                    current = index
                    render()
                }
            }
            val icon = ImageView(this).apply {
                setImageResource(tab.icon)
                imageTintList = ColorStateList.valueOf(color)
            }
            item.addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)))
            item.addView(label(tab.title, 12f, color, regular), LinearLayout.LayoutParams(WRAP, WRAP))
            bar.addView(item, LinearLayout.LayoutParams(0, MATCH, 1f).apply { if (index > 0) leftMargin = dp(4) })
        }
        return bar
    }

    private fun open(tile: Tile) {
        // De voordeur heeft een eigen scherm met live kijken en de opnames.
        if (tile.logo == "door") {
            startActivity(Intent(this, DoorActivity::class.java).putExtra("url", tile.url))
            return
        }
        if (tile.pkg.isNotEmpty()) {
            val launch = packageManager.getLaunchIntentForPackage(tile.pkg)
            if (launch != null) {
                startActivity(launch)
                return
            }
        }
        if (tile.url.isNotEmpty()) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(tile.url)))
            } catch (e: Exception) {
                toast("Kan deze pagina niet openen")
            }
            return
        }
        toast("${tile.name} staat niet op deze telefoon. Houd de tegel vast om hem aan te passen.")
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun change() {
        TileStore.save(this, tiles)
        render()
    }

    /** Lang indrukken: aanpassen, verplaatsen of verwijderen. */
    private fun tileMenu(tile: Tile) {
        val options = arrayOf(
            "Naam of adres aanpassen", "Eerder zetten", "Later zetten",
            "Groot maken (vooraan)", "Naar ander tabblad", "Verwijderen"
        )
        AlertDialog.Builder(this)
            .setTitle(tile.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> edit(tile)
                    1 -> move(tile, -1)
                    2 -> move(tile, 1)
                    3 -> {
                        tiles.remove(tile)
                        tiles.add(0, tile)
                        change()
                    }
                    4 -> chooseTab(tile)
                    5 -> confirmDelete(tile)
                }
            }
            .show()
    }

    private fun move(tile: Tile, step: Int) {
        val own = tiles.filter { it.tab == tile.tab }
        val other = own.getOrNull(own.indexOf(tile) + step) ?: return
        val a = tiles.indexOf(tile)
        val b = tiles.indexOf(other)
        tiles[a] = other
        tiles[b] = tile
        change()
    }

    private fun chooseTab(tile: Tile) {
        AlertDialog.Builder(this)
            .setTitle("Naar welk tabblad?")
            .setItems(tabs.map { it.title }.toTypedArray()) { _, which ->
                tiles.remove(tile)
                tile.tab = which
                tiles.add(tile)
                current = which
                change()
            }
            .show()
    }

    private fun confirmDelete(tile: Tile) {
        AlertDialog.Builder(this)
            .setTitle("${tile.name} verwijderen?")
            .setMessage("Alleen de tegel gaat weg, de app zelf blijft staan.")
            .setPositiveButton("Verwijderen") { _, _ ->
                tiles.remove(tile)
                change()
            }
            .setNegativeButton("Annuleren", null)
            .show()
    }

    private fun chooseKind() {
        AlertDialog.Builder(this)
            .setTitle("Wat moet de tegel openen?")
            .setItems(arrayOf("Een app op je telefoon", "Een webpagina")) { _, which ->
                if (which == 0) chooseApp() else edit(Tile(name = "", tab = current))
            }
            .show()
    }

    private fun chooseApp() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .map { Pair(it.loadLabel(packageManager).toString(), it.activityInfo.packageName) }
            .distinctBy { it.second }
            .sortedBy { it.first.lowercase() }
        AlertDialog.Builder(this)
            .setTitle("Kies een app")
            .setItems(apps.map { it.first }.toTypedArray()) { _, which ->
                tiles.add(Tile(name = apps[which].first, tab = current, pkg = apps[which].second))
                change()
            }
            .show()
    }

    private fun edit(tile: Tile) {
        val name = EditText(this).apply {
            hint = "Naam"
            setText(tile.name)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val url = EditText(this).apply {
            hint = if (tile.pkg.isEmpty()) "Adres (https://...)" else "Adres als de app er niet is (mag leeg)"
            setText(tile.url)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(name)
            addView(url)
        }
        val frame = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(fields)
        }
        val isNew = tiles.none { it.id == tile.id }
        AlertDialog.Builder(this)
            .setTitle(if (isNew) "Nieuwe tegel" else "Tegel aanpassen")
            .setView(frame)
            .setPositiveButton("Opslaan") { _, _ ->
                var address = url.text.toString().trim()
                if (address.isNotEmpty() && !address.contains("://")) address = "https://$address"
                val title = name.text.toString().trim()
                if (title.isEmpty() || (address.isEmpty() && tile.pkg.isEmpty())) {
                    toast("Niet opgeslagen: vul een naam en een adres in")
                } else {
                    tile.name = title
                    tile.url = address
                    if (isNew) tiles.add(tile)
                    change()
                }
            }
            .setNegativeButton("Annuleren", null)
            .show()
    }
}
