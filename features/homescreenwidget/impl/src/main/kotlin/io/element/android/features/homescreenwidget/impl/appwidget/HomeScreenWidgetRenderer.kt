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
import android.graphics.Bitmap
import android.os.Build
import android.util.SizeF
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
        val config = store.getConfig(appWidgetId)
        if (config == null) {
            val views = RemoteViews(context.packageName, R.layout.home_screen_widget)
            views.setTextViewText(R.id.home_screen_widget_placeholder, context.getString(R.string.screen_home_screen_widget_not_configured))
            views.setViewVisibility(R.id.home_screen_widget_refresh, View.GONE)
            appWidgetManager.updateAppWidget(appWidgetId, views)
            return
        }
        val snapshot = snapshotStore.load(appWidgetId)
        appWidgetManager.updateAppWidget(appWidgetId, sizedViews(appWidgetId, config, snapshot))
    }

    /**
     * The widget as the launcher should draw it. From Android 12 the launcher is handed one for a cell with room for a
     * heading and one for a cell without, and picks between them itself as the widget is resized.
     */
    private fun sizedViews(appWidgetId: Int, config: HomeScreenWidgetConfig, snapshot: Bitmap?): RemoteViews {
        val full = views(R.layout.home_screen_widget, appWidgetId, config, snapshot)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return full
        val compact = views(R.layout.home_screen_widget_compact, appWidgetId, config, snapshot)
        return RemoteViews(
            mapOf(
                SizeF(COMPACT_WIDTH_DP, COMPACT_HEIGHT_DP) to compact,
                SizeF(FULL_WIDTH_DP, FULL_HEIGHT_DP) to full,
            )
        )
    }

    private fun views(layoutId: Int, appWidgetId: Int, config: HomeScreenWidgetConfig, snapshot: Bitmap?): RemoteViews {
        val views = RemoteViews(context.packageName, layoutId)
        views.setTextViewText(R.id.home_screen_widget_title, config.widgetName)
        if (layoutId == R.layout.home_screen_widget) {
            views.setTextViewText(R.id.home_screen_widget_subtitle, config.roomName)
            views.setOnClickPendingIntent(R.id.home_screen_widget_refresh, refreshPendingIntent(appWidgetId))
        } else {
            // In a small cell the name lies over the picture, so it is there only until there is a picture to show
            views.setViewVisibility(R.id.home_screen_widget_title, if (snapshot == null) View.VISIBLE else View.GONE)
        }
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
        return views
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

    private companion object {
        // The smallest cell a widget can be put in, and the smallest one with room for a heading above the picture
        const val COMPACT_WIDTH_DP = 110f
        const val COMPACT_HEIGHT_DP = 80f
        const val FULL_WIDTH_DP = 180f
        const val FULL_HEIGHT_DP = 130f
    }
}
