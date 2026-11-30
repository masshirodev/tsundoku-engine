package mextensionserver.impl

/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import dalvik.system.PathClassLoader
import tsundoku.android.AndroidTarget
import java.io.File
import java.security.MessageDigest
import java.util.Base64

/**
 * The Android target's extension loader, in the desktop one's place and with
 * its API, so the dispatch above it ([DalvikHandler][mextensionserver.controller.DalvikHandler],
 * [MihonInvoker]) is the desktop's unchanged (doc/FORK.md, "The Android
 * target").
 *
 * An extension is loaded as Mihon loads a private one: the APK kept in the
 * app's own storage, its dex read by a class loader. No dex2jar, no
 * AndroidCompat: the extension gets the real Android classes it was built
 * against.
 */
object MExtensionServerLoader {
    private const val MANGA_PACKAGE = "tachiyomi.extension"
    private const val ANIME_PACKAGE = "tachiyomi.animeextension"
    private const val METADATA_SOURCE_CLASS_SUFFIX = ".class"

    /**
     * Where loaded APKs are kept under their SHA-256, which is their handle
     * ([ApkStore]); set by [tsundoku.android.AndroidEngine.start]. A loaded
     * APK must be a file, and stay one: its classes are read from it for as
     * long as the extension lives.
     */
    @Volatile
    var apkDir: File? = null

    /** The desktop's converted-jar folder: nothing is converted here. Kept so the browser target's start compiles unchanged. */
    @Volatile
    var convertedJarDir: File? = null

    private val apkStore: ApkStore? get() = apkDir?.let(::ApkStore)

    // One instance per APK for the process's life, as on the desktop:
    // extensions keep pagination and other request state.
    private val loadedExtensions =
        ExtensionInstanceCache(
            keyOf = ::sha256,
            load = ::loadExtension,
            dispose = LoadedExtension::close,
        )

    class LoadedExtension(
        initialSources: List<Any>,
        val packageInfo: PackageInfo,
        val apkFile: File,
        private val classLoader: ClassLoader,
        private val sourceFactory: (() -> List<Any>)? = null,
        /** Its code uses android.webkit.WebView ([ApkDex]). */
        val usesWebView: Boolean = false,
    ) : AutoCloseable {
        @Volatile
        var sources: List<Any> = initialSources
            private set

        /** Whose classes the extension's are: its WebViews' incidents are told apart by it. */
        val loader: ClassLoader get() = classLoader

        /** As on the desktop: a configurable factory's sources are made again after its preferences change. */
        @Synchronized
        fun refreshFactorySources(): List<Any> {
            val createSources = sourceFactory ?: return sources
            val previous = sources
            val refreshed = createSources()
            previous
                .filterIsInstance<eu.kanade.tachiyomi.source.Source>()
                .forEach(MihonMetadataCache::remove)
            sources = refreshed
            return refreshed
        }

        // A dex class loader cannot be closed: its classes go when nothing
        // refers to them. Only what the engine keeps about the sources goes.
        override fun close() {
            sources
                .filterIsInstance<eu.kanade.tachiyomi.source.Source>()
                .forEach(MihonMetadataCache::remove)
        }
    }

    data class ExtensionInvocation<T>(
        val extensionId: String,
        val result: T,
    )

    class ExtensionNotLoadedException(
        extensionId: String,
    ) : IllegalStateException("Extension handle $extensionId is no longer loaded; resend the APK")

    fun <T> invokeWithExtension(
        base64Data: String?,
        extensionId: String?,
        block: (LoadedExtension) -> T,
    ): ExtensionInvocation<T> {
        val keyedResult =
            if (base64Data != null) {
                loadedExtensions.useAndGetKey(Base64.getDecoder().decode(base64Data), block)
            } else {
                val key = requireNotNull(extensionId) { "Either data or extensionId is required" }
                loadedExtensions.useByKeyOrStore(key, apkStore, block) ?: throw ExtensionNotLoadedException(key)
            }
        return ExtensionInvocation(keyedResult.key, keyedResult.value)
    }

    private fun loadExtension(apkData: ByteArray): LoadedExtension {
        val app = AndroidTarget.application
        val dir = apkDir ?: File(app.filesDir, "engine/apks")
        val key = sha256(apkData)
        // The store's file is the one loaded: a class loader reads from it
        // for as long as the extension lives, so it is never a temporary copy.
        ApkStore(dir).put(key, apkData)
        val apk = File(dir, "$key.apk")
        // Android 14 refuses to load code from a file its app can still write.
        apk.setReadOnly()

        val packageInfo =
            app.packageManager.getPackageArchiveInfo(apk.path, PackageManager.GET_META_DATA)
                ?: throw IllegalArgumentException("Not an APK Android can read")
        val metaData =
            packageInfo.applicationInfo?.metaData
                ?: throw IllegalArgumentException("No metadata in ${packageInfo.packageName}")
        val classNames =
            (
                metaData.getString(MANGA_PACKAGE + METADATA_SOURCE_CLASS_SUFFIX)
                    ?: metaData.getString(ANIME_PACKAGE + METADATA_SOURCE_CLASS_SUFFIX)
                    ?: throw IllegalArgumentException("No source class found in extension metadata")
            ).split(';').map(String::trim).filter(String::isNotEmpty)

        val classLoader = PathClassLoader(apk.path, app.classLoader)
        val instances =
            classNames.map { name ->
                val full = if (name.startsWith(".")) packageInfo.packageName + name else name
                Class.forName(full, false, classLoader).getDeclaredConstructor().newInstance()
            }
        val factories =
            instances.mapNotNull { instance ->
                when (instance) {
                    is eu.kanade.tachiyomi.source.SourceFactory -> instance::createSources
                    is eu.kanade.tachiyomi.animesource.AnimeSourceFactory -> instance::createSources
                    else -> null
                }
            }
        val sources =
            instances.flatMap { instance ->
                when (instance) {
                    is eu.kanade.tachiyomi.source.Source -> listOf(instance)
                    is eu.kanade.tachiyomi.source.SourceFactory -> instance.createSources()
                    is eu.kanade.tachiyomi.animesource.AnimeSource -> listOf(instance)
                    is eu.kanade.tachiyomi.animesource.AnimeSourceFactory -> instance.createSources()
                    else -> throw RuntimeException("Unknown source class type! ${instance.javaClass}")
                }
            }
        val sourceFactory: (() -> List<Any>)? =
            if (factories.isEmpty()) {
                null
            } else {
                {
                    instances.flatMap { instance ->
                        when (instance) {
                            is eu.kanade.tachiyomi.source.SourceFactory -> instance.createSources()
                            is eu.kanade.tachiyomi.animesource.AnimeSourceFactory -> instance.createSources()
                            else -> listOf(instance)
                        }
                    }
                }
            }
        return LoadedExtension(
            sources,
            packageInfo,
            apk,
            classLoader,
            sourceFactory,
            runCatching { ApkDex.usesWebView(apk) }.getOrDefault(false),
        )
    }

    private fun sha256(data: ByteArray): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(data)
            .joinToString(separator = "") { byte -> "%02x".format(byte) }

    fun cleanupTempFiles() {
        MihonImageProxy.clear()
        MihonVideoProxy.clear()
        MihonMetadataCache.clear()
        loadedExtensions.close()
    }
}
