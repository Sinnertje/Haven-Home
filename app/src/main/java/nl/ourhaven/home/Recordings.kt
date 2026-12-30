package nl.ourhaven.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** Eén filmpje van de deurbel. */
class Recording(val time: Date, val video: String, val picture: String?)

class Day(val title: String, val recordings: List<Recording>)

/** Leest de lijsten (JSON) van het programma op haven: jaar / maand / dag / bestanden. */
object Recordings {
    private const val DAYS = 14

    private class Entry(val name: String, val directory: Boolean)

    private fun fetch(address: String): ByteArray {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 20000
        try {
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    private fun list(address: String): List<Entry> {
        val array = JSONArray(String(fetch(address), Charsets.UTF_8))
        return List(array.length()) { i ->
            val o = array.getJSONObject(i)
            Entry(o.getString("name"), o.getString("type") == "directory")
        }
    }

    private fun folders(address: String) =
        list(address).filter { it.directory }.map { it.name }.sortedDescending()

    /** Nieuwste dag eerst, hoogstens 14 dagen met opnames. */
    fun load(base: String): List<Day> {
        val root = base.trimEnd('/') + "/"
        val days = mutableListOf<Day>()
        for (year in folders(root)) {
            val yearUrl = root + Uri.encode(year) + "/"
            for (month in folders(yearUrl)) {
                val monthUrl = yearUrl + Uri.encode(month) + "/"
                for (day in folders(monthUrl)) {
                    val found = day(monthUrl + Uri.encode(day) + "/")
                    if (found.isNotEmpty()) days.add(Day(title(found[0].time), found))
                    if (days.size >= DAYS) return days
                }
            }
        }
        return days
    }

    private fun day(address: String): List<Recording> {
        val names = list(address).filter { !it.directory }.map { it.name }
        val pictures = names.filter { it.endsWith(".jpg", true) }.mapNotNull { name -> timeOf(name)?.let { Pair(it, name) } }
        return names.filter { it.endsWith(".mp4", true) }.mapNotNull { name ->
            val time = timeOf(name) ?: return@mapNotNull null
            // Het plaatje dat het dichtst bij het filmpje ligt (hoogstens twee minuten ervan af).
            val picture = pictures.minByOrNull { abs(it.first.time - time.time) }
                ?.takeIf { abs(it.first.time - time.time) <= 120_000 }?.second
            Recording(time, address + Uri.encode(name), picture?.let { address + Uri.encode(it) })
        }.sortedByDescending { it.time }
    }

    // Bestandsnaam eindigt op JJJJMMDDUUMMSS.
    private fun timeOf(name: String): Date? {
        val stamp = Regex("\\d{14}").findAll(name).lastOrNull()?.value ?: return null
        return SimpleDateFormat("yyyyMMddHHmmss", Locale.US).parse(stamp)
    }

    private fun title(time: Date): String {
        val format = SimpleDateFormat("yyyyMMdd", Locale.US)
        val calendar = Calendar.getInstance()
        val today = format.format(calendar.time)
        calendar.add(Calendar.DAY_OF_MONTH, -1)
        val yesterday = format.format(calendar.time)
        return when (format.format(time)) {
            today -> "Vandaag"
            yesterday -> "Gisteren"
            else -> SimpleDateFormat("EEEE d MMMM", Locale("nl", "NL")).format(time)
                .replaceFirstChar { it.uppercase() }
        }
    }

    /** Haalt een plaatje op en verkleint het, zodat het weinig geheugen kost. */
    fun picture(address: String, width: Int): Bitmap? {
        val bytes = fetch(address)
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        var sample = 1
        while (size.outWidth / (sample * 2) >= width) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
