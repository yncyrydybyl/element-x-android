/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.host

import android.net.Uri
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient

/**
 * What a widget needs from the screen that shows it: things only an Activity can do.
 *
 * The off screen renderer, which has no screen, uses [None]: everything a widget asks for there is refused.
 */
interface WidgetHostCallbacks {
    /** Lets the user pick files for a widget's `<input type="file">`. Return false to refuse. */
    fun chooseFiles(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean

    /** Answers a widget asking for the camera or the microphone, after asking the user if needed. */
    fun requestMediaPermission(request: PermissionRequest)

    /** Opens a link that leads out of the widget, such as a help page, outside the widget. */
    fun openExternally(uri: Uri)

    /** Hands a file the widget wants to hand over, such as an exported board, to the system. */
    fun download(url: String, mimeType: String?, contentDisposition: String?)

    object None : WidgetHostCallbacks {
        override fun chooseFiles(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams) = false
        override fun requestMediaPermission(request: PermissionRequest) = request.deny()
        override fun openExternally(uri: Uri) = Unit
        override fun download(url: String, mimeType: String?, contentDisposition: String?) = Unit
    }
}
