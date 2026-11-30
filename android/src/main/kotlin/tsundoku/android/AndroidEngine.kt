package tsundoku.android

/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import android.app.Application
import mextensionserver.impl.MExtensionServerLoader
import tsundoku.browser.BrowserEngine
import java.io.File

/**
 * The engine inside tsundoku's Android app (doc/FORK.md, "The Android
 * target"): the browser target's [BrowserEngine], on the real Android. The
 * app sends each request its server would have sent the engine over HTTP to
 * [handle] as a frame, and gets a frame back; the routes, the dispatch and
 * the proxies are the desktop's. What differs is underneath: extensions
 * loaded by Android's class loader, the real Application, WebView and main
 * looper, and the network classes in this target.
 */
object AndroidEngine {
    /**
     * Starts the engine once; later calls answer at once. [dataDir] holds the
     * engine's files (loaded APKs under apks/, under their SHA-256);
     * [selfOrigin] is where its /image/ and /video/ URLs point, which the app
     * routes back to [handle]. Answers `{"ok":true,"ms":<n>}` or
     * `{"error":"<text>"}`.
     */
    @JvmStatic
    fun start(
        application: Application,
        dataDir: File,
        selfOrigin: String?,
    ): String {
        AndroidTarget.application = application
        MExtensionServerLoader.apkDir = File(dataDir, "apks")
        return BrowserEngine.start(dataDir.absolutePath, selfOrigin)
    }

    /** One request, as a frame; see [BrowserEngine.handle]. Never throws. */
    @JvmStatic
    fun handle(
        head: String,
        bodyBase64: String?,
    ): String = BrowserEngine.handle(head, bodyBase64)
}
