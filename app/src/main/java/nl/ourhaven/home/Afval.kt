package nl.ourhaven.home

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate

/** Ophaaldagen via Ximmio. Code en adres vult de gebruiker zelf in; ze staan alleen op de telefoon. */
class Afval(context: Context) {
    private val prefs = context.getSharedPreferences("afval", Context.MODE_PRIVATE)

    val code: String get() = prefs.getString("code", "").orEmpty()
    val postcode: String get() = prefs.getString("postcode", "").orEmpty()
    val number: String get() = prefs.getString("number", "").orEmpty()
    val letter: String get() = prefs.getString("letter", "").orEmpty()
    val ingevuld: Boolean get() = prefs.contains("data")

    /** De bewaarde ophaaldagen vanaf vandaag, op datum. */
    fun komend(): JSONArray {
        val all = try { JSONArray(prefs.getString("data", "[]")) } catch (e: Exception) { JSONArray() }
        val today = LocalDate.now().toString()
        val result = JSONArray()
        for (i in 0 until all.length()) {
            val item = all.getJSONObject(i)
            if (item.getString("datum") >= today) result.put(item)
        }
        return result
    }

    fun verouderd(): Boolean =
        ingevuld && System.currentTimeMillis() - prefs.getLong("gehaald", 0) > 12 * 60 * 60 * 1000L

    /** Haalt opnieuw op en bewaart alleen als het lukt. Gooit een fout als het niet lukt. */
    fun haal(code: String, postcode: String, number: String, letter: String) {
        val address = mutableMapOf("companyCode" to code, "postCode" to postcode, "houseNumber" to number)
        if (letter.isNotEmpty()) address["HouseLetter"] = letter
        val found = list(post("FetchAdress", address))
        if (found.length() == 0) throw NotFound()
        val first = found.getJSONObject(0)
        val today = LocalDate.now()
        val calendar = list(
            post(
                "GetCalendar",
                mapOf(
                    "companyCode" to code,
                    "uniqueAddressID" to first.getString("UniqueId"),
                    "community" to first.optString("Community"),
                    "startDate" to today.toString(),
                    "endDate" to today.plusDays(365).toString()
                )
            )
        )
        val dates = mutableListOf<Pair<String, String>>()
        for (i in 0 until calendar.length()) {
            val item = calendar.getJSONObject(i)
            val kind = item.optString("_pickupTypeText").trim().uppercase()
            val days = item.optJSONArray("pickupDates") ?: continue
            for (j in 0 until days.length()) dates.add(days.getString(j).take(10) to kind)
        }
        if (dates.isEmpty()) throw NotFound()
        val data = JSONArray()
        dates.sortedBy { it.first }.forEach { data.put(JSONObject().put("datum", it.first).put("soort", it.second)) }
        prefs.edit().putString("code", code).putString("postcode", postcode).putString("number", number)
            .putString("letter", letter).putString("data", data.toString())
            .putLong("gehaald", System.currentTimeMillis()).apply()
    }

    fun wis() = prefs.edit().clear().apply()

    class NotFound : Exception("niet gevonden")

    private fun post(name: String, fields: Map<String, String>): JSONObject {
        val body = fields.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
        return JSONObject(
            Web.text("https://wasteapi.ximmio.com/api/$name", body = body, type = "application/x-www-form-urlencoded")
        )
    }

    private fun list(answer: JSONObject): JSONArray =
        answer.optJSONArray("dataList") ?: answer.optJSONArray("datalist") ?: JSONArray()

    companion object {
        /** Haalt de bedrijfscode uit de geplakte link. */
        fun codeUit(text: String): String? =
            Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}").find(text)?.value

        fun naam(kind: String) = when (kind) {
            "PAPER" -> "Oud papier"
            "GREEN" -> "Gft"
            "GREY" -> "Restafval"
            "PACKAGES", "PLASTIC", "PMD" -> "Plastic en blik"
            "TREE" -> "Kerstbomen"
            "TEXTILE" -> "Textiel"
            else -> kind.lowercase().replaceFirstChar { it.uppercase() }
        }
    }
}
