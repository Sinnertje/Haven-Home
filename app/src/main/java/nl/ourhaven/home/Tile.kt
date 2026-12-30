package nl.ourhaven.home

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Eén tegel. Is de app (pkg) geïnstalleerd dan opent die, anders de webpagina (url). */
data class Tile(
    val id: String = UUID.randomUUID().toString(),
    var name: String,
    var tab: Int,
    var pkg: String = "",
    var url: String = "",
    var logo: String = ""
)

/** Bewaart de tegels op de telefoon. De volgorde in de lijst is de volgorde op het scherm. */
object TileStore {
    private const val PREFS = "tiles"
    private const val KEY = "json"

    fun load(context: Context): MutableList<Tile> {
        val text = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return defaults()
        return try {
            val array = JSONArray(text)
            MutableList(array.length()) { i ->
                val o = array.getJSONObject(i)
                Tile(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    tab = o.getInt("tab"),
                    pkg = o.optString("pkg"),
                    url = o.optString("url"),
                    logo = o.optString("logo")
                )
            }
        } catch (e: Exception) {
            defaults()
        }
    }

    fun save(context: Context, tiles: List<Tile>) {
        val array = JSONArray()
        for (t in tiles) {
            array.put(
                JSONObject().put("id", t.id).put("name", t.name).put("tab", t.tab)
                    .put("pkg", t.pkg).put("url", t.url).put("logo", t.logo)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, array.toString()).apply()
    }

    private fun defaults() = mutableListOf(
        Tile(name = "Voordeur", tab = 0, url = "https://opnames.ourhaven.nl", logo = "door"),
        Tile(name = "Home Assistant", tab = 0, pkg = "io.homeassistant.companion.android"),
        Tile(name = "Smart Life", tab = 0, pkg = "com.tuya.smartlife"),
        Tile(name = "Haven Monitor", tab = 1, pkg = "nl.ourhaven.monitor", url = "https://monitor.ourhaven.nl"),
        Tile(name = "Proxmox", tab = 1, url = "https://proxmox.ourhaven.nl", logo = "proxmox"),
        Tile(name = "Cosmos", tab = 1, url = "http://192.168.178.61", logo = "cosmos"),
        Tile(name = "Uptime Kuma", tab = 1, url = "http://192.168.178.62:3001", logo = "uptime_kuma"),
        Tile(name = "Foto's", tab = 2, pkg = "app.alextran.immich", url = "https://fotos.ourhaven.nl", logo = "immich"),
        Tile(name = "OpenCloud", tab = 2, pkg = "eu.opencloud.android", url = "https://files.ourhaven.nl", logo = "opencloud"),
        Tile(name = "Trilium", tab = 2, url = "https://notes.ourhaven.nl", logo = "trilium"),
        Tile(name = "Tandoor", tab = 2, url = "https://recepten.ourhaven.nl", logo = "tandoor")
    )
}
