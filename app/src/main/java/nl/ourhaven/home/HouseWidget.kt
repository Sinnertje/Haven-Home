package nl.ourhaven.home

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews

/** Het huis op het startscherm. Een tik opent de app op Woning. */
class HouseWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.partiallyUpdateAppWidget(it, views(context)) }
        WidgetJob.plan(context)
        WidgetJob.now(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        WidgetJob.now(context)
    }

    override fun onDisabled(context: Context) = WidgetJob.stop(context)

    companion object {
        fun ids(context: Context): IntArray =
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, HouseWidget::class.java))

        fun views(context: Context) = RemoteViews(context.packageName, R.layout.widget_house).apply {
            val open = Intent(context, MainActivity::class.java)
                .putExtra("huis", true)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            setOnClickPendingIntent(
                R.id.widget,
                PendingIntent.getActivity(
                    context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        }
    }
}
