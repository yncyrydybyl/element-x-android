/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.di

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import io.element.android.features.homescreenwidget.impl.appwidget.MatrixHomeScreenWidgetProvider
import io.element.android.features.homescreenwidget.impl.ui.HomeScreenWidgetConfigureActivity
import io.element.android.features.homescreenwidget.impl.ui.MatrixWidgetActivity

@ContributesTo(AppScope::class)
interface HomeScreenWidgetBindings {
    fun inject(provider: MatrixHomeScreenWidgetProvider)
    fun inject(activity: HomeScreenWidgetConfigureActivity)
    fun inject(activity: MatrixWidgetActivity)
}
