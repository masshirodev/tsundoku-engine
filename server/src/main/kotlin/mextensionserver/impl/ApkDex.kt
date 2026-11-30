package mextensionserver.impl

/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import java.io.File
import java.util.zip.ZipFile

/**
 * What an APK's dex says without loading it. Kept apart from
 * [WebViewSupport], which is the desktop's WebView, because the Android
 * target asks the same question of the APKs it loads (doc/FORK.md, "The
 * Android target").
 */
object ApkDex {
    private val webViewClass = "Landroid/webkit/WebView;".toByteArray()

    /**
     * Whether an APK's code names android.webkit.WebView. A dex file keeps
     * every type it refers to as a descriptor string, minified or not, so a
     * byte search finds it without converting anything.
     */
    fun usesWebView(apk: File): Boolean =
        ZipFile(apk).use { zip ->
            zip
                .entries()
                .asSequence()
                .filter { it.name.matches(Regex("classes\\d*\\.dex")) }
                .any { entry -> zip.getInputStream(entry).use { contains(it.readBytes(), webViewClass) } }
        }

    private fun contains(
        haystack: ByteArray,
        needle: ByteArray,
    ): Boolean {
        val last = haystack.size - needle.size
        outer@ for (start in 0..last) {
            for (offset in needle.indices) {
                if (haystack[start + offset] != needle[offset]) continue@outer
            }
            return true
        }
        return false
    }
}
