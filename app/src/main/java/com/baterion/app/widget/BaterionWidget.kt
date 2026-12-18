package com.baterion.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.baterion.app.MainActivity
import com.baterion.app.R
import com.baterion.app.data.BatteryReader
import com.baterion.app.data.Repository
import com.baterion.app.domain.Calc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BaterionWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val scope = CoroutineScope(Dispatchers.IO)
        scope.launch {
            val snap = BatteryReader.read(context)
            val s = Repository(context).prefsStore.session.first()
            val detail = if (snap.charging) {
                "${snap.status} · ${snap.plugged} · ${Calc.fmt1(snap.tempC)} °C"
            } else {
                val used = (s.unplugLevel - snap.level).coerceAtLeast(0)
                "Pantalla ${Calc.fmtDuration(s.screenOnSec / 60)} · $used% usado · " +
                    "${Calc.fmt1(snap.tempC)} °C"
            }
            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_baterion)
                views.setTextViewText(R.id.widget_level, "${snap.level}%")
                views.setTextViewText(R.id.widget_detail, detail)
                val pending = PendingIntent.getActivity(
                    context, 0, Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                views.setOnClickPendingIntent(R.id.widget_root, pending)
                manager.updateAppWidget(id, views)
            }
        }
    }
}
