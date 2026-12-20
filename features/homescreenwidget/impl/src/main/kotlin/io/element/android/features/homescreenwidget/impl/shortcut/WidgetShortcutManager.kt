/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.shortcut

import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import androidx.core.content.edit
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.element.android.features.homescreenwidget.impl.R
import io.element.android.features.homescreenwidget.impl.data.HomeScreenWidgetConfig
import io.element.android.features.homescreenwidget.impl.ui.MatrixWidgetActivity
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.di.annotations.ApplicationContext
import timber.log.Timber
import java.security.MessageDigest

/**
 * A widget of a room, as a launcher shortcut.
 */
data class WidgetShortcutTarget(
    val config: HomeScreenWidgetConfig,
    val url: String,
)

/**
 * Lets a Matrix widget appear like an app: an icon on the home screen, and a shortcut on the app icon for the recently used widgets.
 * The conversation shortcuts of the app share the same launcher slots, so only a few widgets are kept there.
 */
@SingleIn(AppScope::class)
@Inject
class WidgetShortcutManager(
    @ApplicationContext private val context: Context,
    private val iconProvider: WidgetIconProvider,
) {
    private val preferences by lazy { context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE) }

    fun isPinSupported(): Boolean = ShortcutManagerCompat.isRequestPinShortcutSupported(context)

    /** Asks the launcher to add an icon for the widget to the home screen. The user confirms it. */
    suspend fun requestPin(target: WidgetShortcutTarget) {
        val shortcut = build(target)
        runCatchingExceptions { ShortcutManagerCompat.requestPinShortcut(context, shortcut, null) }
            .onFailure { Timber.e(it, "Failed to pin a shortcut for widget ${target.config.widgetId}") }
    }

    /** Lists the widget in the recently used widgets of the app icon. */
    suspend fun reportOpened(target: WidgetShortcutTarget, icon: WidgetIcon) {
        val shortcut = build(target, icon)
        runCatchingExceptions {
            ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
            val recent = listOf(shortcut.id) + recentIds().filter { it != shortcut.id }
            val evicted = recent.drop(MAX_RECENT_WIDGETS)
            if (evicted.isNotEmpty()) {
                ShortcutManagerCompat.removeDynamicShortcuts(context, evicted)
            }
            saveRecentIds(recent.take(MAX_RECENT_WIDGETS))
        }.onFailure { Timber.e(it, "Failed to add a shortcut for widget ${target.config.widgetId}") }
    }

    /**
     * Keeps the shortcuts of the widgets of a room up to date: renamed, removed from the room, or back in it.
     */
    suspend fun sync(sessionId: String, roomId: String, targets: List<WidgetShortcutTarget>) {
        runCatchingExceptions {
            val existing = ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED or ShortcutManagerCompat.FLAG_MATCH_DYNAMIC)
                .filter { it.id.startsWith(ID_PREFIX) && it.extras?.getString(KEY_SESSION_ID) == sessionId && it.extras?.getString(KEY_ROOM_ID) == roomId }
                .distinctBy { it.id }
            if (existing.isEmpty()) return@runCatchingExceptions
            val targetsById = targets.associateBy { shortcutId(it.config.widgetKey) }
            val removed = existing.filter { it.id !in targetsById && it.isEnabled }.map { it.id }
            if (removed.isNotEmpty()) {
                ShortcutManagerCompat.disableShortcuts(context, removed, context.getString(R.string.screen_widget_shortcut_removed))
                saveRecentIds(recentIds() - removed.toSet())
            }
            val changed = existing.mapNotNull { shortcut ->
                val target = targetsById[shortcut.id] ?: return@mapNotNull null
                val isRenamed = shortcut.shortLabel.toString() != shortLabel(target.config) ||
                    shortcut.extras?.getString(KEY_ROOM_NAME) != target.config.roomName
                if (isRenamed || !shortcut.isEnabled) build(target) to shortcut.isEnabled else null
            }
            changed.filterNot { it.second }.map { it.first }.takeIf { it.isNotEmpty() }?.let { ShortcutManagerCompat.enableShortcuts(context, it) }
            changed.map { it.first }.takeIf { it.isNotEmpty() }?.let { ShortcutManagerCompat.updateShortcuts(context, it) }
        }.onFailure { Timber.e(it, "Failed to update the widget shortcuts of $roomId") }
    }

    private suspend fun build(target: WidgetShortcutTarget, icon: WidgetIcon? = null): ShortcutInfoCompat {
        val config = target.config
        val widgetIcon = icon ?: iconProvider.getIcon(config.widgetKey, config.widgetName, target.url)
        return ShortcutInfoCompat.Builder(context, shortcutId(config.widgetKey))
            .setShortLabel(shortLabel(config))
            .setLongLabel(context.getString(R.string.screen_widget_shortcut_long_label, shortLabel(config), config.roomName))
            .setIcon(IconCompat.createWithAdaptiveBitmap(widgetIcon.adaptiveBitmap))
            .setIntent(MatrixWidgetActivity.newIntent(context, config).setAction(Intent.ACTION_VIEW))
            .setExtras(
                PersistableBundle().apply {
                    putString(KEY_SESSION_ID, config.sessionId)
                    putString(KEY_ROOM_ID, config.roomId)
                    putString(KEY_ROOM_NAME, config.roomName)
                }
            )
            .build()
    }

    private fun shortLabel(config: HomeScreenWidgetConfig) = config.widgetName.ifBlank { config.widgetId }

    private fun recentIds(): List<String> = preferences.getString(KEY_RECENT, null)?.split(',')?.filter { it.isNotEmpty() }.orEmpty()

    private fun saveRecentIds(ids: List<String>) = preferences.edit { putString(KEY_RECENT, ids.joinToString(",")) }

    companion object {
        private const val ID_PREFIX = "matrixwidget-"
        private const val MAX_RECENT_WIDGETS = 2
        private const val PREFERENCES_NAME = "matrix_widget_shortcuts"
        private const val KEY_RECENT = "recent"
        private const val KEY_SESSION_ID = "session_id"
        private const val KEY_ROOM_ID = "room_id"
        private const val KEY_ROOM_NAME = "room_name"
        private const val HASH_LENGTH = 24

        fun shortcutId(widgetKey: String): String {
            val hash = MessageDigest.getInstance("SHA-256").digest(widgetKey.toByteArray()).joinToString("") { "%02x".format(it) }
            return ID_PREFIX + hash.take(HASH_LENGTH)
        }
    }
}
