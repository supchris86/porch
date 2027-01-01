package com.williamsfyi.porch

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews

/** Upcoming deliveries on the home screen: the soonest four on the way, coloured by status, with the day counter. */
object Widgets {
    private val rows = listOf(
        Row(R.id.row0, R.id.dot0, R.id.title0, R.id.status0, R.id.day0),
        Row(R.id.row1, R.id.dot1, R.id.title1, R.id.status1, R.id.day1),
        Row(R.id.row2, R.id.dot2, R.id.title2, R.id.status2, R.id.day2),
        Row(R.id.row3, R.id.dot3, R.id.title3, R.id.status3, R.id.day3),
    )
    private data class Row(val row: Int, val dot: Int, val title: Int, val status: Int, val day: Int)

    /** On the way, the ones arriving soonest (out for delivery, then by ETA; problems near the top). */
    fun upcoming(list: List<Pkg>) = list.filter { !it.archived && !it.delivered }.sortedWith(
        compareBy<Pkg>({ when (it.status) { "out_for_delivery" -> 0; "exception" -> 1; else -> 2 } }, { it.eta ?: Long.MAX_VALUE }, { -it.updated }),
    )

    fun statusArgb(status: String) = when (status) {
        "delivered" -> 0xFF3B9A5B; "out_for_delivery" -> 0xFFE8743B; "exception" -> 0xFFD0453A; "ordered" -> 0xFF8A7767; else -> 0xFF3C7DD9
    }.toInt()

    fun update(ctx: Context) {
        val mgr = AppWidgetManager.getInstance(ctx)
        val ids = runCatching { mgr.getAppWidgetIds(ComponentName(ctx, UpcomingWidget::class.java)) }.getOrNull() ?: return
        if (ids.isEmpty()) return
        val views = build(ctx)
        ids.forEach { mgr.updateAppWidget(it, views) }
    }

    private fun build(ctx: Context): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_upcoming)
        val list = upcoming(Packages.list.value)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        v.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags))
        v.setOnClickPendingIntent(R.id.add, PendingIntent.getActivity(ctx, 1,
            Intent(ctx, MainActivity::class.java).setAction(MainActivity.ACTION_ADD).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags))
        val today = list.count { it.arrivingToday }
        v.setTextViewText(R.id.heading, when {
            list.isEmpty() -> "Porch"
            today > 0 -> "$today arriving today"
            else -> "${list.size} on the way"
        })
        v.setViewVisibility(R.id.empty, if (list.isEmpty()) View.VISIBLE else View.GONE)
        if (Accounts.account.value == null) v.setTextViewText(R.id.empty, "Open Porch to sign in")
        rows.forEachIndexed { i, r ->
            val p = list.getOrNull(i)
            v.setViewVisibility(r.row, if (p == null) View.GONE else View.VISIBLE)
            if (p == null) return@forEachIndexed
            val color = statusArgb(p.status)
            v.setInt(r.dot, "setColorFilter", color)
            v.setTextViewText(r.title, p.title)
            v.setTextViewText(r.status, statusLine(p))
            v.setTextColor(r.status, color)
            v.setTextViewText(r.day, dayLabel(p) ?: "")
            v.setOnClickPendingIntent(r.row, PendingIntent.getActivity(ctx, 10 + p.id.hashCode(),
                Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_PACKAGE, p.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags))
        }
        return v
    }
}

class UpcomingWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        Widgets.update(context)
        if (Accounts.account.value != null) Packages.checkSoon(context)
    }
}
