package nl.ourhaven.home

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Bewaart de koppeling met Home Assistant op de telefoon.
 * Het token wordt versleuteld met een sleutel die de telefoon niet uit handen geeft.
 */
class Koppeling(context: Context) {
    private val prefs = context.getSharedPreferences("koppeling", Context.MODE_PRIVATE)

    val address: String get() = prefs.getString("adres", null) ?: "http://192.168.178.60:8123"

    val token: String?
        get() {
            val stored = prefs.getString("token", null) ?: return null
            return try {
                val bytes = Base64.decode(stored, Base64.NO_WRAP)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
                String(cipher.doFinal(bytes, 12, bytes.size - 12))
            } catch (e: Exception) {
                null
            }
        }

    fun save(address: String, token: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = cipher.iv + cipher.doFinal(token.toByteArray())
        prefs.edit().putString("adres", address).putString("token", Base64.encodeToString(bytes, Base64.NO_WRAP)).apply()
    }

    fun forget() = prefs.edit().remove("token").apply()

    /** Welk apparaat uit Home Assistant bij een ding in de tekening hoort (zelf gekozen). */
    fun chosen(thing: String): String? = prefs.getString("ding_$thing", null)

    fun choose(thing: String, entity: String) = prefs.edit().putString("ding_$thing", entity).apply()

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val ALIAS = "haven_home_koppeling"
    }
}

/** Een webadres ophalen (of iets sturen). Volgt geen doorverwijzing, zodat het token nergens anders heen gaat. */
object Web {
    fun text(address: String, token: String? = null, body: String? = null, type: String = "application/json"): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 4000
            connection.readTimeout = 8000
            connection.instanceFollowRedirects = false
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", type)
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = connection.responseCode
            if (code !in 200..299) throw WebError(code)
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    class WebError(val code: Int) : Exception("HTTP $code")

    /** Onbeveiligd (http) mag alleen naar een adres in het thuisnetwerk. */
    fun allowed(address: String): Boolean {
        val url = try { URL(address) } catch (e: Exception) { return false }
        if (url.protocol == "https") return true
        val host = url.host
        return url.protocol == "http" &&
            (Regex("""(192\.168|10\.\d{1,3})\.\d{1,3}\.\d{1,3}""").matches(host) || host.endsWith(".ourhaven.nl"))
    }
}

/** Kijkt in Uptime Kuma of de servers aan zijn. Alleen lezen. */
object Kuma {
    private const val ADDRESS = "http://192.168.178.62:3001/api/status-page"
    private const val PAGE = "alles"

    /** naam in de tekening -> namen die de monitor in Uptime Kuma kan hebben. */
    private val names = mapOf(
        "server1" to listOf("hoofdserver", "server1", "pve1", "pve"),
        "server2" to listOf("reserveserver", "server2", "pve2"),
        "haven" to listOf("haven", "apps"),
        "watcher" to listOf("watcher"),
        "pi2" to listOf("pi2", "pi 2")
    )

    /** Per server "aan", "uit" of "onbekend". */
    fun status(): JSONObject {
        val result = JSONObject()
        names.keys.forEach { result.put(it, "onbekend") }
        try {
            val groups: JSONArray = JSONObject(Web.text("$ADDRESS/$PAGE")).getJSONArray("publicGroupList")
            val beats = JSONObject(Web.text("$ADDRESS/heartbeat/$PAGE")).getJSONObject("heartbeatList")
            // Kuma draait zelf op watcher: als hij antwoordt, staat watcher aan.
            result.put("watcher", "aan")
            val monitors = mutableMapOf<String, Int>()
            for (i in 0 until groups.length()) {
                val list = groups.getJSONObject(i).getJSONArray("monitorList")
                for (j in 0 until list.length()) {
                    val monitor = list.getJSONObject(j)
                    monitors[monitor.getString("name").trim().lowercase()] = monitor.getInt("id")
                }
            }
            for ((server, options) in names) {
                val id = options.firstNotNullOfOrNull { monitors[it] } ?: continue
                val list = beats.optJSONArray(id.toString()) ?: continue
                if (list.length() == 0) continue
                when (list.getJSONObject(list.length() - 1).optInt("status", -1)) {
                    1 -> result.put(server, "aan")
                    0 -> result.put(server, "uit")
                }
            }
        } catch (e: Exception) {
            // Niet thuis en geen VPN: alles blijft onbekend (grijs), niet rood.
        }
        return result
    }
}
