/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.snapshot

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import dev.zacsweers.metro.Inject
import io.element.android.libraries.di.annotations.ApplicationContext

/**
 * Schedules refreshing the pictures of home screen widgets in the background.
 */
@Inject
class WidgetSnapshotScheduler(
    @ApplicationContext private val context: Context,
) {
    fun refresh(appWidgetIds: List<Int>) {
        appWidgetIds.forEach { appWidgetId ->
            val request = OneTimeWorkRequestBuilder<WidgetSnapshotWorker>()
                .setInputData(workDataOf(WidgetSnapshotWorker.APP_WIDGET_ID to appWidgetId))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "home_screen_widget_snapshot_$appWidgetId",
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }
}
