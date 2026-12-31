package nl.ourhaven.home

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import com.caverock.androidsvg.SVG
import com.caverock.androidsvg.SVGExternalFileResolver
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Ververst de widget: standen ophalen, de tekening laten maken door huis.html (onzichtbaar)
 * en er een plaatje van maken.
 */
class WidgetJob : JobService() {

    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var params: JobParameters? = null
    private val tooLong = Runnable { done() }

    override fun onStartJob(job: JobParameters): Boolean {
        val ids = HouseWidget.ids(this)
        if (ids.isEmpty()) return false
        params = job
        main.postDelayed(tooLong, 40_000)
        Thread {
            val data = try {
                Stand(applicationContext).haal().data
            } catch (e: Exception) {
                null
            }
            main.post { if (data == null) done() else load(data, ids) }
        }.start()
        return true
    }

    override fun onStopJob(job: JobParameters): Boolean {
        params = null
        cleanUp()
        return false
    }

    private fun load(data: JSONObject, ids: IntArray) {
        if (params == null) return
        // Buiten de deur zonder verbinding: liever het vorige plaatje houden dan een donker huis.
        val prefs = getSharedPreferences("widget", MODE_PRIVATE)
        val unreachable = data.optBoolean("gekoppeld") && !data.optBoolean("bereikbaar")
        if (unreachable && ids.all { prefs.getBoolean("drawn$it", false) }) {
            done()
            return
        }
        try {
            val view = WebView(applicationContext)
            web = view
            view.settings.javaScriptEnabled = true
            view.settings.domStorageEnabled = true
            view.webViewClient = object : WebViewClient() {
                private var started = false
                override fun onPageFinished(v: WebView, url: String) {
                    if (!started) {
                        started = true
                        draw(data, ids, 0)
                    }
                }
            }
            val wide = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
            val high = View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.EXACTLY)
            view.measure(wide, high)
            view.layout(0, 0, 1080, 2200)
            view.loadUrl("file:///android_asset/huis.html")
        } catch (e: Exception) {
            done()
        }
    }

    private fun draw(data: JSONObject, ids: IntArray, index: Int) {
        val view = web ?: return
        if (index >= ids.size) {
            done()
            return
        }
        val id = ids[index]
        val (width, height) = size(id)
        view.evaluateJavascript("widgetSvg($data,$width,$height)") { value ->
            val text = try { JSONTokener(value).nextValue() as? String } catch (e: Exception) { null }
            if (text != null) {
                try {
                    show(id, render(text, width, height))
                } catch (e: Exception) {
                    // Het vorige plaatje blijft staan.
                }
            }
            draw(data, ids, index + 1)
        }
    }

    /** Maat van de widget in beeldpunten (staand), niet groter dan nodig. */
    private fun size(id: Int): Pair<Int, Int> {
        val options = AppWidgetManager.getInstance(this).getAppWidgetOptions(id)
        val density = resources.displayMetrics.density
        var width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180) * density
        var height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 320) * density
        if (width <= 0 || height <= 0) {
            width = 180 * density
            height = 320 * density
        }
        val scale = minOf(1f, 760f / width, 1500f / height)
        return (width * scale).toInt() to (height * scale).toInt()
    }

    private fun render(text: String, width: Int, height: Int): Bitmap {
        SVG.registerExternalFileResolver(object : SVGExternalFileResolver() {
            override fun resolveFont(fontFamily: String, fontWeight: Int, fontStyle: String): Typeface =
                resources.getFont(if (fontWeight >= 600) R.font.sora_bold else R.font.sora_regular)
        })
        val svg = SVG.getFromString(text)
        svg.setDocumentWidth(width.toFloat())
        svg.setDocumentHeight(height.toFloat())
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        svg.renderToCanvas(Canvas(bitmap))
        return bitmap
    }

    private fun show(id: Int, bitmap: Bitmap) {
        val views = HouseWidget.views(this)
        views.setImageViewBitmap(R.id.widget_image, bitmap)
        views.setViewVisibility(R.id.widget_loading, View.GONE)
        AppWidgetManager.getInstance(this).updateAppWidget(id, views)
        getSharedPreferences("widget", MODE_PRIVATE).edit().putBoolean("drawn$id", true).apply()
    }

    private fun cleanUp() {
        main.removeCallbacks(tooLong)
        web?.destroy()
        web = null
    }

    private fun done() {
        val job = params ?: return
        params = null
        cleanUp()
        jobFinished(job, false)
    }

    companion object {
        private const val EVERY = 1
        private const val NOW = 2

        private fun job(context: Context, id: Int) =
            JobInfo.Builder(id, ComponentName(context, WidgetJob::class.java))

        private fun scheduler(context: Context) = context.getSystemService(JobScheduler::class.java)

        /** Ongeveer elk kwartier; korter staat Android niet toe. */
        fun plan(context: Context) {
            val scheduler = scheduler(context)
            if (scheduler.getPendingJob(EVERY) != null) return
            scheduler.schedule(
                job(context, EVERY).setPeriodic(15 * 60 * 1000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true).build()
            )
        }

        fun now(context: Context) {
            if (HouseWidget.ids(context).isEmpty()) return
            scheduler(context).schedule(job(context, NOW).setOverrideDeadline(0).build())
        }

        fun stop(context: Context) {
            scheduler(context).cancel(EVERY)
            scheduler(context).cancel(NOW)
        }
    }
}
