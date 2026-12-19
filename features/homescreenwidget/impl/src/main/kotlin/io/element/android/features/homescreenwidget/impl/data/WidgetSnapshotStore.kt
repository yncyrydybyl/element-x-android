/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import dev.zacsweers.metro.Inject
import io.element.android.libraries.di.annotations.ApplicationContext
import java.io.File

/**
 * Stores the latest picture of each home screen widget, in the app's private storage.
 */
@Inject
class WidgetSnapshotStore(
    @ApplicationContext private val context: Context,
) {
    private val directory: File get() = File(context.filesDir, "home_screen_widget_snapshots").apply { mkdirs() }

    fun save(appWidgetId: Int, bitmap: Bitmap) {
        // Keep the picture small: the launcher receives it through a binder transaction, which has a size limit.
        val scaled = if (bitmap.width > MAX_WIDTH_PX) {
            bitmap.scale(MAX_WIDTH_PX, bitmap.height * MAX_WIDTH_PX / bitmap.width)
        } else {
            bitmap
        }
        val target = file(appWidgetId)
        val temp = File(target.parentFile, "${target.name}.tmp")
        temp.outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
        temp.renameTo(target)
    }

    fun load(appWidgetId: Int): Bitmap? {
        val file = file(appWidgetId)
        return if (file.exists()) BitmapFactory.decodeFile(file.path) else null
    }

    fun delete(appWidgetId: Int) {
        file(appWidgetId).delete()
    }

    private fun file(appWidgetId: Int) = File(directory, "$appWidgetId.png")

    private companion object {
        const val MAX_WIDTH_PX = 720
    }
}
