package nl.ourhaven.home

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

/** Verbindt de tekening van het huis met Home Assistant en Uptime Kuma. */
class House(private val activity: Activity, private val view: WebView) {

    private class Entity(val id: String, val name: String, val state: String, val attributes: JSONObject?) {
        val available get() = state != "unavailable" && state != "unknown"
        val on get() = available && state != "off" && state != "standby"
    }

    private val link = Koppeling(activity)
    private val afval = Afval(activity)
    private var afvalGeprobeerd = 0L
    val verjaardagen = Verjaardagen(activity) { refresh() }
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val charts = Executors.newSingleThreadExecutor()
    @Volatile private var weatherId = "weather.thuis"
    private var running = false
    private var busy = false
    private var entities = mapOf<String, Entity>()
    private var last: String? = null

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
    private val things = known.keys + search.keys

    private val poll = object : Runnable {
        override fun run() {
            if (!running) return
            refresh()
            handler.postDelayed(this, 5000)
        }
    }

    fun start() {
        if (running) return
        running = true
        handler.post(poll)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(poll)
    }

    private fun entityFor(thing: String): String? {
        link.chosen(thing)?.let { return it }
        known[thing]?.let { return it }
        val word = search[thing] ?: return null
        val used = known.values.toSet()
        return entities.values.sortedBy { it.id }.firstOrNull {
            (it.id.startsWith("light.") || it.id.startsWith("switch.")) && it.id !in used &&
                it.name.lowercase().contains(word)
        }?.id
    }

    private fun refresh() {
        if (busy) return
        busy = true
        worker.execute {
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
            data.put("jarig", verjaardagen.alle())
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
            handler.post {
                busy = false
                entities = found
                val dev = JSONObject()
                for (thing in things) {
                    val entity = entityFor(thing)?.let { entities[it] }
                    if (entity != null) dev.put(thing, entity.on)
                }
                data.put("aan", dev)
                push(data.toString())
            }
        }
    }

    private fun number(entity: Entity?, attribute: String): Double? =
        entity?.attributes?.optDouble(attribute)?.takeUnless { it.isNaN() }

    /** Dezelfde pagina als de tegel Voordeur: live kijken en de opnames. */
    private fun door() {
        val tile = TileStore.load(activity).firstOrNull { it.logo == "door" }
        val url = tile?.url ?: "https://opnames.ourhaven.nl"
        activity.startActivity(Intent(activity, DoorActivity::class.java).putExtra("url", url))
    }

    private fun push(json: String) {
        last = json
        view.evaluateJavascript("window.zet && zet($json)", null)
    }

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

    private fun toast(text: String) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()

    private fun switch(thing: String) {
        val token = link.token ?: return
        val entity = entityFor(thing)?.let { entities[it] }
        if (entity == null) {
            toast("Nog niet gekoppeld. Houd het vast om een apparaat te kiezen.")
            return
        }
        if (!entity.available) {
            toast("${entity.name} is niet bereikbaar")
            return
        }
        val service = if (entity.on) "turn_off" else "turn_on"
        fun send() {
            worker.execute {
                val ok = try {
                    Web.text(
                        "${link.address}/api/services/homeassistant/$service", token,
                        JSONObject().put("entity_id", entity.id).toString()
                    )
                    true
                } catch (e: Exception) {
                    false
                }
                handler.post {
                    if (!ok) toast("Schakelen is niet gelukt")
                    handler.postDelayed({ refresh() }, 800)
                }
            }
        }
        // Bij warmte eerst vragen, tegen per ongeluk tikken.
        if (thing == "kachel" || thing == "bed") {
            AlertDialog.Builder(activity)
                .setTitle("${entity.name} ${if (entity.on) "uitzetten" else "aanzetten"}?")
                .setPositiveButton("Ja") { _, _ -> send() }
                .setNegativeButton("Nee", null)
                .show()
        } else {
            send()
        }
    }

    private fun couple(thing: String) {
        if (link.token == null || thing !in things) return
        val options = entities.values
            .filter { e -> DOMAINS.any { e.id.startsWith(it) } }
            .sortedBy { it.name.lowercase() }
        if (options.isEmpty()) {
            toast("Home Assistant is niet bereikbaar")
            return
        }
        AlertDialog.Builder(activity)
            .setTitle("Welk apparaat is dit?")
            .setItems(options.map { "${it.name}\n${it.id}" }.toTypedArray()) { _, which ->
                link.choose(thing, options[which].id)
                refresh()
            }
            .show()
    }

    fun settings() {
        val address = EditText(activity).apply {
            hint = "Adres van Home Assistant"
            setText(link.address)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val token = EditText(activity).apply {
            hint = if (link.token == null) "Token plakken" else "Token staat erin (leeg = houden)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val fields = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(address)
            addView(token)
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("Koppelen met Home Assistant")
            .setView(fields)
            .setPositiveButton("Opslaan") { _, _ ->
                val base = address.text.toString().trim().trimEnd('/')
                val secret = token.text.toString().trim().ifEmpty { link.token.orEmpty() }
                when {
                    !Web.allowed(base) -> toast("Dit adres mag niet: gebruik een adres van thuis")
                    secret.isEmpty() -> toast("Plak eerst je token")
                    else -> connect(base, secret)
                }
            }
            .setNegativeButton("Annuleren", null)
        if (link.token != null) {
            dialog.setNeutralButton("Ontkoppelen") { _, _ ->
                link.forget()
                last = null
                entities = emptyMap()
                view.reload()
            }
        }
        dialog.show()
    }

    /** Eerst proberen; alleen een werkend token wordt bewaard. */
    private fun connect(address: String, token: String) {
        toast("Verbinden...")
        worker.execute {
            val problem = try {
                Web.text("$address/api/", token)
                link.save(address, token)
                null
            } catch (e: Web.WebError) {
                if (e.code == 401) "Token klopt niet" else "Home Assistant geeft fout ${e.code}"
            } catch (e: Exception) {
                "Home Assistant niet bereikbaar. Ben je thuis of staat de VPN aan?"
            }
            handler.post {
                Toast.makeText(activity, problem ?: "Gekoppeld!", Toast.LENGTH_LONG).show()
                refresh()
            }
        }
    }

    /** De volgende ophaaldagen als tekst. */
    private fun ophaaldagen(): String {
        val list = afval.komend()
        val format = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale("nl", "NL"))
        return (0 until minOf(list.length(), 6)).joinToString("\n") {
            val item = list.getJSONObject(it)
            "${LocalDate.parse(item.getString("datum")).format(format)}: ${Afval.naam(item.getString("soort"))}"
        }.ifEmpty { "Geen ophaaldagen bekend" }
    }

    private fun afvalLijst() {
        AlertDialog.Builder(activity)
            .setTitle("Ophaaldagen")
            .setMessage(ophaaldagen())
            .setPositiveButton("Sluiten", null)
            .show()
    }

    fun afvalSettings() {
        fun field(tip: String, value: String, type: Int) = EditText(activity).apply {
            hint = tip
            setText(value)
            inputType = type
        }
        val link = field(
            "Link van de afvalkalender plakken", afval.code,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        )
        val postcode = field(
            "Postcode", afval.postcode,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        )
        val number = field("Huisnummer", afval.number, InputType.TYPE_CLASS_NUMBER)
        val letter = field("Toevoeging (mag leeg)", afval.letter, InputType.TYPE_CLASS_TEXT)
        val fields = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            if (afval.ingevuld) addView(TextView(activity).apply { text = ophaaldagen() })
            addView(link)
            addView(postcode)
            addView(number)
            addView(letter)
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("Afvalkalender")
            .setView(ScrollView(activity).apply { addView(fields) })
            .setPositiveButton("Opslaan") { _, _ ->
                val code = Afval.codeUit(link.text.toString())
                val zip = postcode.text.toString().replace(" ", "").uppercase()
                val house = number.text.toString().trim()
                when {
                    code == null -> toast("Plak de hele link van de kalender")
                    !Regex("[0-9]{4}[A-Z]{2}").matches(zip) -> toast("Vul een postcode in zoals 1234AB")
                    house.isEmpty() -> toast("Vul je huisnummer in")
                    else -> ophalen(code, zip, house, letter.text.toString().trim())
                }
            }
            .setNegativeButton("Annuleren", null)
        if (afval.ingevuld) {
            dialog.setNeutralButton("Wissen") { _, _ ->
                afval.wis()
                refresh()
            }
        }
        dialog.show()
    }

    private fun ophalen(code: String, postcode: String, number: String, letter: String) {
        toast("Ophalen...")
        worker.execute {
            val problem = try {
                afval.haal(code, postcode, number, letter)
                null
            } catch (e: Afval.NotFound) {
                "Geen kalender gevonden voor dit adres"
            } catch (e: Web.WebError) {
                "De afvaldienst geeft fout ${e.code}"
            } catch (e: Exception) {
                "Ophalen lukte niet. Is er internet?"
            }
            handler.post {
                if (problem != null) {
                    Toast.makeText(activity, problem, Toast.LENGTH_LONG).show()
                } else {
                    afvalLijst()
                    refresh()
                }
            }
        }
    }

    /** Verbruik voor de grafiek: per uur van vandaag of gisteren, of per dag van de laatste 7 dagen. */
    private fun grafiek(kind: String, period: String) {
        val token = link.token
        if (token == null) {
            toast("Koppel eerst Home Assistant")
            return
        }
        charts.execute {
            val answer = JSONObject().put("soort", kind).put("periode", period)
            try {
                val zone = ZoneId.systemDefault()
                val today = LocalDate.now()
                val days = when (period) {
                    "week" -> (6L downTo 0L).map { today.minusDays(it) }
                    "gisteren" -> listOf(today.minusDays(1))
                    else -> listOf(today)
                }
                val labels = JSONArray()
                val main = JSONArray()
                val back = JSONArray()
                for (day in days) {
                    val start = day.atStartOfDay(zone)
                    val end = day.plusDays(1).atStartOfDay(zone)
                    val borders = if (period == "week") {
                        longArrayOf(start.toInstant().toEpochMilli(), end.toInstant().toEpochMilli())
                    } else {
                        val hours = java.time.Duration.between(start, end).toHours().toInt()
                        LongArray(hours + 1) { start.plusHours(it.toLong()).toInstant().toEpochMilli() }
                    }
                    val points = history(token, if (kind == "gas") GAS else POWER, start, end)
                    val values = if (kind == "gas") {
                        Verbruik.gas(points, borders) to null
                    } else {
                        Verbruik.stroom(points, borders, minOf(borders.last(), System.currentTimeMillis()))
                    }
                    for (i in values.first.indices) {
                        labels.put(
                            if (period == "week") day.format(DateTimeFormatter.ofPattern("EE d", Locale("nl", "NL")))
                            else start.plusHours(i.toLong()).hour.toString()
                        )
                        main.put(Math.round(values.first[i] * 1000) / 1000.0)
                        values.second?.let { back.put(Math.round(it[i] * 1000) / 1000.0) }
                    }
                }
                answer.put("labels", labels).put("waarden", main).put("terug", back)
            } catch (e: Exception) {
                answer.put("fout", "Ophalen lukte niet. Ben je thuis of staat de VPN aan?")
            }
            handler.post { view.evaluateJavascript("window.grafiek && grafiek($answer)", null) }
        }
    }

    private fun history(token: String, entity: String, start: ZonedDateTime, end: ZonedDateTime): List<Verbruik.Punt> {
        fun stamp(time: ZonedDateTime) =
            URLEncoder.encode(time.toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME), "UTF-8")
        val all = JSONArray(
            Web.text(
                "${link.address}/api/history/period/${stamp(start)}?end_time=${stamp(end)}" +
                    "&filter_entity_id=$entity&minimal_response&no_attributes",
                token
            )
        )
        if (all.length() == 0) return emptyList()
        val list = all.getJSONArray(0)
        return (0 until list.length()).map {
            val item = list.getJSONObject(it)
            Verbruik.Punt(
                OffsetDateTime.parse(item.getString("last_changed")).toInstant().toEpochMilli(),
                item.optString("state").toDoubleOrNull()
            )
        }
    }

    /** Weerbericht voor de komende dagen. */
    private fun forecast() {
        val token = link.token
        if (token == null) {
            toast("Koppel eerst Home Assistant")
            return
        }
        val entity = weatherId
        charts.execute {
            val answer = JSONObject()
            try {
                val reply = JSONObject(
                    Web.text(
                        "${link.address}/api/services/weather/get_forecasts?return_response",
                        token,
                        JSONObject().put("entity_id", entity).put("type", "daily").toString()
                    )
                )
                answer.put("dagen", reply.getJSONObject("service_response").getJSONObject(entity).getJSONArray("forecast"))
            } catch (e: Web.WebError) {
                answer.put("fout", "Home Assistant geeft geen weerbericht (fout ${e.code})")
            } catch (e: Exception) {
                answer.put("fout", "Ophalen lukte niet. Ben je thuis of staat de VPN aan?")
            }
            handler.post { view.evaluateJavascript("window.weerbericht && weerbericht($answer)", null) }
        }
    }

    /** Wat de tekening aan de app mag vragen. Het token gaat nooit naar de tekening. */
    inner class Bridge {
        @JavascriptInterface
        fun klaar() = handler.post { last?.let { push(it) }; refresh() }.let { }

        @JavascriptInterface
        fun schakel(thing: String) = handler.post { switch(thing) }.let { }

        @JavascriptInterface
        fun kies(thing: String) = handler.post { couple(thing) }.let { }

        @JavascriptInterface
        fun deur() = handler.post { door() }.let { }

        @JavascriptInterface
        fun afval() = handler.post { afvalLijst() }.let { }

        @JavascriptInterface
        fun grafiek(kind: String, period: String) = handler.post { this@House.grafiek(kind, period) }.let { }

        @JavascriptInterface
        fun weer() = handler.post { forecast() }.let { }

        @JavascriptInterface
        fun info(text: String) = handler.post { toast(text) }.let { }
    }

    private companion object {
        const val POWER = "sensor.garage_stroom_meter_vermogen"
        const val GAS = "sensor.garage_gas_meter_gas"
        val DOMAINS = listOf("light.", "switch.", "climate.", "media_player.", "fan.", "input_boolean.")
    }
}
