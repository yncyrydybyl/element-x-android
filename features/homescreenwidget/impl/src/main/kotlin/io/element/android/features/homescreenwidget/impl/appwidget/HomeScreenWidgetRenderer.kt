/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.appwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import dev.zacsweers.metro.Inject
import io.element.android.features.homescreenwidget.impl.R
import io.element.android.features.homescreenwidget.impl.data.HomeScreenWidgetConfig
import io.element.android.features.homescreenwidget.impl.data.HomeScreenWidgetStore
import io.element.android.features.homescreenwidget.impl.data.WidgetSnapshotStore
import io.element.android.features.homescreenwidget.impl.ui.MatrixWidgetActivity
import io.element.android.libraries.di.annotations.ApplicationContext

/**
 * Draws home screen widgets from their stored configuration and latest snapshot.
 */
@Inject
class HomeScreenWidgetRenderer(
    @ApplicationContext private val context: Context,
    private val store: HomeScreenWidgetStore,
    private val snapshotStore: WidgetSnapshotStore,
) {
    private val appWidgetManager: AppWidgetManager get() = AppWidgetManager.getInstance(context)

    fun render(appWidgetIds: Collection<Int>) {
        appWidgetIds.forEach(::render)
    }

    fun render(appWidgetId: Int) {
        val views = RemoteViews(context.packageName, R.layout.home_screen_widget)
        val config = store.getConfig(appWidgetId)
        if (config == null) {
            views.setTextViewText(R.id.home_screen_widget_placeholder, context.getString(R.string.screen_home_screen_widget_not_configured))
            views.setViewVisibility(R.id.home_screen_widget_refresh, View.GONE)
            appWidgetManager.updateAppWidget(appWidgetId, views)
            return
        }
        views.setTextViewText(R.id.home_screen_widget_title, config.widgetName)
        views.setTextViewText(R.id.home_screen_widget_subtitle, config.roomName)
        val snapshot = snapshotStore.load(appWidgetId)
        if (snapshot != null) {
            views.setImageViewBitmap(R.id.home_screen_widget_snapshot, snapshot)
            // The picture keeps its proportions, and whatever room is left beside it takes the widget's own
            // background colour, so a widget that has just been resized shows no band of black until it is drawn again
            views.setInt(R.id.home_screen_widget_snapshot, "setBackgroundColor", snapshot.getPixel(0, 0))
            views.setViewVisibility(R.id.home_screen_widget_snapshot, View.VISIBLE)
            views.setViewVisibility(R.id.home_screen_widget_placeholder, View.GONE)
        } else {
            views.setViewVisibility(R.id.home_screen_widget_snapshot, View.GONE)
            views.setViewVisibility(R.id.home_screen_widget_placeholder, View.VISIBLE)
        }
        views.setOnClickPendingIntent(R.id.home_screen_widget_root, openPendingIntent(appWidgetId))
        views.setOnClickPendingIntent(R.id.home_screen_widget_refresh, refreshPendingIntent(appWidgetId))
        appWidgetManager.updateAppWidget(appWidgetId, views)
    }

    /** What the launcher shows while it asks whether to put this widget on the home screen. */
    fun preview(config: HomeScreenWidgetConfig): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.home_screen_widget)
        views.setTextViewText(R.id.home_screen_widget_title, config.widgetName)
        views.setTextViewText(R.id.home_screen_widget_subtitle, config.roomName)
        views.setViewVisibility(R.id.home_screen_widget_refresh, View.GONE)
        views.setViewVisibility(R.id.home_screen_widget_snapshot, View.GONE)
        views.setViewVisibility(R.id.home_screen_widget_placeholder, View.VISIBLE)
        return views
    }

    private fun openPendingIntent(appWidgetId: Int): PendingIntent {
        val intent = MatrixWidgetActivity.newIntent(context, appWidgetId)
        return PendingIntent.getActivity(
            context,
            appWidgetId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun refreshPendingIntent(appWidgetId: Int): PendingIntent {
        val intent = Intent(context, MatrixHomeScreenWidgetProvider::class.java)
            .setAction(MatrixHomeScreenWidgetProvider.ACTION_REFRESH)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        return PendingIntent.getBroadcast(
            context,
            appWidgetId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
