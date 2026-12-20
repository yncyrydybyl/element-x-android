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
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.homescreenwidget.impl.R
import io.element.android.features.homescreenwidget.impl.host.LoadedMatrixWidget
import io.element.android.features.homescreenwidget.impl.host.WidgetCapabilityGroup
import io.element.android.features.homescreenwidget.impl.host.WidgetCapabilityKind
import io.element.android.features.homescreenwidget.impl.host.group
import io.element.android.libraries.architecture.AsyncData
import io.element.android.libraries.designsystem.components.button.BackButton
import io.element.android.libraries.designsystem.components.dialogs.ListOption
import io.element.android.libraries.designsystem.components.dialogs.MultipleSelectionDialog
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.CircularProgressIndicator
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconButton
import io.element.android.libraries.designsystem.theme.components.Scaffold
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TopAppBar
import io.element.android.libraries.matrix.api.widget.MatrixWidgetCapabilities
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

@Composable
fun MatrixWidgetView(
    title: String,
    subtitle: String,
    widgetState: AsyncData<LoadedMatrixWidget>,
    pendingCapabilities: ImmutableList<WidgetCapabilityGroup>?,
    onCapabilitiesAnswer: (Set<WidgetCapabilityKind>) -> Unit,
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
            groups = pendingCapabilities,
            onAnswer = onCapabilitiesAnswer,
        )
    }
}

@Composable
private fun CapabilitiesDialog(
    widgetName: String,
    groups: ImmutableList<WidgetCapabilityGroup>,
    onAnswer: (Set<WidgetCapabilityKind>) -> Unit,
) {
    val options = groups.map { group ->
        ListOption(
            title = group.title(),
            subtitle = group.access(),
        )
    }
    MultipleSelectionDialog(
        title = stringResource(R.string.screen_home_screen_widget_capabilities_title),
        subtitle = stringResource(R.string.screen_home_screen_widget_capabilities_intro, widgetName),
        options = options.toImmutableList(),
        // Everything is ticked to begin with: the widget asked for all of it, the user takes away what they object to
        initialSelection = groups.indices.toList().toImmutableList(),
        confirmButtonTitle = stringResource(R.string.screen_home_screen_widget_capabilities_allow),
        dismissButtonTitle = stringResource(R.string.screen_home_screen_widget_capabilities_deny),
        onConfirmClick = { selected -> onAnswer(selected.map { groups[it].kind }.toSet()) },
        onDismissRequest = { onAnswer(emptySet()) },
    )
}

@Composable
private fun WidgetCapabilityGroup.title(): String = when (kind) {
    WidgetCapabilityKind.Messages -> stringResource(R.string.screen_home_screen_widget_capability_messages)
    WidgetCapabilityKind.Members -> stringResource(R.string.screen_home_screen_widget_capability_members)
    WidgetCapabilityKind.RoomDetails -> stringResource(R.string.screen_home_screen_widget_capability_room_details)
    WidgetCapabilityKind.Widgets -> stringResource(R.string.screen_home_screen_widget_capability_widgets)
    WidgetCapabilityKind.Calls -> stringResource(R.string.screen_home_screen_widget_capability_calls)
    WidgetCapabilityKind.ToDevice -> stringResource(R.string.screen_home_screen_widget_capability_to_device)
    WidgetCapabilityKind.OwnData -> stringResource(R.string.screen_home_screen_widget_capability_own_data)
    WidgetCapabilityKind.Download -> stringResource(R.string.screen_home_screen_widget_capability_download)
    WidgetCapabilityKind.Upload -> stringResource(R.string.screen_home_screen_widget_capability_upload)
    WidgetCapabilityKind.TurnServers -> stringResource(R.string.screen_home_screen_widget_capability_turn_servers)
    WidgetCapabilityKind.DelayedEvents -> stringResource(R.string.screen_home_screen_widget_capability_delayed)
    WidgetCapabilityKind.ClientInfo -> stringResource(R.string.screen_home_screen_widget_capability_client)
}

/** What the widget would be able to do with this group, and with which event types where that matters. */
@Composable
private fun WidgetCapabilityGroup.access(): String? {
    val access = when {
        read.isNotEmpty() && send.isNotEmpty() -> stringResource(R.string.screen_home_screen_widget_capability_read_and_send)
        read.isNotEmpty() -> stringResource(R.string.screen_home_screen_widget_capability_read_only)
        send.isNotEmpty() -> stringResource(R.string.screen_home_screen_widget_capability_send_only)
        else -> return null
    }
    return if (kind == WidgetCapabilityKind.OwnData) "$access · ${eventTypes.joinToString()}" else access
}

internal class MatrixWidgetCapabilitiesPreviewParam : PreviewParameterProvider<MatrixWidgetCapabilities?> {
    override val values = sequenceOf(
        null,
        MatrixWidgetCapabilities(
            read = listOf("m.room.message#m.text", "m.room.member", "net.nordeck.poll"),
            send = listOf("m.room.message#m.text", "net.nordeck.poll"),
            requiresClient = true,
            sendDelayedEvent = false,
            updateDelayedEvent = false,
            downloadFiles = true,
        ),
    )
}

@PreviewsDayNight
@Composable
internal fun MatrixWidgetViewPreview(@PreviewParameter(MatrixWidgetCapabilitiesPreviewParam::class) capabilities: MatrixWidgetCapabilities?) = ElementPreview {
    MatrixWidgetView(
        title = "Team dashboard",
        subtitle = "Engineering",
        // Without a pending request, show the error state; the loading state stays visible behind the dialog
        widgetState = if (capabilities == null) AsyncData.Failure(Exception("Not found")) else AsyncData.Loading(),
        pendingCapabilities = capabilities?.group()?.toImmutableList(),
        onCapabilitiesAnswer = {},
        onCreateWebView = { _, _ -> },
        onReload = {},
        onBack = {},
    )
}
