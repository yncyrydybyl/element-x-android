/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.data

import android.content.Context
import androidx.core.content.edit
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.di.annotations.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What a home screen widget shows: one Matrix widget of one room, seen from one session.
 */
@Serializable
data class HomeScreenWidgetConfig(
    val sessionId: String,
    val roomId: String,
    val widgetId: String,
    val widgetName: String,
    val roomName: String,
    val snapshotTimestamp: Long? = null,
) {
    /** Identifies the Matrix widget, regardless of how many home screen widgets show it. */
    val widgetKey: String get() = "$sessionId|$roomId|$widgetId"
}

/**
 * Persists the configuration of home screen widgets, and the widget capabilities the user approved.
 */
@SingleIn(AppScope::class)
@Inject
class HomeScreenWidgetStore(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("matrix_home_screen_widgets", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun getConfig(appWidgetId: Int): HomeScreenWidgetConfig? {
        val raw = prefs.getString(configKey(appWidgetId), null) ?: return null
        return runCatchingExceptions { json.decodeFromString<HomeScreenWidgetConfig>(raw) }.getOrNull()
    }

    fun setConfig(appWidgetId: Int, config: HomeScreenWidgetConfig) {
        prefs.edit { putString(configKey(appWidgetId), json.encodeToString(config)) }
    }

    fun removeConfig(appWidgetId: Int) {
        prefs.edit { remove(configKey(appWidgetId)) }
    }

    /** The ids of the home screen widgets that show the Matrix widget identified by [widgetKey]. */
    fun appWidgetIdsFor(widgetKey: String): List<Int> {
        return prefs.all.keys
            .filter { it.startsWith(CONFIG_PREFIX) }
            .mapNotNull { it.removePrefix(CONFIG_PREFIX).toIntOrNull() }
            .filter { getConfig(it)?.widgetKey == widgetKey }
    }

    fun isApproved(widgetKey: String, capabilitiesFingerprint: String): Boolean {
        return prefs.getString(approvalKey(widgetKey), null) == capabilitiesFingerprint
    }

    fun setApproved(widgetKey: String, capabilitiesFingerprint: String) {
        prefs.edit { putString(approvalKey(widgetKey), capabilitiesFingerprint) }
    }

    private fun configKey(appWidgetId: Int) = "$CONFIG_PREFIX$appWidgetId"
    private fun approvalKey(widgetKey: String) = "approved_capabilities_$widgetKey"

    private companion object {
        const val CONFIG_PREFIX = "config_"
    }
}
