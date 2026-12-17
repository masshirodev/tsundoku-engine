package mextensionserver.controller

/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import fi.iki.elonen.NanoHTTPD
import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The listener's temporary files: where NanoHTTPD keeps a request body while
 * it is parsed.
 *
 * NanoHTTPD's own manager can't remove its files on Windows. `parseBody` puts
 * any body over 1 KB in a temporary file and reads it back through a memory
 * mapping it never releases (the buffer is a local of `parseBody`), and
 * `DefaultTempFile` holds a stream open on the file from creation. Windows
 * refuses to delete a file that is mapped until the buffer is garbage
 * collected, so every such request logged a stack trace ("could not delete
 * temporary file") and left its file in the temporary folder for good, since
 * nothing tried again. Linux and macOS delete a mapped file without complaint.
 *
 * Here a refused delete is expected, not an error: the file is kept in a
 * process-wide set and tried again after every later request, by when the
 * buffer has usually been collected; what is still left at exit is tried once
 * more after a collection, and what even that leaves is removed by the next
 * start's sweep. The files carry a prefix of the engine's own, so the sweep
 * never touches another program's.
 *
 * [dir] is the temporary folder (by default `java.io.tmpdir`, as NanoHTTPD's).
 * [delete] removes a file and says whether it is gone; tests stand in for it
 * to refuse, as Windows does.
 */
class EngineTempFiles(
    private val dir: File = File(System.getProperty("java.io.tmpdir")),
    private val delete: (File) -> Boolean = File::delete,
) : NanoHTTPD.TempFileManagerFactory {
    init {
        sweep()
    }

    override fun create(): NanoHTTPD.TempFileManager = Manager()

    private fun retryPending() {
        pending.forEach { file -> if (gone(file)) pending.remove(file) }
    }

    /**
     * Removes files with the engine's prefix left by an earlier run. Only old
     * ones: another engine may be running from the same folder (a desktop
     * beside a test suite or a container), and a file is in use only while
     * its request's body is read, seconds at most.
     */
    private fun sweep() {
        val now = System.currentTimeMillis()
        runCatching {
            Files.newDirectoryStream(dir.toPath(), "$PREFIX*").use { entries ->
                entries
                    .map { it.toFile() }
                    .filter { it.isFile && now - it.lastModified() > SWEEP_AGE_MS }
                    .forEach { gone(it) }
            }
        }.onFailure { logger.debug(it) { "Could not sweep $dir for old request bodies" } }
    }

    private fun gone(file: File): Boolean = delete(file) || !file.exists()

    private fun release(file: File) {
        if (gone(file)) return
        pending.add(file)
        if (refusalSeen.compareAndSet(false, true)) {
            logger.debug { "The system refused to delete a request body still mapped ($file); it is tried again later" }
        }
    }

    private inner class Manager : NanoHTTPD.TempFileManager {
        private val files = mutableListOf<BodyFile>()

        override fun createTempFile(filenameHint: String?): NanoHTTPD.TempFile {
            dir.mkdirs()
            val file = BodyFile(Files.createTempFile(dir.toPath(), PREFIX, ".tmp").toFile())
            synchronized(files) { files.add(file) }
            return file
        }

        override fun clear() {
            synchronized(files) { files.toList().also { files.clear() } }.forEach { it.delete() }
            retryPending()
        }
    }

    /**
     * Unlike NanoHTTPD's, opens its stream only when asked: `parseBody` opens
     * the file by name and never asks, and only a multipart upload writes
     * through [open].
     */
    private inner class BodyFile(
        private val file: File,
    ) : NanoHTTPD.TempFile {
        private var stream: OutputStream? = null

        override fun getName(): String = file.absolutePath

        @Synchronized
        override fun open(): OutputStream = stream ?: FileOutputStream(file).also { stream = it }

        override fun delete() {
            synchronized(this) {
                runCatching { stream?.close() }
                stream = null
            }
            release(file)
        }
    }

    companion object {
        /** Distinct from the loader's working folder, `mextensionserver<digits>`. */
        const val PREFIX = "mextensionserver-body-"

        /** Past any request's parse by far, so the sweep can't take a file in use. */
        const val SWEEP_AGE_MS = 60 * 60 * 1000L

        private val logger = KotlinLogging.logger {}
        private val pending: MutableSet<File> = ConcurrentHashMap.newKeySet()
        private val refusalSeen = AtomicBoolean()

        init {
            // File.deleteOnExit can't stand in: it can't be called once
            // shutdown has begun, and called at each refusal it keeps every
            // name for the process's life. This tries after a collection,
            // which is what releases a mapping.
            Runtime.getRuntime().addShutdownHook(
                Thread({ releaseAtExit(File::delete, System::gc) }, "engine-temp-files"),
            )
        }

        /** What is still pending, once more after [collect]; answers what is left. */
        internal fun releaseAtExit(
            delete: (File) -> Boolean,
            collect: () -> Unit,
            waitMs: Long = 500,
        ): Set<File> {
            fun retry() = pending.forEach { if (delete(it) || !it.exists()) pending.remove(it) }
            retry()
            if (pending.isEmpty()) return emptySet()
            collect()
            // A collected buffer is unmapped by its cleaner, on another thread.
            val until = System.currentTimeMillis() + waitMs
            while (true) {
                retry()
                if (pending.isEmpty() || System.currentTimeMillis() >= until) break
                Thread.sleep(50)
            }
            val left = pending.toSet()
            if (left.isNotEmpty()) {
                logger.info { "Left ${left.size} request body file(s) in the temporary folder; the next start removes them" }
            }
            return left
        }
    }
}
