/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.features.homescreenwidget.impl.R
import io.element.android.features.homescreenwidget.impl.data.RoomWidget
import io.element.android.libraries.designsystem.components.button.BackButton
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.CircularProgressIndicator
import io.element.android.libraries.designsystem.theme.components.ListItem
import io.element.android.libraries.designsystem.theme.components.Scaffold
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TopAppBar

data class ConfigureAccount(val sessionId: String, val userId: String)

/**
 * A room to choose from, with its widgets when they are already known.
 */
data class ConfigureRoom(val roomId: String, val name: String, val widgets: List<RoomWidget>? = null)

/** The steps of setting up a home screen widget: account, then room, then widget. */
@Immutable
sealed interface ConfigureStep {
    data object Loading : ConfigureStep
    data class Message(@StringRes val text: Int) : ConfigureStep
    data class ChooseAccount(val accounts: List<ConfigureAccount>) : ConfigureStep
    data class ChooseRoom(val account: ConfigureAccount, val rooms: List<ConfigureRoom>) : ConfigureStep
    data class ChooseWidget(val account: ConfigureAccount, val room: ConfigureRoom, val widgets: List<RoomWidget>?) : ConfigureStep
}

@Composable
fun HomeScreenWidgetConfigureView(
    step: ConfigureStep,
    onAccountClick: (ConfigureAccount) -> Unit,
    onRoomClick: (ConfigureAccount, ConfigureRoom) -> Unit,
    onWidgetClick: (ConfigureAccount, ConfigureRoom, RoomWidget) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = when (step) {
        is ConfigureStep.ChooseAccount -> stringResource(R.string.screen_home_screen_widget_configure_choose_account)
        is ConfigureStep.ChooseRoom -> stringResource(R.string.screen_home_screen_widget_configure_choose_room)
        is ConfigureStep.ChooseWidget -> stringResource(R.string.screen_home_screen_widget_configure_choose_widget)
        else -> stringResource(R.string.screen_home_screen_widget_name)
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                titleStr = title,
                navigationIcon = { BackButton(onClick = onBack) },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            when (step) {
                ConfigureStep.Loading -> CircularProgressIndicator()
                is ConfigureStep.Message -> CenteredText(stringResource(step.text))
                is ConfigureStep.ChooseAccount -> LazyColumn(Modifier.fillMaxSize()) {
                    items(step.accounts, key = { it.sessionId }) { account ->
                        ListItem(onClick = { onAccountClick(account) }) { Text(account.userId) }
                    }
                }
                is ConfigureStep.ChooseRoom -> LazyColumn(Modifier.fillMaxSize()) {
                    items(step.rooms, key = { it.roomId }) { room ->
                        ListItem(
                            supportingContent = room.widgets?.let { widgets ->
                                {
                                    Text(
                                        text = widgets.joinToString { it.name },
                                        maxLines = 1,
                                    )
                                }
                            },
                            onClick = { onRoomClick(step.account, room) },
                        ) { Text(room.name, maxLines = 1) }
                    }
                }
                is ConfigureStep.ChooseWidget -> when {
                    step.widgets == null -> CircularProgressIndicator()
                    step.widgets.isEmpty() -> CenteredText(stringResource(R.string.screen_home_screen_widget_configure_no_widgets))
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        items(step.widgets, key = { it.id }) { widget ->
                            ListItem(
                                onClick = { onWidgetClick(step.account, step.room, widget) },
                                supportingContent = { Text(widget.url, maxLines = 1) },
                            ) {
                                Text(widget.name, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CenteredText(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(24.dp),
        textAlign = TextAlign.Center,
        color = ElementTheme.colors.textSecondary,
    )
}

internal class ConfigureStepPreviewParam : PreviewParameterProvider<ConfigureStep> {
    private val account = ConfigureAccount(sessionId = "@alice:matrix.org", userId = "@alice:matrix.org")
    private val room = ConfigureRoom(roomId = "!room:matrix.org", name = "Engineering")
    override val values = sequenceOf(
        ConfigureStep.Loading,
        ConfigureStep.Message(R.string.screen_home_screen_widget_configure_no_session),
        ConfigureStep.ChooseAccount(listOf(account, ConfigureAccount("@alice:element.io", "@alice:element.io"))),
        ConfigureStep.ChooseRoom(account, listOf(room, ConfigureRoom("!other:matrix.org", "Design"))),
        ConfigureStep.ChooseRoom(
            account,
            listOf(
                ConfigureRoom(
                    roomId = "!board:matrix.org",
                    name = "Planning",
                    widgets = listOf(
                        RoomWidget(
                            id = "board",
                            name = "NeoBoard",
                            type = "m.custom",
                            url = "https://board.example.org",
                            data = emptyMap(),
                            waitForIframeLoad = true,
                        )
                    ),
                ),
            ),
        ),
        ConfigureStep.ChooseWidget(account, room, null),
        ConfigureStep.ChooseWidget(account, room, emptyList()),
        ConfigureStep.ChooseWidget(
            account,
            room,
            listOf(
                RoomWidget(
                    id = "dashboard",
                    name = "Team dashboard",
                    type = "m.custom",
                    url = "https://dashboard.example.org",
                    data = emptyMap(),
                    waitForIframeLoad = true,
                ),
            ),
        ),
    )
}

@PreviewsDayNight
@Composable
internal fun HomeScreenWidgetConfigureViewPreview(@PreviewParameter(ConfigureStepPreviewParam::class) step: ConfigureStep) = ElementPreview {
    HomeScreenWidgetConfigureView(
        step = step,
        onAccountClick = {},
        onRoomClick = { _, _ -> },
        onWidgetClick = { _, _, _ -> },
        onBack = {},
    )
}
