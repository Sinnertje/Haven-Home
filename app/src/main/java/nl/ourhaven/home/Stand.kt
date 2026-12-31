package nl.ourhaven.home

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Haalt alles op wat de tekening nodig heeft; gebruikt door de app en door de widget. */
class Stand(context: Context) {

    class Entity(val id: String, val name: String, val state: String, val attributes: JSONObject?) {
        val available get() = state != "unavailable" && state != "unknown"
        val on get() = available && state != "off" && state != "standby"
    }

    class Result(val data: JSONObject, val entities: Map<String, Entity>)

    private val link = Koppeling(context)
    private val afval = Afval(context)
    private val verjaardagen = context.getSharedPreferences("verjaardagen", Context.MODE_PRIVATE)
    private var afvalGeprobeerd = 0L

    @Volatile
    var weatherId = "weather.thuis"
        private set

    /** Vaste namen uit zijn dashboard; de rest wordt op naam gezocht of zelf gekozen. */
    private val known = mapOf(
        "tafel" to "light.slaapkamer_lsc_smart_table_lamp_flat_top",
        "bed" to "switch.slaapkamer_bedverwarming",
        "ster" to "switch.smart_star_projector_master",
        "planken" to "switch.planken_bij_pc",
        "vgroot" to "switch.vitrine_kast_groot",
        "vklein" to "light.kleine_vitrine",
        "tv" to "media_player.woonkamer_samsung_q70_series",
        "radio" to "media_player.onkyo_tx_nr656_e70128",
        "boom" to "light.grote_kerstboom",
        "kachel" to "climate.kachel",
        "eettafel" to "light.keuken_keukentafel",
        "brood" to "switch.broodbak_machine",
        "dorp" to "switch.kerst_zooi_keuken",
        "gang" to "light.gang_ceiling_lamp",
        "trap" to "light.gang_trap",
        "kast" to "switch.overloop"
    )
    private val search = mapOf(
        "strip" to "strip", "panelen" to "panel", "mood" to "mood", "vloer" to "vloer",
        "gtafel" to "smart table lamp", "overloop" to "overloop"
    )
    val things = known.keys + search.keys

    fun entityFor(thing: String, entities: Map<String, Entity>): String? {
        link.chosen(thing)?.let { return it }
        known[thing]?.let { return it }
        val word = search[thing] ?: return null
        val used = known.values.toSet()
        return entities.values.sortedBy { it.id }.firstOrNull {
            (it.id.startsWith("light.") || it.id.startsWith("switch.")) && it.id !in used &&
                it.name.lowercase().contains(word)
        }?.id
    }

    fun haal(): Result {
        val data = JSONObject().put("servers", Kuma.status())
        // Ophaaldagen: twee keer per dag verversen, bij een fout pas na een uur opnieuw.
        if (afval.verouderd() && System.currentTimeMillis() - afvalGeprobeerd > 60 * 60 * 1000L) {
            afvalGeprobeerd = System.currentTimeMillis()
            try {
                afval.haal(afval.code, afval.postcode, afval.number, afval.letter)
            } catch (e: Exception) {
                // Zonder internet blijft de bewaarde lijst gewoon staan.
            }
        }
        data.put("afval", afval.komend())
        data.put("jarig", JSONArray(verjaardagen.getString("lijst", "[]")))
        val token = link.token
        data.put("gekoppeld", token != null)
        var found = mapOf<String, Entity>()
        if (token != null) {
            try {
                val states = JSONArray(Web.text("${link.address}/api/states", token))
                found = (0 until states.length()).associate { i ->
                    val o = states.getJSONObject(i)
                    val id = o.getString("entity_id")
                    val attributes = o.optJSONObject("attributes")
                    val name = attributes?.optString("friendly_name").orEmpty()
                    id to Entity(id, name.ifEmpty { id }, o.getString("state"), attributes)
                }
                data.put("bereikbaar", true)
                found[POWER]?.state?.toDoubleOrNull()?.let { data.put("net", Math.round(it)) }
                gasToday(token, found[GAS])?.let { data.put("gas", it) }
                // Zonnestand voor dag en nacht, en het weerbericht.
                number(found["sun.sun"], "elevation")?.let { data.put("hoogte", it) }
                val weather = found["weather.thuis"] ?: found.values.firstOrNull { it.id.startsWith("weather.") }
                weather?.let { weatherId = it.id }
                if (weather != null && weather.available) data.put("weer", weather.state)
                number(weather, "temperature")?.let { data.put("temp", it) }
            } catch (e: Exception) {
                data.put("bereikbaar", false)
            }
        }
        val dev = JSONObject()
        for (thing in things) {
            val entity = entityFor(thing, found)?.let { found[it] }
            if (entity != null) dev.put(thing, entity.on)
        }
        data.put("aan", dev)
        return Result(data, found)
    }

    private fun number(entity: Entity?, attribute: String): Double? =
        entity?.attributes?.optDouble(attribute)?.takeUnless { it.isNaN() }

    /** Gas sinds middernacht: stand nu min de eerste stand van vandaag. */
    private fun gasToday(token: String, now: Entity?): String? {
        val current = now?.state?.toDoubleOrNull() ?: return null
        return try {
            val midnight = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toOffsetDateTime()
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
            val history = JSONArray(
                Web.text(
                    "${link.address}/api/history/period/${URLEncoder.encode(midnight, "UTF-8")}" +
                        "?filter_entity_id=$GAS&minimal_response&no_attributes",
                    token
                )
            ).getJSONArray(0)
            val first = (0 until history.length()).firstNotNullOfOrNull {
                history.getJSONObject(it).optString("state").toDoubleOrNull()
            } ?: return null
            String.format(Locale("nl", "NL"), "%.1f", current - first)
        } catch (e: Exception) {
            null
        }
    }

    private companion object {
        const val POWER = "sensor.garage_stroom_meter_vermogen"
        const val GAS = "sensor.garage_gas_meter_gas"
    }
}
