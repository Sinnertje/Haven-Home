package nl.ourhaven.home

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

/** Verjaardagen: alleen op de telefoon bewaard. */
class Verjaardagen(private val activity: Activity, private val changed: () -> Unit) {
    private val prefs = activity.getSharedPreferences("verjaardagen", Activity.MODE_PRIVATE)

    fun alle(): JSONArray =
        try { JSONArray(prefs.getString("lijst", "[]")) } catch (e: Exception) { JSONArray() }

    private fun list() = alle().let { all -> (0 until all.length()).map { all.getJSONObject(it) } }

    private fun save(items: List<JSONObject>) {
        val data = JSONArray()
        items.sortedWith(compareBy({ it.getInt("maand") }, { it.getInt("dag") })).forEach { data.put(it) }
        prefs.edit().putString("lijst", data.toString()).apply()
        changed()
    }

    fun show() {
        val items = list()
        val names = items.map { "${it.getString("naam")}  ·  ${it.getInt("dag")} ${MONTHS[it.getInt("maand") - 1]}" }
        val builder = AlertDialog.Builder(activity)
            .setTitle("Verjaardagen")
            .setPositiveButton("Persoon toevoegen") { _, _ -> edit(-1) }
            .setNegativeButton("Sluiten", null)
        if (names.isEmpty()) builder.setMessage("Nog niemand toegevoegd")
        else builder.setItems(names.toTypedArray()) { _, index -> edit(index) }
        builder.show()
    }

    private fun edit(index: Int) {
        val items = list().toMutableList()
        val item = items.getOrNull(index)
        fun field(tip: String, value: String, type: Int) = EditText(activity).apply {
            hint = tip
            setText(value)
            inputType = type
        }
        val name = field(
            "Naam", item?.getString("naam").orEmpty(),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        )
        val day = field("Dag (1 t/m 31)", item?.getInt("dag")?.toString().orEmpty(), InputType.TYPE_CLASS_NUMBER)
        val month = field("Maand (1 t/m 12)", item?.getInt("maand")?.toString().orEmpty(), InputType.TYPE_CLASS_NUMBER)
        val fields = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(name)
            addView(day)
            addView(month)
        }
        val builder = AlertDialog.Builder(activity)
            .setTitle(if (item == null) "Persoon toevoegen" else "Wijzigen")
            .setView(fields)
            .setPositiveButton("Opslaan") { _, _ ->
                val who = name.text.toString().trim()
                val d = day.text.toString().toIntOrNull() ?: 0
                val m = month.text.toString().toIntOrNull() ?: 0
                if (who.isEmpty() || m !in 1..12 || d !in 1..LENGTH[m - 1]) {
                    Toast.makeText(activity, "Vul een naam en een geldige datum in", Toast.LENGTH_LONG).show()
                } else {
                    val new = JSONObject().put("naam", who).put("dag", d).put("maand", m)
                    if (item == null) items.add(new) else items[index] = new
                    save(items)
                    show()
                }
            }
            .setNegativeButton("Annuleren") { _, _ -> show() }
        if (item != null) {
            builder.setNeutralButton("Verwijderen") { _, _ ->
                items.removeAt(index)
                save(items)
                show()
            }
        }
        builder.show()
    }

    private companion object {
        val MONTHS = listOf(
            "januari", "februari", "maart", "april", "mei", "juni",
            "juli", "augustus", "september", "oktober", "november", "december"
        )
        val LENGTH = intArrayOf(31, 29, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
    }
}
