package tsundoku.android

/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import android.app.Application

/**
 * What the Android target is given by the app it runs in (doc/FORK.md, "The
 * Android target"): the real [Application], which the desktop engine has to
 * stand in for with AndroidCompat's.
 */
object AndroidTarget {
    @Volatile
    lateinit var application: Application
        internal set

    val started: Boolean get() = ::application.isInitialized
}
