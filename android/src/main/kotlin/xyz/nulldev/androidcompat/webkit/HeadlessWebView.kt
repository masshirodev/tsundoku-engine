package xyz.nulldev.androidcompat.webkit

/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/**
 * The Android target's stand-in for the desktop's headless Chromium. On a
 * phone an extension's `android.webkit.WebView` is the system's own, always
 * there and never downloaded, so the WebView is on and ready.
 */
object HeadlessWebView {
    val enabled: Boolean get() = true

    fun prepare() {}

    fun statusJson(): String = """{"enabled":true,"state":"ready"}"""
}
