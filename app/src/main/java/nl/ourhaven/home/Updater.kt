package nl.ourhaven.home

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** Bijwerken vanuit de app: kijkt bij de releases op GitHub. */
object Updater {
    private const val REPO = "Sinnertje/Haven-Home"
    private const val APK = "HavenHome.apk"

    private class Release(val build: Long, val url: String, val notes: String)

    fun apkFile(context: Context) = File(File(context.cacheDir, "updates"), APK)

    @Suppress("DEPRECATION")
    fun installedBuild(context: Context): Long {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    }

    /** Bij het openen van de app: alleen iets laten zien als er iets nieuws is. */
    fun checkOnStart(activity: Activity) {
        activity.window.decorView.postDelayed({ run(activity, true) }, 3000)
    }

    fun check(activity: Activity) {
        toast(activity, "Zoeken naar update...")
        run(activity, false)
    }

    private fun run(activity: Activity, silent: Boolean) {
        thread {
            try {
                val release = latest()
                onScreen(activity) {
                    if (release != null && release.build > installedBuild(activity)) offer(activity, release)
                    else if (!silent) toast(activity, "Je hebt de nieuwste versie")
                }
            } catch (e: Exception) {
                if (!silent) onScreen(activity) { toast(activity, "Zoeken is niet gelukt. Heb je internet?") }
            }
        }
    }

    private fun onScreen(activity: Activity, action: () -> Unit) {
        activity.runOnUiThread { if (!activity.isFinishing && !activity.isDestroyed) action() }
    }

    private fun toast(activity: Activity, text: String) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()

    private fun connect(address: String): HttpURLConnection {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.setRequestProperty("User-Agent", "HavenHome")
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        return connection
    }

    private fun latest(): Release? {
        val text = connect("https://api.github.com/repos/$REPO/releases?per_page=30")
            .inputStream.bufferedReader().use { it.readText() }
        val releases = JSONArray(text)
        var best: Release? = null
        for (i in 0 until releases.length()) {
            val release = releases.getJSONObject(i)
            if (release.optBoolean("draft") || release.optBoolean("prerelease")) continue
            val build = release.optString("tag_name").substringAfterLast('-').toLongOrNull() ?: continue
            val assets = release.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val asset = assets.getJSONObject(j)
                if (asset.optString("name") != APK) continue
                if (best == null || build > best.build) {
                    best = Release(build, asset.getString("browser_download_url"), release.optString("body"))
                }
            }
        }
        return best
    }

    private fun offer(activity: Activity, release: Release) {
        AlertDialog.Builder(activity)
            .setTitle("Nieuwe versie (${release.build})")
            .setMessage(release.notes.trim())
            .setPositiveButton("Installeren") { _, _ -> install(activity, release) }
            .setNegativeButton("Later", null)
            .show()
    }

    private fun install(activity: Activity, release: Release) {
        // Android vraagt eenmalig toestemming om vanuit deze app te installeren.
        if (!activity.packageManager.canRequestPackageInstalls()) {
            toast(activity, "Zet 'toestaan' aan, ga terug en zoek opnieuw naar de update")
            activity.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
            )
            return
        }
        val progress = AlertDialog.Builder(activity)
            .setTitle("Downloaden")
            .setMessage("Even wachten...")
            .setCancelable(false)
            .show()
        thread {
            try {
                download(release.url, apkFile(activity))
                onScreen(activity) {
                    progress.dismiss()
                    val uri = Uri.parse("content://${activity.packageName}.files/$APK")
                    activity.startActivity(
                        Intent(Intent.ACTION_VIEW)
                            .setDataAndType(uri, "application/vnd.android.package-archive")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            } catch (e: Exception) {
                onScreen(activity) {
                    progress.dismiss()
                    toast(activity, "Downloaden is niet gelukt")
                }
            }
        }
    }

    private fun download(address: String, target: File) {
        target.parentFile?.mkdirs()
        connect(address).inputStream.use { input -> target.outputStream().use { input.copyTo(it) } }
        if (target.length() < 100_000) throw IllegalStateException("Bestand is te klein")
    }
}
