package eu.kanade.tachiyomi.network.interceptor

/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

/**
 * The Android target's, with Mihon's rule rather than the desktop's: an
 * extension's own User-Agent stands, and a request with none gets the
 * default. The desktop puts the client's over the extension's, since
 * tsundoku sends one with every call; on a phone a source that checks its
 * own then refuses the request. Extensions look this class up by name in the
 * client they are given, so it keeps the name and the desktop's constructors.
 */
class UserAgentInterceptor(
    private val userAgentProvider: (HttpUrl) -> String,
) : Interceptor {
    constructor(userAgentProvider: () -> String) : this({ _ -> userAgentProvider() })

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.header("User-Agent").isNullOrBlank()) return chain.proceed(request)
        val ua = userAgentProvider(request.url).trim()
        if (ua.isEmpty()) return chain.proceed(request)
        return chain.proceed(request.newBuilder().header("User-Agent", ua).build())
    }
}
