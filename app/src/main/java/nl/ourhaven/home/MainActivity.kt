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
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

class MainActivity : Activity() {

    private val page = 0xFF08161C.toInt()
    private val surface = 0xFF112933.toInt()
    private val selected = 0xFF1D4650.toInt()
    private val textColor = 0xFFEAF6F6.toInt()
    private val muted = 0xFF8FB0B6.toInt()

    private lateinit var tiles: MutableList<Tile>
    private lateinit var tabs: MutableList<Tab>
    /** Nummer (id) van het tabblad dat open staat. */
    private var current = 0

    /** De tekening van het huis; blijft bestaan, zodat lampen aan blijven als je van tabblad wisselt. */
    private val house: WebView by lazy {
        WebView(this).apply {
            settings.javaScriptEnabled = true
            // Grote letters op de telefoon mogen de tekening niet uit elkaar duwen.
            settings.textZoom = 100
            // De kerstknop onthoudt zijn keuze in de opslag van de pagina.
            settings.domStorageEnabled = true
            // Alleen ons eigen bestand uit de app wordt geladen.
            setBackgroundColor(page)
            isVerticalScrollBarEnabled = false
        }
    }

    /** Haalt de echte standen op zolang het huis in beeld is. */
    private val link: House by lazy {
        House(this, house).also {
            house.addJavascriptInterface(it.Bridge(), "App")
            // Pas laden als de tekening met de app kan praten.
            house.loadUrl("file:///android_asset/huis.html")
        }
    }
    private var resumed = false

    override fun onResume() {
        super.onResume()
        resumed = true
        if (current == TabStore.HOUSE) link.start()
    }

    override fun onPause() {
        resumed = false
        link.stop()
        super.onPause()
    }

    private val regular: Typeface by lazy { resources.getFont(R.font.sora_regular) }
    private val semibold: Typeface by lazy { resources.getFont(R.font.sora_semibold) }
    private val bold: Typeface by lazy { resources.getFont(R.font.sora_bold) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tiles = TileStore.load(this)
        tabs = TabStore.load(this)
        link
        current = savedInstanceState?.getInt("tab") ?: tabs[0].id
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

    /** Vaste lettergrootte voor de onderbalk, zodat grote telefoonletters niets afkappen. */
    private fun TextView.fixedSize(size: Float) = setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)

    private fun render() {
        val tab = tabs.firstOrNull { it.id == current } ?: tabs[0]
        current = tab.id
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(page)
        }

        if (tab.id == TabStore.HOUSE) {
            // Alleen het huis: het vult de ruimte boven de onderbalk, dus niets om te swipen.
            (house.parent as? ViewGroup)?.removeView(house)
            if (resumed) link.start()
            root.addView(house, LinearLayout.LayoutParams(MATCH, 0, 1f))
        } else {
            link.stop()
            val content = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(32), dp(20), dp(16))
            }
            val title = label(tab.title, 40f, textColor, bold)
            if (tab.id == 0) {
                // Op Huis rechtsboven het menu met de instellingen van de woning.
                val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
                row.addView(title, LinearLayout.LayoutParams(0, WRAP, 1f))
                val more = label("\u22EE", 26f, textColor, bold).apply {
                    gravity = Gravity.CENTER
                    background = pressable(surface, 24)
                    contentDescription = "Meer"
                    isClickable = true
                    isFocusable = true
                    fixedSize(26f)
                    setOnClickListener { houseMenu(it) }
                }
                row.addView(more, LinearLayout.LayoutParams(dp(48), dp(48)))
                content.addView(row)
            } else {
                content.addView(title)
            }
            val subtitle = label(tab.subtitle, 14f, muted, regular)
            subtitle.visibility = if (tab.subtitle.isEmpty()) View.INVISIBLE else View.VISIBLE
            content.addView(subtitle, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(18) })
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
        }
        root.addView(
            navigation(),
            LinearLayout.LayoutParams(MATCH, dp(76)).apply { setMargins(dp(12), 0, dp(12), dp(16)) }
        )
        setContentView(root)
    }

    private fun houseMenu(anchor: View) {
        // De keuze voor de kerstspullen staat bij de tekening zelf.
        house.evaluateJavascript("kerst") { value ->
            val shown = value != "false"
            PopupMenu(this, anchor).apply {
                menu.add(0, 1, 0, "Kerstspullen tonen").apply {
                    isCheckable = true
                    isChecked = shown
                }
                menu.add(0, 2, 1, "Home Assistant")
                menu.add(0, 3, 2, "Zoek naar update")
                setOnMenuItemClickListener { item ->
                    when (item.itemId) {
                        1 -> house.evaluateJavascript("zetKerst(${!shown})", null)
                        2 -> link.settings()
                        3 -> Updater.check(this@MainActivity)
                    }
                    true
                }
                show()
            }
        }
    }

    private fun addTiles(content: LinearLayout, tab: Tab) {
        val own = tiles.filter { it.tab == current }
        if (own.isEmpty()) return

        // De eerste tegel is groot en gekleurd.
        val accent = TabStore.accent(tab.color)
        content.addView(
            tileView(own[0], 190, accent.color, accent.on, 52, 24f, false),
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
            setPadding(dp(6), dp(5), dp(6), dp(5))
        }
        tabs.forEachIndexed { index, tab ->
            if (tab.id == TabStore.HOUSE) {
                bar.addView(houseButton(tab), LinearLayout.LayoutParams(0, MATCH, 1f).apply { if (index > 0) leftMargin = dp(4) })
                return@forEachIndexed
            }
            val active = tab.id == current
            val color = if (active) Color.WHITE else muted
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = pressable(if (active) selected else surface, 30)
                isClickable = true
                isFocusable = true
                isSelected = active
                setOnClickListener {
                    current = tab.id
                    render()
                }
                setOnLongClickListener { tabMenu(tab); true }
            }
            val icon = ImageView(this).apply {
                setImageResource(TabStore.drawable(tab.icon))
                imageTintList = ColorStateList.valueOf(color)
            }
            item.addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)))
            val name = label(tab.title, 11f, color, regular).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            name.fixedSize(11f)
            item.addView(name, LinearLayout.LayoutParams(WRAP, WRAP))
            bar.addView(item, LinearLayout.LayoutParams(0, MATCH, 1f).apply { if (index > 0) leftMargin = dp(4) })
        }
        return bar
    }

    /** De ronde, iets grotere knop van het huis in de onderbalk. */
    private fun houseButton(tab: Tab): View {
        val active = tab.id == current
        val accent = TabStore.accent(tab.color)
        val color = if (active) accent.on else textColor
        val circle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = RippleDrawable(
                ColorStateList.valueOf(0x33FFFFFF),
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (active) accent.color else selected)
                },
                null
            )
            isClickable = true
            isFocusable = true
            isSelected = active
            setOnClickListener {
                current = tab.id
                render()
            }
            setOnLongClickListener { tabMenu(tab); true }
        }
        val icon = ImageView(this).apply {
            setImageResource(TabStore.drawable(tab.icon))
            imageTintList = ColorStateList.valueOf(color)
        }
        circle.addView(icon, LinearLayout.LayoutParams(dp(26), dp(26)))
        circle.addView(
            label(tab.title, 11f, color, semibold).apply { maxLines = 1; fixedSize(11f) },
            LinearLayout.LayoutParams(WRAP, WRAP)
        )
        return FrameLayout(this).apply {
            addView(circle, FrameLayout.LayoutParams(dp(66), dp(66), Gravity.CENTER))
        }
    }

    private fun changeTabs() {
        TabStore.save(this, tabs)
        render()
    }

    /** Lang indrukken op een tabblad: nieuw, aanpassen, verplaatsen of verwijderen. */
    private fun tabMenu(tab: Tab) {
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        if (tabs.size < TabStore.MAX) actions.add("Nieuw tabblad" to { editTab(null) })
        val house = tab.id == TabStore.HOUSE
        if (!house) actions.add("Naam, pictogram of kleur aanpassen" to { editTab(tab) })
        val index = tabs.indexOf(tab)
        if (index > 0) actions.add("Naar links" to { moveTab(tab, -1) })
        if (index < tabs.size - 1) actions.add("Naar rechts" to { moveTab(tab, 1) })
        // Het huis en het laatste gewone tabblad blijven altijd staan.
        if (!house && tabs.count { it.id != TabStore.HOUSE } > 1) actions.add("Verwijderen" to { deleteTab(tab) })
        AlertDialog.Builder(this)
            .setTitle(tab.title)
            .setItems(actions.map { it.first }.toTypedArray()) { _, which -> actions[which].second() }
            .show()
    }

    private fun moveTab(tab: Tab, step: Int) {
        val index = tabs.indexOf(tab)
        tabs.removeAt(index)
        tabs.add(index + step, tab)
        changeTabs()
    }

    private fun editTab(tab: Tab?) {
        var icon = tab?.icon ?: "star"
        var color = tab?.color ?: (tabs.size % TabStore.accents.size)

        val name = EditText(this).apply {
            hint = "Naam"
            setText(tab?.title.orEmpty())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(12))
        }

        // Twee rijen keuzes; de gekozen is wit omrand.
        fun ring(fill: Int, on: Boolean) = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            if (on) setStroke(dp(3), Color.WHITE)
        }
        val iconViews = TabStore.icons.map { (key, resource) ->
            key to ImageView(this).apply {
                setImageResource(resource)
                imageTintList = ColorStateList.valueOf(textColor)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                contentDescription = "Pictogram $key"
            }
        }
        val colorViews = TabStore.accents.map { accent ->
            View(this).apply { contentDescription = accent.name }
        }
        fun mark() {
            iconViews.forEach { (key, view) -> view.background = ring(surface, key == icon) }
            colorViews.forEachIndexed { i, view -> view.background = ring(TabStore.accents[i].color, i == color) }
        }
        iconViews.forEach { (key, view) -> view.setOnClickListener { icon = key; mark() } }
        colorViews.forEachIndexed { i, view -> view.setOnClickListener { color = i; mark() } }
        mark()

        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(name)
        }
        for (group in iconViews.map { it.second }.chunked(4)) {
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER }
            group.forEach { row.addView(it, LinearLayout.LayoutParams(dp(44), dp(44)).apply { setMargins(dp(8), dp(8), dp(8), 0) }) }
            fields.addView(row)
        }
        val colors = LinearLayout(this).apply { gravity = Gravity.CENTER }
        colorViews.forEach { colors.addView(it, LinearLayout.LayoutParams(dp(32), dp(32)).apply { setMargins(dp(5), dp(20), dp(5), 0) }) }
        fields.addView(colors)

        AlertDialog.Builder(this)
            .setTitle(if (tab == null) "Nieuw tabblad" else "Tabblad aanpassen")
            .setView(ScrollView(this).apply { addView(fields) })
            .setPositiveButton("Opslaan") { _, _ ->
                val title = name.text.toString().trim()
                if (title.isEmpty()) {
                    toast("Niet opgeslagen: vul een naam in")
                } else if (tab == null) {
                    val new = Tab(tabs.maxOf { it.id } + 1, title, "", icon, color)
                    tabs.add(new)
                    current = new.id
                    changeTabs()
                } else {
                    // Een andere naam: de oude ondertitel past dan niet meer.
                    if (title != tab.title) tab.subtitle = ""
                    tab.title = title
                    tab.icon = icon
                    tab.color = color
                    changeTabs()
                }
            }
            .setNegativeButton("Annuleren", null)
            .show()
    }

    private fun deleteTab(tab: Tab) {
        val own = tiles.filter { it.tab == tab.id }

        fun remove(moveTo: Tab?) {
            tiles.removeAll(own)
            if (moveTo != null) own.forEach { it.tab = moveTo.id; tiles.add(it) }
            tabs.remove(tab)
            current = moveTo?.id ?: tabs.first { it.id != TabStore.HOUSE }.id
            TileStore.save(this, tiles)
            changeTabs()
        }

        val question = AlertDialog.Builder(this)
        if (own.isEmpty()) {
            question.setTitle("Tabblad ${tab.title} verwijderen?")
                .setPositiveButton("Verwijderen") { _, _ -> remove(null) }
        } else {
            val others = tabs.filter { it !== tab && it.id != TabStore.HOUSE }
            val choices = others.map { "Tegels naar ${it.title}" } + "Tegels ook verwijderen"
            question.setTitle("${tab.title} verwijderen: wat met de ${if (own.size == 1) "tegel" else "${own.size} tegels"}?")
                .setItems(choices.toTypedArray()) { _, which -> remove(others.getOrNull(which)) }
        }
        question.setNegativeButton("Annuleren", null).show()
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
        // Op het huis staan geen tegels.
        val others = tabs.filter { it.id != TabStore.HOUSE }
        AlertDialog.Builder(this)
            .setTitle("Naar welk tabblad?")
            .setItems(others.map { it.title }.toTypedArray()) { _, which ->
                tiles.remove(tile)
                tile.tab = others[which].id
                tiles.add(tile)
                current = tile.tab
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
