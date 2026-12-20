/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.appwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.os.bundleOf
import dev.zacsweers.metro.Inject
import io.element.android.features.homescreenwidget.impl.data.HomeScreenWidgetConfig
import io.element.android.libraries.di.annotations.ApplicationContext
import kotlinx.serialization.json.Json

/**
 * Asks the launcher to add a home screen widget showing a given Matrix widget, without going through the widget picker.
 */
@Inject
class HomeScreenWidgetPinner(
    @ApplicationContext private val context: Context,
    private val renderer: HomeScreenWidgetRenderer,
) {
    fun isSupported(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            AppWidgetManager.getInstance(context).isRequestPinAppWidgetSupported
    }

    /**
     * @return true if the launcher will ask the user where to put the widget.
     */
    fun requestPin(config: HomeScreenWidgetConfig): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isSupported()) return false
        val intent = Intent(context, MatrixHomeScreenWidgetProvider::class.java)
            .setAction(MatrixHomeScreenWidgetProvider.ACTION_PINNED)
            .putExtra(MatrixHomeScreenWidgetProvider.EXTRA_CONFIG, Json.encodeToString(config))
        // Mutable, so the launcher can add the id of the new home screen widget to the explicit intent
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val callback = PendingIntent.getBroadcast(context, config.widgetKey.hashCode(), intent, flags)
        // Without this the launcher offers a nameless "Matrix widget"; with it, the widget and its room are named
        val extras = bundleOf(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW to renderer.preview(config))
        return AppWidgetManager.getInstance(context).requestPinAppWidget(
            ComponentName(context, MatrixHomeScreenWidgetProvider::class.java),
            extras,
            callback,
        )
    }
}
