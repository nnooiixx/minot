package fr.minot.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import fr.minot.Quick
import fr.minot.R
import fr.minot.quickIntent
import fr.minot.ui.Mood
import fr.minot.ui.face
import fr.minot.ui.rowsBitmap

/** Le widget n’affiche aucun extrait de discussion : il reste visible sur l’écran d’accueil. */
class MinotWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = ids.forEach { manager.updateAppWidget(it, views(context)) }

    companion object {
        internal fun views(context: Context) = RemoteViews(context.packageName, R.layout.widget_minot).apply {
            setImageViewBitmap(R.id.widget_mascot, rowsBitmap(face(Mood.HAPPY), 144))
            mapOf(R.id.widget_field to Quick.CHAT, R.id.widget_mascot to Quick.CHAT, R.id.widget_voice to Quick.VOICE, R.id.widget_photo to Quick.PHOTO).forEach { (view, kind) ->
                setOnClickPendingIntent(view, PendingIntent.getActivity(context, kind.ordinal, quickIntent(context, kind), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            }
        }
    }
}
