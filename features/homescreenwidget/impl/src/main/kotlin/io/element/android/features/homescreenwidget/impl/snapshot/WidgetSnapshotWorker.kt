/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.snapshot

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.binding
import io.element.android.features.homescreenwidget.impl.appwidget.HomeScreenWidgetRenderer
import io.element.android.features.homescreenwidget.impl.data.HomeScreenWidgetStore
import io.element.android.features.homescreenwidget.impl.data.WidgetSnapshotStore
import io.element.android.features.homescreenwidget.impl.host.MatrixWidgetLoader
import io.element.android.features.homescreenwidget.impl.host.StoredCapabilitiesApprover
import io.element.android.features.lockscreen.api.LockScreenService
import io.element.android.libraries.di.annotations.ApplicationContext
import io.element.android.libraries.workmanager.api.di.MetroWorkerFactory
import io.element.android.libraries.workmanager.api.di.WorkerKey
import kotlinx.coroutines.flow.first
import timber.log.Timber

/**
 * Renders the Matrix widget of a home screen widget off screen and stores a picture of it.
 */
@AssistedInject
class WidgetSnapshotWorker(
    @Assisted params: WorkerParameters,
    @ApplicationContext private val context: Context,
    private val store: HomeScreenWidgetStore,
    private val snapshotStore: WidgetSnapshotStore,
    private val renderer: HomeScreenWidgetRenderer,
    private val loader: MatrixWidgetLoader,
    private val lockScreenService: LockScreenService,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val appWidgetId = inputData.getInt(APP_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val config = store.getConfig(appWidgetId) ?: return Result.success()
        if (lockScreenService.isPinSetup().first()) {
            // Do not put fresh content on the home screen while the app is protected by a PIN code.
            Timber.d("Skipping home screen widget refresh, a PIN code is set")
            return Result.success()
        }
        val isDarkTheme = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val loaded = loader.load(
            config = config,
            isDarkTheme = isDarkTheme,
            capabilitiesApprover = StoredCapabilitiesApprover(store, config.widgetKey),
        ).getOrElse {
            Timber.e(it, "Failed to load widget ${config.widgetId} of ${config.roomId}")
            return if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        }
        val (widthPx, heightPx) = widgetSizePx(appWidgetId)
        val bitmap = OffscreenWidgetRenderer(context).render(loaded, widthPx, heightPx)
            ?: return if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        snapshotStore.save(appWidgetId, bitmap)
        store.setConfig(appWidgetId, config.copy(snapshotTimestamp = System.currentTimeMillis()))
        renderer.render(appWidgetId)
        return Result.success()
    }

    private fun widgetSizePx(appWidgetId: Int): Pair<Int, Int> {
        val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId)
        val density = context.resources.displayMetrics.density
        // The home screen keeps two sizes for a widget, one for each way the phone is held, and gives the narrower
        // width with the taller height. Taking the widest with the tallest would describe a shape it never has, and
        // the picture would be drawn to the wrong proportions and come out with a band of nothing beside it.
        val portrait = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        val widthKey = if (portrait) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH
        val heightKey = if (portrait) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT
        val widthDp = options.getInt(widthKey).takeIf { it > 0 } ?: DEFAULT_WIDTH_DP
        // Remove the header of the home screen widget
        val heightDp = (options.getInt(heightKey).takeIf { it > 0 } ?: DEFAULT_HEIGHT_DP) - HEADER_HEIGHT_DP
        return (widthDp * density).toInt() to (heightDp.coerceAtLeast(MIN_HEIGHT_DP) * density).toInt()
    }

    @ContributesIntoMap(AppScope::class, binding = binding<MetroWorkerFactory.WorkerInstanceFactory<*>>())
    @WorkerKey(WidgetSnapshotWorker::class)
    @AssistedFactory
    interface Factory : MetroWorkerFactory.WorkerInstanceFactory<WidgetSnapshotWorker>

    companion object {
        const val APP_WIDGET_ID = "app_widget_id"
        private const val MAX_ATTEMPTS = 3
        private const val DEFAULT_WIDTH_DP = 320
        private const val DEFAULT_HEIGHT_DP = 220
        private const val HEADER_HEIGHT_DP = 40
        private const val MIN_HEIGHT_DP = 60
    }
}
