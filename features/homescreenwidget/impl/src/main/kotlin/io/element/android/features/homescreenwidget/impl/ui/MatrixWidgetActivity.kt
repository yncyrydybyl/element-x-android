/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.ui

import android.Manifest
import android.app.ActivityManager
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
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
import io.element.android.features.homescreenwidget.impl.data.WidgetSnapshotStore
import io.element.android.features.homescreenwidget.impl.di.HomeScreenWidgetBindings
import io.element.android.features.homescreenwidget.impl.host.InteractiveCapabilitiesApprover
import io.element.android.features.homescreenwidget.impl.host.LoadedMatrixWidget
import io.element.android.features.homescreenwidget.impl.host.MatrixWidgetLoader
import io.element.android.features.homescreenwidget.impl.host.WidgetHostCallbacks
import io.element.android.features.homescreenwidget.impl.host.WidgetWebViewBridge
import io.element.android.features.homescreenwidget.impl.shortcut.WidgetIcon
import io.element.android.features.homescreenwidget.impl.shortcut.WidgetIconProvider
import io.element.android.features.homescreenwidget.impl.shortcut.WidgetShortcutManager
import io.element.android.features.homescreenwidget.impl.shortcut.WidgetShortcutTarget
import io.element.android.features.lockscreen.api.LockScreenEntryPoint
import io.element.android.features.lockscreen.api.LockScreenLockState
import io.element.android.features.lockscreen.api.LockScreenService
import io.element.android.features.lockscreen.api.handleSecureFlag
import io.element.android.libraries.architecture.AsyncData
import io.element.android.libraries.architecture.bindings
import io.element.android.libraries.core.data.tryOrNull
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.core.meta.BuildMeta
import io.element.android.libraries.designsystem.theme.ElementThemeApp
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.matrix.api.core.SessionId
import io.element.android.libraries.preferences.api.store.AppPreferencesStore
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import timber.log.Timber

/**
 * Shows the live Matrix widget of a home screen widget, full screen.
 * When the user leaves, a picture of the widget is taken to refresh the home screen widget.
 */
class MatrixWidgetActivity : AppCompatActivity(), WidgetHostCallbacks {
    @Inject lateinit var store: HomeScreenWidgetStore
    @Inject lateinit var snapshotStore: WidgetSnapshotStore
    @Inject lateinit var renderer: HomeScreenWidgetRenderer
    @Inject lateinit var loader: MatrixWidgetLoader
    @Inject lateinit var lockScreenService: LockScreenService
    @Inject lateinit var lockScreenEntryPoint: LockScreenEntryPoint
    @Inject lateinit var appPreferencesStore: AppPreferencesStore
    @Inject lateinit var featureFlagService: FeatureFlagService
    @Inject lateinit var enterpriseService: EnterpriseService
    @Inject lateinit var buildMeta: BuildMeta
    @Inject lateinit var iconProvider: WidgetIconProvider
    @Inject lateinit var shortcutManager: WidgetShortcutManager

    private lateinit var config: HomeScreenWidgetConfig
    private lateinit var approver: InteractiveCapabilitiesApprover
    private val widgetState = mutableStateOf<AsyncData<LoadedMatrixWidget>>(AsyncData.Uninitialized)
    private var webView: WebView? = null
    private var bridge: WidgetWebViewBridge? = null
    private var isPageLoaded = false

    // Until we know, assume a PIN is set, so nothing is put on the home screen by mistake
    private var isPinSetup = true
    private var periodicSnapshotJob: Job? = null
    private var pendingFileChooser: ValueCallback<Array<Uri>>? = null
    private var pendingMediaRequest: PermissionRequest? = null
    private lateinit var filePicker: ActivityResultLauncher<Array<String>>
    private lateinit var mediaPermissions: ActivityResultLauncher<Array<String>>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bindings<HomeScreenWidgetBindings>().inject(this)
        registerForWidgetRequests()
        val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val directConfig = intent.getStringExtra(EXTRA_CONFIG)?.let { tryOrNull { Json.decodeFromString<HomeScreenWidgetConfig>(it) } }
        config = directConfig ?: store.getConfig(appWidgetId) ?: run {
            Timber.w("No configuration for home screen widget $appWidgetId")
            finish()
            return
        }
        approver = InteractiveCapabilitiesApprover(store, config.widgetKey)
        setupLockManagement()
        setTaskLabel(config.widgetName)
        lifecycleScope.launch { lockScreenService.isPinSetup().collect { isPinSetup = it } }
        loadWidget()

        setContent {
            val colors by remember {
                enterpriseService.semanticColorsFlow(sessionId = SessionId(config.sessionId))
            }.collectAsState(SemanticColorsLightDark.default)
            ElementThemeApp(
                appPreferencesStore = appPreferencesStore,
                featureFlagService = featureFlagService,
                compoundLight = colors.light,
                compoundDark = colors.dark,
                buildMeta = buildMeta,
            ) {
                val pendingRequest by approver.pendingRequest.collectAsState()
                MatrixWidgetView(
                    title = config.widgetName,
                    subtitle = config.roomName,
                    widgetState = widgetState.value,
                    pendingCapabilities = pendingRequest?.groups?.toImmutableList(),
                    onCapabilitiesAnswer = approver::answer,
                    onCreateWebView = ::onWebViewCreated,
                    onReload = ::reload,
                    onBack = ::finish,
                )
            }
        }
    }

    private fun setupLockManagement() {
        lockScreenService.handleSecureFlag(this)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                lockScreenService.lockState.collect { state ->
                    if (state == LockScreenLockState.Locked) {
                        startActivity(lockScreenEntryPoint.pinUnlockIntent(this@MatrixWidgetActivity))
                    }
                }
            }
        }
    }

    private fun loadWidget() {
        widgetState.value = AsyncData.Loading()
        lifecycleScope.launch {
            val isDarkTheme = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            widgetState.value = loader.load(config, isDarkTheme, approver).fold(
                onSuccess = {
                    onWidgetLoaded(it)
                    AsyncData.Success(it)
                },
                onFailure = {
                    Timber.e(it, "Failed to load widget ${config.widgetId} of ${config.roomId}")
                    AsyncData.Failure(it)
                },
            )
        }
    }

    /**
     * Makes the widget look like an app: its own icon and colour in the recent apps, and a shortcut on the app icon.
     */
    private fun onWidgetLoaded(widget: LoadedMatrixWidget) {
        lifecycleScope.launch {
            val icon = iconProvider.getIcon(config.widgetKey, config.widgetName, widget.url)
            setTaskIcon(icon)
            shortcutManager.reportOpened(WidgetShortcutTarget(config, widget.url), icon)
        }
    }

    @Suppress("DEPRECATION")
    private fun setTaskLabel(label: String) {
        setTaskDescription(ActivityManager.TaskDescription(label))
    }

    @Suppress("DEPRECATION")
    private fun setTaskIcon(icon: WidgetIcon) {
        val description = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            ActivityManager.TaskDescription.Builder()
                .setLabel(config.widgetName)
                .setIcon(Icon.createWithBitmap(icon.bitmap))
                .setPrimaryColor(icon.color)
                .build()
        } else {
            ActivityManager.TaskDescription(config.widgetName, icon.bitmap, icon.color)
        }
        setTaskDescription(description)
    }

    private fun onWebViewCreated(webView: WebView, widget: LoadedMatrixWidget) {
        this.webView = webView
        isPageLoaded = false
        bridge = WidgetWebViewBridge(
            webView = webView,
            driver = widget.driver,
            hostActions = widget.hostActions,
            host = this,
            onPageLoaded = {
                isPageLoaded = true
                startPeriodicSnapshots()
            },
            onError = { Timber.w("Widget page failed to load: $it") },
        ).apply { start(lifecycleScope, widget.url) }
    }

    private fun reload() {
        releaseWidget()
        loadWidget()
    }

    private fun releaseWidget() {
        // Unblock the SDK if it is still waiting for the user
        approver.answerAll(false)
        bridge?.stop()
        bridge = null
        webView = null
    }

    /**
     * Takes pictures while the widget is on screen: the window may already be gone by the time the user has left.
     */
    private fun startPeriodicSnapshots() {
        periodicSnapshotJob?.cancel()
        periodicSnapshotJob = lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                // Give the widget time to fetch its data and draw it
                delay(FIRST_SNAPSHOT_DELAY_MS)
                while (true) {
                    takeSnapshot()
                    delay(SNAPSHOT_INTERVAL_MS)
                }
            }
        }
    }

    override fun onPause() {
        // Capture right away, while the window is still visible
        takeSnapshot()
        super.onPause()
    }

    override fun onDestroy() {
        if (::approver.isInitialized) {
            releaseWidget()
        }
        super.onDestroy()
    }

    private fun registerForWidgetRequests() {
        filePicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            pendingFileChooser?.onReceiveValue(uris.toTypedArray())
            pendingFileChooser = null
        }
        mediaPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            val request = pendingMediaRequest
            pendingMediaRequest = null
            if (request == null) return@registerForActivityResult
            if (granted.values.all { it }) request.grant(request.resources) else request.deny()
        }
    }

    override fun chooseFiles(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
        pendingFileChooser?.onReceiveValue(null)
        pendingFileChooser = callback
        val types = params.acceptTypes.filter { it.isNotBlank() }.ifEmpty { listOf("*/*") }
        return runCatchingExceptions { filePicker.launch(types.toTypedArray()) }
            .onFailure {
                Timber.w(it, "Could not open the file picker for the widget")
                pendingFileChooser = null
                callback.onReceiveValue(null)
            }
            .isSuccess
    }

    override fun requestMediaPermission(request: PermissionRequest) {
        val needed = request.resources.mapNotNull { resource ->
            when (resource) {
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> Manifest.permission.CAMERA
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> Manifest.permission.RECORD_AUDIO
                else -> null
            }
        }
        if (needed.size != request.resources.size) {
            // Something other than the camera or the microphone, such as protected media: not ours to grant
            request.deny()
            return
        }
        val missing = needed.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) {
            request.grant(request.resources)
            return
        }
        pendingMediaRequest?.deny()
        pendingMediaRequest = request
        mediaPermissions.launch(missing.toTypedArray())
    }

    override fun openExternally(uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Timber.w(e, "Nothing can open a link of the widget")
            Toast.makeText(this, R.string.screen_home_screen_widget_link_error, Toast.LENGTH_SHORT).show()
        }
    }

    override fun download(url: String, mimeType: String?, contentDisposition: String?) {
        val uri = runCatchingExceptions { Uri.parse(url) }.getOrNull()
        if (uri?.scheme == "http" || uri?.scheme == "https") {
            openExternally(uri)
        } else {
            // blob: and data: only live inside the page; the widget API is the way to get files out
            Timber.w("The widget tried to hand over a %s file, which is not supported", uri?.scheme)
            Toast.makeText(this, R.string.screen_home_screen_widget_download_error, Toast.LENGTH_SHORT).show()
        }
    }

    private fun takeSnapshot() {
        if (isPinSetup) return
        val webView = webView?.takeIf { isPageLoaded && it.isAttachedToWindow && it.width > 0 && it.height > 0 } ?: return
        val bitmap = createBitmap(webView.width, webView.height)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val location = IntArray(2).also { webView.getLocationInWindow(it) }
            val rect = android.graphics.Rect(location[0], location[1], location[0] + webView.width, location[1] + webView.height)
            try {
                PixelCopy.request(window, rect, bitmap, { result ->
                    if (result == PixelCopy.SUCCESS) saveSnapshot(bitmap) else Timber.w("PixelCopy failed: $result")
                }, Handler(Looper.getMainLooper()))
            } catch (e: IllegalArgumentException) {
                // The window has no surface any more
                Timber.w(e, "Could not capture the widget")
            }
        } else {
            webView.draw(Canvas(bitmap))
            saveSnapshot(bitmap)
        }
    }

    private fun saveSnapshot(bitmap: Bitmap) {
        lifecycleScope.launch {
            val appWidgetIds = store.appWidgetIdsFor(config.widgetKey)
            withContext(Dispatchers.IO) {
                appWidgetIds.forEach { appWidgetId ->
                    snapshotStore.save(appWidgetId, bitmap)
                    store.getConfig(appWidgetId)?.let { store.setConfig(appWidgetId, it.copy(snapshotTimestamp = System.currentTimeMillis())) }
                }
            }
            renderer.render(appWidgetIds)
        }
    }

    companion object {
        private const val EXTRA_CONFIG = "matrix_widget_config"
        private const val FIRST_SNAPSHOT_DELAY_MS = 4_000L
        private const val SNAPSHOT_INTERVAL_MS = 30_000L

        /** Opens a widget of a room directly, whether or not it is on the home screen. */
        fun newIntent(context: Context, config: HomeScreenWidgetConfig): Intent {
            return Intent(context, MatrixWidgetActivity::class.java)
                .putExtra(EXTRA_CONFIG, Json.encodeToString(config))
                // One task per Matrix widget
                .setData(android.net.Uri.parse("matrixwidget://room/${android.net.Uri.encode(config.widgetKey)}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
        }

        fun newIntent(context: Context, appWidgetId: Int): Intent {
            return Intent(context, MatrixWidgetActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                // One task per home screen widget, so several widgets can be open side by side
                .setData(android.net.Uri.parse("matrixwidget://$appWidgetId"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
        }
    }
}
