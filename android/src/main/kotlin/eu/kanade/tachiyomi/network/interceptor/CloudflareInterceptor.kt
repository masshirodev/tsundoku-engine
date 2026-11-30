package eu.kanade.tachiyomi.network.interceptor

/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import okhttp3.Interceptor
import okhttp3.Response

/**
 * The Android target's. Extensions look for an interceptor of this name in
 * the client they are given before they build their own ("CloudflareInterceptor
 * must be present in default client"). Mihon's opens a challenged page in a
 * WebView and takes its cookies; until the Android target does that, this
 * one passes every request through.
 */
class CloudflareInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response = chain.proceed(chain.request())
}
