/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.room

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.features.homescreenwidget.impl.appwidget.HomeScreenWidgetPinner
import io.element.android.features.homescreenwidget.impl.data.HomeScreenWidgetConfig
import io.element.android.features.homescreenwidget.impl.shortcut.WidgetShortcutManager
import io.element.android.features.homescreenwidget.impl.shortcut.WidgetShortcutTarget
import io.element.android.features.homescreenwidget.impl.ui.MatrixWidgetActivity
import io.element.android.libraries.di.annotations.ApplicationContext

/**
 * What can be done with a widget of a room from inside the app.
 */
interface RoomWidgetActions {
    fun open(config: HomeScreenWidgetConfig)
    fun canAddToHomeScreen(): Boolean
    fun addToHomeScreen(config: HomeScreenWidgetConfig)
    fun canAddAppIcon(): Boolean
    suspend fun addAppIcon(target: WidgetShortcutTarget)
    suspend fun syncShortcuts(sessionId: String, roomId: String, targets: List<WidgetShortcutTarget>)
}

@ContributesBinding(AppScope::class)
class DefaultRoomWidgetActions(
    @ApplicationContext private val context: Context,
    private val pinner: HomeScreenWidgetPinner,
    private val shortcutManager: WidgetShortcutManager,
) : RoomWidgetActions {
    override fun open(config: HomeScreenWidgetConfig) {
        context.startActivity(MatrixWidgetActivity.newIntent(context, config))
    }

    override fun canAddToHomeScreen(): Boolean = pinner.isSupported()

    override fun addToHomeScreen(config: HomeScreenWidgetConfig) {
        pinner.requestPin(config)
    }

    override fun canAddAppIcon(): Boolean = shortcutManager.isPinSupported()

    override suspend fun addAppIcon(target: WidgetShortcutTarget) {
        shortcutManager.requestPin(target)
    }

    override suspend fun syncShortcuts(sessionId: String, roomId: String, targets: List<WidgetShortcutTarget>) {
        shortcutManager.sync(sessionId, roomId, targets)
    }
}
