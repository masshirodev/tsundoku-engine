package eu.kanade.tachiyomi.network

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import android.content.Context
import android.webkit.WebSettings
import eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor
import eu.kanade.tachiyomi.network.interceptor.UncaughtExceptionInterceptor
import eu.kanade.tachiyomi.network.interceptor.UserAgentInterceptor
import okhttp3.Cache
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The Android target's client for extensions, with the desktop's API (the
 * dispatch hands it the client's User-Agent, cookies and solver). Its cache
 * is in the app's cache folder, its default User-Agent the WebView's, and
 * the User-Agent rule Mihon's ([UserAgentInterceptor]).
 */
class NetworkHelper(
    val context: Context,
) {
    val cookieJar = MemoryCookieJar()

    val client by lazy {
        OkHttpClient
            .Builder()
            .cookieJar(cookieJar)
            .addInterceptor(UncaughtExceptionInterceptor())
            .addInterceptor(UserAgentInterceptor(::defaultUserAgentProvider))
            .addInterceptor(CloudflareInterceptor())
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(2, TimeUnit.MINUTES)
            .cache(Cache(File(context.cacheDir, "network"), 5L * 1024 * 1024))
            .build()
    }

    val cloudflareClient by lazy { client }

    @Volatile
    private var defaultUserAgent: String =
        runCatching { WebSettings.getDefaultUserAgent(context) }.getOrDefault(DEFAULT_USER_AGENT)

    fun setUA(ua: String) {
        val trimmed = ua.trim()
        if (trimmed.isNotEmpty() && !trimmed.startsWith("Dart/", ignoreCase = true)) {
            defaultUserAgent = trimmed
        }
    }

    fun defaultUserAgentProvider() = defaultUserAgent

    fun userAgentFor(
        @Suppress("UNUSED_PARAMETER") url: HttpUrl,
    ) = defaultUserAgent

    /** A phone passes a site's check in a WebView, not through a solver: kept for the dispatch, unused. */
    fun setCloudflareProxyUrl(
        @Suppress("UNUSED_PARAMETER") url: String,
    ) {}

    fun cloudflareProxyUrlProvider() = ""

    fun hasSolvedClearance(
        @Suppress("UNUSED_PARAMETER") host: String,
    ): Boolean = false

    companion object {
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:136.0) Gecko/20100101 Firefox/136.0"
    }
}
