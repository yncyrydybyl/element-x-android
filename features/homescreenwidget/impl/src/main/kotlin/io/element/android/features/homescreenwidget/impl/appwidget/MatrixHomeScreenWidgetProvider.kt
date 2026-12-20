/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.appwidget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import dev.zacsweers.metro.Inject
import io.element.android.features.homescreenwidget.impl.data.HomeScreenWidgetConfig
import io.element.android.features.homescreenwidget.impl.data.HomeScreenWidgetStore
import io.element.android.features.homescreenwidget.impl.data.WidgetSnapshotStore
import io.element.android.features.homescreenwidget.impl.di.HomeScreenWidgetBindings
import io.element.android.features.homescreenwidget.impl.snapshot.WidgetSnapshotScheduler
import io.element.android.libraries.architecture.bindings
import io.element.android.libraries.core.data.tryOrNull
import kotlinx.serialization.json.Json

/**
 * The home screen widget that shows a Matrix widget of a room.
 *
 * Android home screen widgets cannot host a WebView, so it shows the latest picture of the Matrix widget,
 * refreshed periodically and on demand, and opens the live widget when tapped.
 */
class MatrixHomeScreenWidgetProvider : AppWidgetProvider() {
    @Inject lateinit var store: HomeScreenWidgetStore
    @Inject lateinit var snapshotStore: WidgetSnapshotStore
    @Inject lateinit var renderer: HomeScreenWidgetRenderer
    @Inject lateinit var snapshotScheduler: WidgetSnapshotScheduler

    override fun onReceive(context: Context, intent: Intent) {
        context.bindings<HomeScreenWidgetBindings>().inject(this)
        if (intent.action == ACTION_REFRESH) {
            val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                snapshotScheduler.refresh(listOf(appWidgetId))
            }
            return
        }
        if (intent.action == ACTION_PINNED) {
            onPinned(intent)
            return
        }
        super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        renderer.render(appWidgetIds.toList())
        snapshotScheduler.refresh(appWidgetIds.filter { store.getConfig(it) != null })
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        // The widget was resized: draw it again at once with what we have, and take a picture of the new shape
        renderer.render(appWidgetId)
        if (store.getConfig(appWidgetId) != null) {
            snapshotScheduler.refresh(listOf(appWidgetId))
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach {
            store.removeConfig(it)
            snapshotStore.delete(it)
        }
    }

    private fun onPinned(intent: Intent) {
        val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val config = intent.getStringExtra(EXTRA_CONFIG)?.let { tryOrNull { Json.decodeFromString<HomeScreenWidgetConfig>(it) } }
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID || config == null) return
        store.setConfig(appWidgetId, config)
        renderer.render(appWidgetId)
        snapshotScheduler.refresh(listOf(appWidgetId))
    }

    companion object {
        const val ACTION_REFRESH = "io.element.android.features.homescreenwidget.REFRESH"
        const val ACTION_PINNED = "io.element.android.features.homescreenwidget.PINNED"
        const val EXTRA_CONFIG = "matrix_widget_config"
    }
}
