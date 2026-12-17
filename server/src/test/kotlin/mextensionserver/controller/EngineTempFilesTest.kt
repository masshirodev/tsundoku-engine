package mextensionserver.controller

/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import fi.iki.elonen.NanoHTTPD
import org.slf4j.LoggerFactory
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.util.Collections
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import ch.qos.logback.classic.Level as LogbackLevel
import ch.qos.logback.classic.Logger as LogbackLogger

class EngineTempFilesTest {
    // The test's own folder: other tests' listeners write to java.io.tmpdir
    // at the same time.
    private val dir: File = Files.createTempDirectory("engine-temp-files-test").toFile()

    private val nanoLogger = Logger.getLogger(NanoHTTPD::class.java.name)
    private val nanoWarnings = Collections.synchronizedList(mutableListOf<LogRecord>())
    private val nanoHandler =
        object : Handler() {
            override fun publish(record: LogRecord) {
                if (record.level.intValue() >= Level.WARNING.intValue()) nanoWarnings.add(record)
            }

            override fun flush() {}

            override fun close() {}
        }
    private val ownLogger = LoggerFactory.getLogger(EngineTempFiles::class.java) as LogbackLogger
    private val ownEvents = ListAppender<ILoggingEvent>()

    private var controller: MExtensionServerController? = null

    @BeforeTest
    fun listen() {
        nanoLogger.addHandler(nanoHandler)
        ownEvents.start()
        ownLogger.addAppender(ownEvents)
    }

    @AfterTest
    fun cleanUp() {
        controller?.pause()
        nanoLogger.removeHandler(nanoHandler)
        ownLogger.detachAppender(ownEvents)
        dir.deleteRecursively()
    }

    private fun ownWarnings() = ownEvents.list.filter { it.level.isGreaterOrEqual(LogbackLevel.WARN) }

    @Test
    fun `a refused delete is kept quietly and tried again after a later request`() {
        var refuse = true
        val files = EngineTempFiles(dir, delete = { !refuse && it.delete() })
        val manager = files.create()
        val body = File(manager.createTempFile(null).name)
        assertTrue(body.isAbsolute, "parseBody opens the file by this name")
        assertTrue(body.name.startsWith(EngineTempFiles.PREFIX))
        assertTrue(body.exists())

        manager.clear()

        assertTrue(body.exists(), "the refusal stood")
        assertEquals(emptyList(), nanoWarnings)
        assertEquals(emptyList(), ownWarnings())

        refuse = false
        files.create().clear()

        assertFalse(body.exists(), "a later request's clear tried it again")
    }

    @Test
    fun `a multipart upload writes through open, and delete closes the stream`() {
        val manager = EngineTempFiles(dir).create()
        val file = manager.createTempFile("upload.bin")
        file.open().write(byteArrayOf(1, 2, 3))
        assertEquals(3, File(file.name).length())

        manager.clear()

        assertEquals(emptyList(), dir.listFiles()!!.toList())
    }

    @Test
    fun `what is still refused at exit is tried after a collection, and named once if left`() {
        var refuse = true
        val manager = EngineTempFiles(dir, delete = { !refuse && it.delete() }).create()
        val body = File(manager.createTempFile(null).name)
        manager.clear()

        val left = EngineTempFiles.releaseAtExit(delete = { false }, collect = {}, waitMs = 0)
        assertTrue(body in left)
        assertEquals(1, ownEvents.list.count { it.formattedMessage.startsWith("Left ") })

        var collected = false
        refuse = false
        val after =
            EngineTempFiles.releaseAtExit(
                delete = { collected && it.delete() },
                collect = { collected = true },
            )
        assertEquals(emptySet(), after)
        assertFalse(body.exists())
    }

    @Test
    fun `the sweep takes old files of the engine's own, and nothing else`() {
        val old = File(dir, "${EngineTempFiles.PREFIX}old.tmp").apply { writeText("x") }
        old.setLastModified(System.currentTimeMillis() - EngineTempFiles.SWEEP_AGE_MS - 60_000)
        val fresh = File(dir, "${EngineTempFiles.PREFIX}fresh.tmp").apply { writeText("x") }
        val foreign = File(dir, "NanoHTTPD-123.tmp").apply { writeText("x") }
        foreign.setLastModified(System.currentTimeMillis() - EngineTempFiles.SWEEP_AGE_MS - 60_000)

        EngineTempFiles(dir)

        assertFalse(old.exists())
        assertTrue(fresh.exists())
        assertTrue(foreign.exists())
    }

    @Test
    fun `the listener keeps a request body in the engine's files, and removes it`() {
        val seen = Collections.synchronizedList(mutableListOf<File>())
        val files = EngineTempFiles(dir, delete = { seen.add(it) && it.delete() })
        val server = MExtensionServerController(bindHost = "127.0.0.1", token = null, tempFiles = files)
        controller = server
        server.start(0)

        // parseBody keeps anything over 1 KB in a temporary file.
        val body = """{"method":"x","padding":"${"a".repeat(2048)}"}"""
        val connection = URI("http://127.0.0.1:${server.getPort()}/dalvik").toURL().openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use { it.write(body.toByteArray()) }
        connection.responseCode
        connection.disconnect()

        // The session clears its files after the answer is sent.
        val until = System.currentTimeMillis() + 5_000
        while (seen.isEmpty() && System.currentTimeMillis() < until) Thread.sleep(20)

        assertTrue(seen.isNotEmpty(), "the body went through the engine's temporary files")
        assertTrue(seen.all { it.parentFile == dir && it.name.startsWith(EngineTempFiles.PREFIX) }, "$seen")
        assertEquals(emptyList(), dir.listFiles()!!.toList())
        assertEquals(emptyList(), nanoWarnings)
    }
}
