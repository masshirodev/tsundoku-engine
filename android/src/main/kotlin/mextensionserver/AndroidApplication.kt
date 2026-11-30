package mextensionserver

/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import eu.kanade.tachiyomi.AppModule
import tsundoku.android.AndroidTarget
import uy.kohesive.injekt.Injekt

private val applicationInitLock = Any()

@Volatile
private var applicationInitialized = false

/**
 * The Android target's `initApplication`, in Main.kt's place, so the
 * browser target's [tsundoku.browser.BrowserEngine] starts the engine here
 * unchanged. A phone has a real Application, a real main looper and a real
 * WebView, so there is nothing to start but the services extensions look
 * up: [appDir], [mainLooper] and [webView] are the desktop's concerns.
 */
@Suppress("UNUSED_PARAMETER")
fun initApplication(
    appDir: String?,
    mainLooper: Boolean = true,
    webView: Boolean = true,
) {
    synchronized(applicationInitLock) {
        if (applicationInitialized) return
        Injekt.importModule(AppModule(AndroidTarget.application))
        applicationInitialized = true
    }
}
