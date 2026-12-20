/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.room

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.zacsweers.metro.ContributesBinding
import io.element.android.features.homescreenwidget.api.RoomWidgetsRenderer
import io.element.android.libraries.di.RoomScope

@ContributesBinding(RoomScope::class)
class DefaultRoomWidgetsRenderer(
    private val presenter: RoomWidgetsPresenter,
) : RoomWidgetsRenderer {
    @Composable
    override fun HeaderIndicator(modifier: Modifier) {
        RoomWidgetsHeaderIndicatorView(state = presenter.present(), modifier = modifier)
    }

    @Composable
    override fun SettingsItem(modifier: Modifier) {
        RoomWidgetsSettingsItemView(state = presenter.present(), modifier = modifier)
    }
}
