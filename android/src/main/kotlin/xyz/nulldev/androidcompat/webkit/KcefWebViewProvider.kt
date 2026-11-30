package xyz.nulldev.androidcompat.webkit

/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/**
 * The Android target's stand-in: Mangayomi's WebView bridge port means
 * nothing where extensions get the system WebView, so it is kept and unused.
 */
object KcefWebViewProvider {
    @Volatile
    var bridgePort: Int = 0
}
