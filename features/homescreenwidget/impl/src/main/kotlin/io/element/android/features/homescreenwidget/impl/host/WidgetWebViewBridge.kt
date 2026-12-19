/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.host

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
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
 * Messages for the widget are held back until its page has loaded, so none are lost whichever side starts the widget API.
 */
class WidgetWebViewBridge(
    private val webView: WebView,
    private val driver: MatrixWidgetDriver,
    private val onPageLoaded: () -> Unit = {},
    private val onError: (String) -> Unit = {},
) {
    private val fromWidget = Channel<String>(Channel.UNLIMITED)
    private var pageLoaded = false
    private val pendingToWidget = mutableListOf<String>()
    private val jobs = mutableListOf<Job>()

    @SuppressLint("SetJavaScriptEnabled")
    fun start(scope: CoroutineScope, url: String) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = true
            allowFileAccess = false
            allowContentAccess = false
        }
        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                pageLoaded = false
                view.evaluateJavascript(LISTENER_SCRIPT, null)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                pageLoaded = true
                pendingToWidget.forEach(::postToWidget)
                pendingToWidget.clear()
                onPageLoaded()
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    onError(error.description?.toString().orEmpty())
                }
            }
        }
        webView.addJavascriptInterface(JsListener(), LISTENER_NAME)

        jobs += scope.launch { driver.run() }
        jobs += scope.launch {
            driver.incomingMessages.collect { message ->
                withContext(Dispatchers.Main) {
                    if (pageLoaded) postToWidget(message) else pendingToWidget += message
                }
            }
        }
        jobs += scope.launch {
            for (message in fromWidget) {
                driver.send(message)
            }
        }
        webView.loadUrl(url)
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        fromWidget.close()
        driver.close()
    }

    private fun postToWidget(message: String) {
        webView.evaluateJavascript("postMessage($message, '*')", null)
    }

    private inner class JsListener {
        @JavascriptInterface
        fun postMessage(json: String?) {
            if (json == null) return
            if (fromWidget.trySend(json).isFailure) {
                Timber.w("Dropped a widget message, the bridge is stopped")
            }
        }
    }

    private companion object {
        const val LISTENER_NAME = "elementXWidget"

        // Forward to the app the widget's requests and its responses to the client's requests, ignoring the messages the app itself posts.
        val LISTENER_SCRIPT = """
            if (!window.__elementXWidgetBridge) {
                window.__elementXWidgetBridge = true;
                window.addEventListener('message', function(event) {
                    const data = event.data;
                    if (!data || typeof data !== 'object') return;
                    if ((data.response && data.api == "toWidget") || (!data.response && data.api == "fromWidget")) {
                        $LISTENER_NAME.postMessage(JSON.stringify(data));
                    }
                });
            }
        """.trimIndent()
    }
}
