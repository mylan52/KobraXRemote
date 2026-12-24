package fr.kobrax.remote

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class KobraStatusWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { updateOne(context, manager, it) }
    }

    companion object {
        fun updateWidgets(context: Context, status: String, progress: Int) {
            context.getSharedPreferences("widget_state", Context.MODE_PRIVATE).edit()
                .putString("status", status.take(180))
                .putInt("progress", progress.coerceIn(0, 100)).apply()
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, KobraStatusWidget::class.java)
            manager.getAppWidgetIds(component).forEach { updateOne(context, manager, it) }
        }

        private fun updateOne(context: Context, manager: AppWidgetManager, id: Int) {
            val prefs = context.getSharedPreferences("widget_state", Context.MODE_PRIVATE)
            val status = prefs.getString("status", "Ouvre Kobra X Remote pour actualiser.") ?: "État indisponible"
            val progress = prefs.getInt("progress", 0).coerceIn(0, 100)
            val views = RemoteViews(context.packageName, R.layout.widget_kobra_status)
            views.setTextViewText(R.id.widget_status, status)
            views.setProgressBar(R.id.widget_progress, 100, progress, false)
            val intent = Intent(context, MainActivity::class.java)
            val pending = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.widget_root, pending)
            manager.updateAppWidget(id, views)
        }
    }
}