package eu.kanade.tachiyomi.network

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import android.content.Context
import app.cash.quickjs.QuickJs
import eu.kanade.tachiyomi.util.lang.withIOContext

/** extensions-lib 1.4's JavaScript evaluator, on QuickJS for Android as Mihon ships it. */
class JavaScriptEngine(
    @Suppress("UNUSED_PARAMETER") context: Context,
) {
    @Suppress("UNUSED", "UNCHECKED_CAST")
    suspend fun <T> evaluate(script: String): T =
        withIOContext {
            QuickJs.create().use {
                it.evaluate(script) as T
            }
        }
}
