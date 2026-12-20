/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.ui

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.zacsweers.metro.Inject
import io.element.android.compound.colors.SemanticColorsLightDark
import io.element.android.features.enterprise.api.EnterpriseService
import io.element.android.features.homescreenwidget.impl.R
import io.element.android.features.homescreenwidget.impl.appwidget.HomeScreenWidgetRenderer
import io.element.android.features.homescreenwidget.impl.data.HomeScreenWidgetConfig
import io.element.android.features.homescreenwidget.impl.data.HomeScreenWidgetStore
import io.element.android.features.homescreenwidget.impl.data.RoomWidget
import io.element.android.features.homescreenwidget.impl.data.RoomWidgetsRepository
import io.element.android.features.homescreenwidget.impl.data.WidgetSnapshotStore
import io.element.android.features.homescreenwidget.impl.di.HomeScreenWidgetBindings
import io.element.android.features.lockscreen.api.LockScreenEntryPoint
import io.element.android.features.lockscreen.api.LockScreenLockState
import io.element.android.features.lockscreen.api.LockScreenService
import io.element.android.features.lockscreen.api.handleSecureFlag
import io.element.android.libraries.architecture.bindings
import io.element.android.libraries.core.extensions.mapCatchingExceptions
import io.element.android.libraries.core.meta.BuildMeta
import io.element.android.libraries.designsystem.theme.ElementThemeApp
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.MatrixClientProvider
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.matrix.api.room.CurrentUserMembership
import io.element.android.libraries.preferences.api.store.AppPreferencesStore
import io.element.android.libraries.sessionstorage.api.SessionStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/**
 * Lets the user pick the Matrix widget a newly added home screen widget shows.
 */
class HomeScreenWidgetConfigureActivity : AppCompatActivity() {
    @Inject lateinit var sessionStore: SessionStore
    @Inject lateinit var matrixClientProvider: MatrixClientProvider
    @Inject lateinit var roomWidgetsRepository: RoomWidgetsRepository
    @Inject lateinit var store: HomeScreenWidgetStore
    @Inject lateinit var snapshotStore: WidgetSnapshotStore
    @Inject lateinit var renderer: HomeScreenWidgetRenderer
    @Inject lateinit var lockScreenService: LockScreenService
    @Inject lateinit var lockScreenEntryPoint: LockScreenEntryPoint
    @Inject lateinit var appPreferencesStore: AppPreferencesStore
    @Inject lateinit var featureFlagService: FeatureFlagService
    @Inject lateinit var enterpriseService: EnterpriseService
    @Inject lateinit var buildMeta: BuildMeta

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private val step = mutableStateOf<ConfigureStep>(ConfigureStep.Loading)
    private val backStack = ArrayDeque<ConfigureStep>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bindings<HomeScreenWidgetBindings>().inject(this)
        appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        // If the user backs out, the launcher must not add the widget
        setResult(Activity.RESULT_CANCELED, resultIntent())
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        onBackPressedDispatcher.addCallback(this) { goBack() }
        setupLockManagement()
        loadAccounts()

        setContent {
            val colors by remember { enterpriseService.semanticColorsFlow(sessionId = null) }.collectAsState(SemanticColorsLightDark.default)
            ElementThemeApp(
                appPreferencesStore = appPreferencesStore,
                featureFlagService = featureFlagService,
                compoundLight = colors.light,
                compoundDark = colors.dark,
                buildMeta = buildMeta,
            ) {
                HomeScreenWidgetConfigureView(
                    step = step.value,
                    onAccountClick = ::loadRooms,
                    onRoomClick = ::loadWidgets,
                    onWidgetClick = ::onWidgetChosen,
                    onBack = ::goBack,
                )
            }
        }
    }

    private fun goBack() {
        val previous = backStack.removeLastOrNull()
        if (previous == null) finish() else step.value = previous
    }

    private fun navigateTo(newStep: ConfigureStep, addToBackStack: Boolean = true) {
        val current = step.value
        if (addToBackStack && current !is ConfigureStep.Loading) backStack.addLast(current)
        step.value = newStep
    }

    private fun setupLockManagement() {
        lockScreenService.handleSecureFlag(this)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                lockScreenService.lockState.collect { state ->
                    if (state == LockScreenLockState.Locked) {
                        startActivity(lockScreenEntryPoint.pinUnlockIntent(this@HomeScreenWidgetConfigureActivity))
                    }
                }
            }
        }
    }

    private fun loadAccounts() = lifecycleScope.launch {
        val accounts = sessionStore.getAllSessions()
            .filter { it.isTokenValid }
            .map { ConfigureAccount(sessionId = it.userId, userId = it.userId) }
        when (accounts.size) {
            0 -> navigateTo(ConfigureStep.Message(R.string.screen_home_screen_widget_configure_no_session), addToBackStack = false)
            1 -> loadRooms(accounts.single())
            else -> navigateTo(ConfigureStep.ChooseAccount(accounts), addToBackStack = false)
        }
    }

    private fun loadRooms(account: ConfigureAccount) {
        val previous = step.value
        step.value = ConfigureStep.Loading
        lifecycleScope.launch {
            val client = matrixClientProvider.getOrRestore(SessionId(account.sessionId)).getOrNull()
            val rooms = client?.let { roomsWithWidgets(it) }.orEmpty()
            if (previous !is ConfigureStep.Loading) backStack.addLast(previous)
            step.value = if (rooms.isEmpty()) {
                ConfigureStep.Message(R.string.screen_home_screen_widget_configure_no_rooms_with_widgets)
            } else {
                ConfigureStep.ChooseRoom(account, rooms)
            }
        }
    }

    /**
     * The joined rooms that have widgets, found from their widget state events in one request.
     * If the homeserver cannot answer that, every joined room is offered, and its widgets are read once it is chosen.
     */
    private suspend fun roomsWithWidgets(client: MatrixClient): List<ConfigureRoom> {
        val joined = joinedRooms(client)
        val widgetsByRoom = roomWidgetsRepository.getWidgetsOfJoinedRooms(client)
            .onFailure { Timber.w(it, "Could not filter the rooms on their widgets, offering them all") }
            .getOrNull()
            ?: return joined
        val names = joined.associate { it.roomId to it.name }
        return widgetsByRoom
            .map { (roomId, widgets) -> ConfigureRoom(roomId = roomId.value, name = names[roomId.value] ?: roomId.value, widgets = widgets) }
            .sortedBy { it.name.lowercase() }
    }

    private suspend fun joinedRooms(client: MatrixClient): List<ConfigureRoom> {
        val summaries = withTimeoutOrNull(ROOM_LIST_TIMEOUT_MS) {
            client.roomListService.allRooms.summaries.first { it.isNotEmpty() }
        } ?: client.roomListService.allRooms.summaries.replayCache.lastOrNull().orEmpty()
        return summaries
            .filter { !it.info.isSpace && it.info.currentUserMembership == CurrentUserMembership.JOINED }
            .map { ConfigureRoom(roomId = it.roomId.value, name = it.info.name ?: it.roomId.value) }
    }

    private fun loadWidgets(account: ConfigureAccount, room: ConfigureRoom) {
        if (room.widgets != null) {
            navigateTo(ConfigureStep.ChooseWidget(account, room, widgets = room.widgets))
            return
        }
        navigateTo(ConfigureStep.ChooseWidget(account, room, widgets = null))
        lifecycleScope.launch {
            val widgets = matrixClientProvider.getOrRestore(SessionId(account.sessionId))
                .mapCatchingExceptions { client -> roomWidgetsRepository.getWidgets(client, RoomId(room.roomId)).getOrThrow() }
                .onFailure { Timber.e(it, "Failed to list the widgets of ${room.roomId}") }
                .getOrDefault(emptyList())
            val current = step.value
            if (current is ConfigureStep.ChooseWidget && current.room == room) {
                step.value = current.copy(widgets = widgets)
            }
        }
    }

    private fun onWidgetChosen(account: ConfigureAccount, room: ConfigureRoom, widget: RoomWidget) {
        store.setConfig(
            appWidgetId,
            HomeScreenWidgetConfig(
                sessionId = account.sessionId,
                roomId = room.roomId,
                widgetId = widget.id,
                widgetName = widget.name,
                roomName = room.name,
            ),
        )
        // A reconfigured widget must not keep the picture of the widget it showed before
        snapshotStore.delete(appWidgetId)
        renderer.render(appWidgetId)
        setResult(Activity.RESULT_OK, resultIntent())
        // Open the widget right away: the user can approve what it asks for, and leaving it takes the first picture for the home screen
        startActivity(MatrixWidgetActivity.newIntent(this, appWidgetId))
        finish()
    }

    private fun resultIntent() = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)

    private companion object {
        const val ROOM_LIST_TIMEOUT_MS = 10_000L
    }
}
