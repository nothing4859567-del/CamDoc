package com.example.docscan

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import android.widget.RemoteViews

private fun scanIntent(c: Context) = Intent(c, MainActivity::class.java)
    .setAction("com.example.docscan.SCAN")
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

private fun pending(c: Context) = PendingIntent.getActivity(c, 0, scanIntent(c),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

class ScanWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.widget_scan)
        views.setOnClickPendingIntent(R.id.widget_scan, pending(context))
        manager.updateAppWidget(ids, views)
    }
}

class ScanTile : TileService() {
    @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
    override fun onClick() {
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(pending(this))
        else startActivityAndCollapse(scanIntent(this))
    }
}
