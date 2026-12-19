/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.ui

import android.webkit.WebView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.homescreenwidget.impl.R
import io.element.android.features.homescreenwidget.impl.host.LoadedMatrixWidget
import io.element.android.libraries.architecture.AsyncData
import io.element.android.libraries.designsystem.components.button.BackButton
import io.element.android.libraries.designsystem.components.dialogs.ConfirmationDialog
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.CircularProgressIndicator
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconButton
import io.element.android.libraries.designsystem.theme.components.Scaffold
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TopAppBar
import io.element.android.libraries.matrix.api.widget.MatrixWidgetCapabilities

@Composable
fun MatrixWidgetView(
    title: String,
    subtitle: String,
    widgetState: AsyncData<LoadedMatrixWidget>,
    pendingCapabilities: MatrixWidgetCapabilities?,
    onCapabilitiesAnswer: (Boolean) -> Unit,
    onCreateWebView: (WebView, LoadedMatrixWidget) -> Unit,
    onReload: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(text = title, style = ElementTheme.typography.fontBodyLgMedium, maxLines = 1)
                        Text(
                            text = subtitle,
                            style = ElementTheme.typography.fontBodySmRegular,
                            color = ElementTheme.colors.textSecondary,
                            maxLines = 1,
                        )
                    }
                },
                navigationIcon = { BackButton(onClick = onBack) },
                actions = {
                    IconButton(onClick = onReload) {
                        Icon(imageVector = CompoundIcons.Restart(), contentDescription = stringResource(R.string.screen_home_screen_widget_refresh))
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            when (widgetState) {
                is AsyncData.Success -> key(widgetState.data) {
                    if (LocalInspectionMode.current) {
                        Text("WebView - can't be previewed")
                    } else {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { context -> WebView(context).also { onCreateWebView(it, widgetState.data) } },
                            onRelease = { it.destroy() },
                        )
                    }
                }
                is AsyncData.Failure -> Text(
                    text = stringResource(R.string.screen_home_screen_widget_load_error),
                    modifier = Modifier.padding(24.dp),
                    textAlign = TextAlign.Center,
                    color = ElementTheme.colors.textSecondary,
                )
                is AsyncData.Loading, AsyncData.Uninitialized -> CircularProgressIndicator()
            }
        }
    }
    if (pendingCapabilities != null) {
        CapabilitiesDialog(
            widgetName = title,
            capabilities = pendingCapabilities,
            onAnswer = onCapabilitiesAnswer,
        )
    }
}

@Composable
private fun CapabilitiesDialog(
    widgetName: String,
    capabilities: MatrixWidgetCapabilities,
    onAnswer: (Boolean) -> Unit,
) {
    val lines = buildList {
        add(stringResource(R.string.screen_home_screen_widget_capabilities_intro, widgetName))
        if (capabilities.read.isNotEmpty()) {
            add("• " + stringResource(R.string.screen_home_screen_widget_capabilities_read, capabilities.read.joinToString()))
        }
        if (capabilities.send.isNotEmpty()) {
            add("• " + stringResource(R.string.screen_home_screen_widget_capabilities_send, capabilities.send.joinToString()))
        }
        if (capabilities.sendDelayedEvent || capabilities.updateDelayedEvent) {
            add("• " + stringResource(R.string.screen_home_screen_widget_capabilities_delayed))
        }
        if (capabilities.downloadFiles) {
            add("• " + stringResource(R.string.screen_home_screen_widget_capabilities_download))
        }
    }
    ConfirmationDialog(
        title = stringResource(R.string.screen_home_screen_widget_capabilities_title),
        content = lines.joinToString(separator = "\n"),
        submitText = stringResource(R.string.screen_home_screen_widget_capabilities_allow),
        cancelText = stringResource(R.string.screen_home_screen_widget_capabilities_deny),
        onSubmitClick = { onAnswer(true) },
        onDismiss = { onAnswer(false) },
    )
}

@PreviewsDayNight
@Composable
internal fun MatrixWidgetViewLoadingPreview() = ElementPreview {
    MatrixWidgetView(
        title = "Team dashboard",
        subtitle = "Engineering",
        widgetState = AsyncData.Loading(),
        pendingCapabilities = null,
        onCapabilitiesAnswer = {},
        onCreateWebView = { _, _ -> },
        onReload = {},
        onBack = {},
    )
}

@PreviewsDayNight
@Composable
internal fun MatrixWidgetViewErrorPreview() = ElementPreview {
    MatrixWidgetView(
        title = "Team dashboard",
        subtitle = "Engineering",
        widgetState = AsyncData.Failure(Exception("boom")),
        pendingCapabilities = null,
        onCapabilitiesAnswer = {},
        onCreateWebView = { _, _ -> },
        onReload = {},
        onBack = {},
    )
}

@PreviewsDayNight
@Composable
internal fun MatrixWidgetViewCapabilitiesPreview() = ElementPreview {
    MatrixWidgetView(
        title = "Team dashboard",
        subtitle = "Engineering",
        widgetState = AsyncData.Loading(),
        pendingCapabilities = MatrixWidgetCapabilities(
            read = listOf("m.room.message#m.text", "m.room.member"),
            send = listOf("m.room.message#m.text"),
            requiresClient = true,
            sendDelayedEvent = false,
            updateDelayedEvent = false,
            downloadFiles = true,
        ),
        onCapabilitiesAnswer = {},
        onCreateWebView = { _, _ -> },
        onReload = {},
        onBack = {},
    )
}
