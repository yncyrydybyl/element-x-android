/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.host

import android.annotation.SuppressLint
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.matrix.api.widget.MatrixWidgetDriver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Connects a Matrix widget running in a [WebView] to its [MatrixWidgetDriver], relaying widget API messages both ways.
 *
 * The widget is loaded in a frame, never as the page itself: a widget talks to its client through `window.parent`,
 * and many refuse to start, or fall back to a demo, when they find no parent above them. The page holding that frame
 * is served, from the app's own assets, under the widget's own address, so the two are same origin: the frame then
 * draws and talks like the one every other Matrix client gives a widget.
 *
 * Messages for the widget are held back until its frame has loaded, so none are lost whichever side starts the widget API.
 */
class WidgetWebViewBridge(
    private val webView: WebView,
    private val driver: MatrixWidgetDriver,
    private val hostActions: HostWidgetActions? = null,
    private val host: WidgetHostCallbacks = WidgetHostCallbacks.None,
    private val onPageLoaded: () -> Unit = {},
    private val onError: (String) -> Unit = {},
) {
    private var widgetHost: String? = null

    private val fromWidget = Channel<String>(Channel.UNLIMITED)
    private var pageLoaded = false
    private val pendingToWidget = mutableListOf<String>()
    private val jobs = mutableListOf<Job>()

    @SuppressLint("SetJavaScriptEnabled")
    fun start(scope: CoroutineScope, url: String) {
        // Lets a developer inspect a widget through chrome://inspect; debuggable builds only
        if (webView.context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        val widgetUri = runCatchingExceptions { Uri.parse(url) }.getOrNull()
        widgetHost = widgetUri?.host
        val hostPage = Uri.Builder()
            .scheme(widgetUri?.scheme ?: "https")
            .encodedAuthority(widgetUri?.encodedAuthority.orEmpty())
            .encodedPath(HOST_PAGE_PATH)
            .build()
            .toString()
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            // Widgets such as calls and boards start their media themselves, as they do in other clients
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            // Some widgets sign in or print through a popup
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
        }
        webView.setDownloadListener { downloadUrl, _, contentDisposition, mimeType, _ ->
            Timber.tag(LOG_TAG).d("download %s", mimeType)
            host.download(downloadUrl, mimeType, contentDisposition)
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                Timber.tag(LOG_TAG).d("console: %s", consoleMessage.message())
                return true
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                Timber.tag(LOG_TAG).d("asks for %s", request.resources.joinToString())
                host.requestMediaPermission(request)
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams,
            ): Boolean {
                return host.chooseFiles(filePathCallback, fileChooserParams)
            }

            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                // A popup window has no widget API and no way back, so send wherever it points to the browser.
                // The only way to learn that address is to let a throwaway WebView start the navigation.
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                val probe = WebView(view.context)
                probe.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(probeView: WebView, request: WebResourceRequest): Boolean {
                        host.openExternally(request.url)
                        probeView.destroy()
                        return true
                    }
                }
                transport.webView = probe
                resultMsg.sendToTarget()
                return true
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                pageLoaded = false
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (request.url.host != widgetHost || request.url.path != HOST_PAGE_PATH) return null
                return runCatchingExceptions {
                    WebResourceResponse("text/html", "utf-8", view.context.assets.open(HOST_PAGE_ASSET))
                }.getOrNull()
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    onError(error.description?.toString().orEmpty())
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val target = request.url
                if (request.isForMainFrame && target.path != HOST_PAGE_PATH) {
                    // Only the page holding the widget's frame belongs here; a widget may not take its place.
                    Timber.tag(LOG_TAG).w("the widget tried to navigate the page holding it, to %s", target.host)
                    if (target.host != null) host.openExternally(target)
                    return true
                }
                // The widget's frame may go wherever it likes within the widget; a tap that leads elsewhere, such as a
                // help page, belongs in the browser. The frame's own first load carries no gesture, so it is not caught here.
                val leavesTheWidget = request.hasGesture() &&
                    target.host != null &&
                    target.host != widgetHost
                return if (leavesTheWidget) {
                    Timber.tag(LOG_TAG).d("opening %s outside the widget", target.host)
                    host.openExternally(target)
                    true
                } else {
                    false
                }
            }
        }
        webView.addJavascriptInterface(JsListener(), LISTENER_NAME)

        hostActions?.attach(scope) { message -> withContext(Dispatchers.Main) { if (pageLoaded) postToWidget(message) else pendingToWidget += message } }
        jobs += scope.launch { driver.run() }
        jobs += scope.launch {
            driver.incomingMessages.collect { driverMessage ->
                val message = hostActions?.onToWidget(driverMessage) ?: driverMessage
                withContext(Dispatchers.Main) {
                    Timber.tag(LOG_TAG).d("toWidget%s %s", if (pageLoaded) "" else " (held)", message.take(LOG_LIMIT))
                    if (pageLoaded) postToWidget(message) else pendingToWidget += message
                }
            }
        }
        jobs += scope.launch {
            for (message in fromWidget) {
                Timber.tag(LOG_TAG).d("fromWidget %s", message.take(LOG_LIMIT))
                runCatchingExceptions { driver.send(message) }
                    .onFailure { Timber.tag(LOG_TAG).e(it, "The widget driver refused a message from the widget") }
            }
        }
        Timber.tag(LOG_TAG).d("loading %s", url)
        webView.loadUrl("$hostPage#" + Uri.encode(url))
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        hostActions?.detach()
        fromWidget.close()
        driver.close()
    }

    private fun postToWidget(message: String) {
        webView.evaluateJavascript("window.__elementXPostToWidget($message)") { result ->
            if (result != "true") Timber.tag(LOG_TAG).w("The widget did not take a message: %s", result)
        }
    }

    private val mainThread = Handler(Looper.getMainLooper())

    private inner class JsListener {
        @JavascriptInterface
        fun postMessage(json: String?) {
            if (json == null) return
            // Seen here, before the driver, so what the widget asks of the app is known before the user is asked
            if (hostActions?.onFromWidget(json) == true) return
            if (fromWidget.trySend(json).isFailure) {
                Timber.w("Dropped a widget message, the bridge is stopped")
            }
        }

        /** The widget's frame has loaded: from now on it can be talked to. */
        @JavascriptInterface
        fun onWidgetLoaded() {
            // Not webView.post: the WebView that draws a home screen picture is never on screen, and a view off screen
            // keeps what is posted to it until it is shown, which for that one is never.
            mainThread.post {
                pageLoaded = true
                pendingToWidget.forEach(::postToWidget)
                pendingToWidget.clear()
                onPageLoaded()
            }
        }

        @JavascriptInterface
        fun onWidgetError(reason: String?) {
            mainThread.post { onError(reason.orEmpty()) }
        }
    }

    companion object {
        internal const val LOG_TAG = "MatrixWidget"
        const val LOG_LIMIT = 400
        const val LISTENER_NAME = "elementXWidget"

        /** A path no widget serves, under which the page holding the widget's frame is handed to the WebView. */
        internal const val HOST_PAGE_PATH = "/.well-known/element-x-widget-host.html"
        internal const val HOST_PAGE_ASSET = "widget_host.html"
    }
}
