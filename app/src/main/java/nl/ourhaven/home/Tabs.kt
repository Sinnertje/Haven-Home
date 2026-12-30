package nl.ourhaven.home

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Eén tabblad onderin. Tegels horen bij een tabblad via het vaste nummer (id). */
data class Tab(val id: Int, var title: String, var subtitle: String, var icon: String, var color: Int)

/** Kleur van een tabblad: de kleur zelf en de tekstkleur die erop past. */
class Accent(val name: String, val color: Int, val on: Int)

/** Bewaart de tabbladen op de telefoon, in de volgorde van de onderbalk. */
object TabStore {
    const val MAX = 5
    /** Vast nummer van het tabblad met het getekende huis. */
    const val HOUSE = 100
    private const val PREFS = "tiles"
    private const val KEY = "tabs"

    val accents = listOf(
        Accent("Oranje", 0xFFFFB86B.toInt(), 0xFF2E1700.toInt()),
        Accent("Groen", 0xFF2DD4BF.toInt(), 0xFF032B27.toInt()),
        Accent("Blauw", 0xFF8AB4FF.toInt(), 0xFF07183A.toInt()),
        Accent("Paars", 0xFFC9A7FF.toInt(), 0xFF22104A.toInt()),
        Accent("Roze", 0xFFFF9DB5.toInt(), 0xFF3D0716.toInt()),
        Accent("Geel", 0xFFF2D75C.toInt(), 0xFF2B2300.toInt())
    )

    val icons: List<Pair<String, Int>> = listOf(
        "house" to R.drawable.ic_house,
        "server" to R.drawable.ic_server,
        "folder" to R.drawable.ic_folder,
        "star" to R.drawable.ic_star,
        "heart" to R.drawable.ic_heart,
        "bolt" to R.drawable.ic_bolt,
        "camera" to R.drawable.ic_camera,
        "link" to R.drawable.ic_link
    )

    fun drawable(name: String) = icons.firstOrNull { it.first == name }?.second ?: R.drawable.ic_folder

    fun accent(index: Int) = accents.getOrElse(index) { accents[0] }

    /** De tabbladen, met altijd het huis erbij (de eerste keer in het midden). */
    fun load(context: Context): MutableList<Tab> {
        val tabs = stored(context)
        if (tabs.none { it.id == HOUSE }) {
            tabs.add((tabs.size + 1) / 2, Tab(HOUSE, "Woning", "", "house", 0))
            save(context, tabs)
        }
        return tabs
    }

    private fun stored(context: Context): MutableList<Tab> {
        val text = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return defaults()
        return try {
            val array = JSONArray(text)
            val tabs = MutableList(array.length()) { i ->
                val o = array.getJSONObject(i)
                Tab(o.getInt("id"), o.getString("title"), o.optString("subtitle"), o.optString("icon"), o.optInt("color"))
            }
            if (tabs.isEmpty()) defaults() else tabs
        } catch (e: Exception) {
            defaults()
        }
    }

    fun save(context: Context, tabs: List<Tab>) {
        val array = JSONArray()
        for (t in tabs) {
            array.put(
                JSONObject().put("id", t.id).put("title", t.title).put("subtitle", t.subtitle)
                    .put("icon", t.icon).put("color", t.color)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, array.toString()).apply()
    }

    private fun defaults() = mutableListOf(
        Tab(0, "Huis", "Alles in en om het huis", "house", 0),
        Tab(1, "Server", "Alles van je thuisserver", "server", 1),
        Tab(2, "Bestanden", "Foto's, notities en recepten", "folder", 2)
    )
}
