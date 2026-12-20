/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.host

import dev.zacsweers.metro.Inject
import io.element.android.features.homescreenwidget.impl.data.HomeScreenWidgetConfig
import io.element.android.features.homescreenwidget.impl.data.RoomWidgetsRepository
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.matrix.api.MatrixClientProvider
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrix.api.widget.MatrixWidgetDriver
import io.element.android.libraries.matrix.api.widget.MatrixWidgetSettings
import java.util.Locale

/**
 * Everything needed to show a Matrix widget in a WebView.
 */
data class LoadedMatrixWidget(
    val url: String,
    val driver: MatrixWidgetDriver,
    val hostActions: HostWidgetActions,
)

/**
 * Resolves the widget a home screen widget points to, and prepares its URL and driver.
 */
@Inject
class MatrixWidgetLoader(
    private val matrixClientProvider: MatrixClientProvider,
    private val roomWidgetsRepository: RoomWidgetsRepository,
) {
    suspend fun load(
        config: HomeScreenWidgetConfig,
        isDarkTheme: Boolean,
        capabilitiesApprover: WidgetCapabilitiesApprover,
    ): Result<LoadedMatrixWidget> = runCatchingExceptions {
        val client = matrixClientProvider.getOrRestore(SessionId(config.sessionId)).getOrThrow()
        val roomId = RoomId(config.roomId)
        val room = client.getJoinedRoom(roomId) ?: error("Room ${config.roomId} not found")
        val widget = roomWidgetsRepository.getWidget(client, roomId, config.widgetId).getOrThrow()
        val settings = MatrixWidgetSettings(
            id = widget.id,
            initAfterContentLoad = !widget.waitForIframeLoad,
            rawUrl = widget.rawUrlForSdk(),
        )
        val url = room.generateWidgetWebViewUrl(
            widgetSettings = settings,
            clientId = CLIENT_ID,
            languageTag = Locale.getDefault().toLanguageTag(),
            theme = if (isDarkTheme) "dark" else "light",
        ).getOrThrow()
        val driver = room.getWidgetDriver(settings, capabilitiesApprover).getOrThrow()
        LoadedMatrixWidget(url = url, driver = driver, hostActions = HostWidgetActions(client, capabilitiesApprover.hostCapabilities))
    }

    private companion object {
        const val CLIENT_ID = "io.element.android.x"
    }
}
