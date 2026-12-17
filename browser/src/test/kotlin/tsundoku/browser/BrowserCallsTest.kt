package tsundoku.browser

/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * `submit` and `deliver`: the contract, which the JVM can pin even though it
 * can't show CheerpJ's scheduling. Every wait has a timeout, so a pool that
 * runs calls one at a time fails here rather than hangs.
 */
class BrowserCallsTest {
    companion object {
        private val dataDir = Files.createTempDirectory("tsundoku-browser-calls-test").toFile().apply { deleteOnExit() }
        private const val WAIT_S = 10L
    }

    private val delivered = LinkedBlockingQueue<Pair<String, String>>()

    private fun started(): String = BrowserEngine.start(dataDir.absolutePath, "https://app.example.org/engine")

    @BeforeTest
    fun setUp() {
        assertTrue(started().startsWith("""{"ok":true"""))
        BrowserEngine.deliverer = { id, answer -> delivered.put(id to answer) }
    }

    @AfterTest
    fun reset() {
        BrowserEngine.deliverer = null
        BrowserCalls.call = null
    }

    private fun next(): Pair<String, String> = assertNotNull(delivered.poll(WAIT_S, TimeUnit.SECONDS), "nothing was delivered")

    private fun assertNothingMore() = assertNull(delivered.poll(300, TimeUnit.MILLISECONDS), "a second delivery")

    @Test
    fun `submit answers before its call finishes, and the answer is delivered with its id`() {
        val release = CountDownLatch(1)
        BrowserCalls.call = { head, _ ->
            release.await(WAIT_S, TimeUnit.SECONDS)
            "200\n\n" + head.length
        }

        assertEquals("""{"ok":true}""", BrowserEngine.submit("call-1", "GET\n/\n", ""))
        assertNull(delivered.poll(200, TimeUnit.MILLISECONDS), "delivered before the call finished")

        release.countDown()
        assertEquals("call-1" to "200\n\n6", next())
        assertNothingMore()
    }

    @Test
    fun `as many calls as there are threads run at once, and one more waits for a thread`() {
        val threads = BrowserEngine.threads()
        val inside = AtomicInteger()
        val allIn = CountDownLatch(threads)
        val release = CountDownLatch(1)
        BrowserCalls.call = { head, _ ->
            inside.incrementAndGet()
            allIn.countDown()
            if (head != "extra") release.await(WAIT_S, TimeUnit.SECONDS)
            "200\n\n"
        }

        repeat(threads) { assertEquals("""{"ok":true}""", BrowserEngine.submit("$it", "held", "")) }
        // Only opens once every call is inside at the same time: against a
        // single thread (handle called serially) it never does.
        assertTrue(allIn.await(WAIT_S, TimeUnit.SECONDS), "the calls did not overlap")

        assertEquals("""{"ok":true}""", BrowserEngine.submit("extra", "extra", ""))
        Thread.sleep(300)
        assertEquals(threads, inside.get(), "a call ran with every thread busy")
        assertTrue(delivered.isEmpty())

        release.countDown()
        val ids = List(threads + 1) { next().first }
        assertEquals((List(threads) { "$it" } + "extra").toSet(), ids.toSet())
        assertNothingMore()
    }

    @Test
    fun `a call that fails is one 500 delivered`() {
        assertEquals("""{"ok":true}""", BrowserEngine.submit("broken", "", ""))

        val (id, answer) = next()
        assertEquals("broken", id)
        val frame = Frames.parseAnswer(answer)
        assertEquals(500, frame.status)
        assertTrue(String(frame.body).contains("FrameException"), String(frame.body))
        assertNothingMore()
    }

    @Test
    fun `a call before start is one 503 delivered`() {
        BrowserEngine.resetForTest()
        try {
            assertEquals("""{"ok":true}""", BrowserEngine.submit("early", "GET\n/\n", ""))
            val (id, answer) = next()
            assertEquals("early", id)
            assertEquals(503, Frames.parseAnswer(answer).status)
            assertNothingMore()
        } finally {
            started()
        }
    }

    @Test
    fun `a good call through the real handle is its answer, delivered once`() {
        assertEquals("""{"ok":true}""", BrowserEngine.submit("caps", "GET\n/capabilities\n", ""))

        val (id, answer) = next()
        assertEquals("caps", id)
        val frame = Frames.parseAnswer(answer)
        assertEquals(200, frame.status)
        assertTrue(String(frame.body).contains(""""webview":false"""))
        assertNothingMore()
    }

    @Test
    fun `a stand-in that throws is still one answer`() {
        BrowserCalls.call = { _, _ -> error("boom") }

        assertEquals("""{"ok":true}""", BrowserEngine.submit("thrown", "GET\n/\n", ""))
        val (id, answer) = next()
        assertEquals("thrown", id)
        assertEquals(500, Frames.parseAnswer(answer).status)
        assertNothingMore()
    }

    /** The pool's threads a stand-in ran on: a thread killed by a delivery would be replaced by a new one. */
    private val seen = Collections.newSetFromMap(ConcurrentHashMap<Thread, Boolean>())

    private fun answeringOk() {
        BrowserCalls.call = { _, _ ->
            seen += Thread.currentThread()
            "200\n\n"
        }
    }

    private fun assertNoThreadLost() {
        assertTrue(seen.size <= BrowserEngine.threads(), "${seen.size} threads for a pool of ${BrowserEngine.threads()}")
        assertTrue(seen.all { it.isAlive }, "a pool thread died")
    }

    @Test
    fun `a delivery that throws is dropped, and the threads go on`() {
        val refused = BrowserEngine.threads() * 2
        val tries = AtomicInteger()
        // "after" may be delivered on one thread while another is still on
        // its way to a refused delivery: count them by this, not by "after".
        val allTried = CountDownLatch(refused)
        BrowserEngine.deliverer = { id, answer ->
            if (id.startsWith("refused")) {
                tries.incrementAndGet()
                allTried.countDown()
                error("the page did not take it")
            }
            delivered.put(id to answer)
        }
        answeringOk()

        repeat(refused) { BrowserEngine.submit("refused-$it", "GET\n/\n", "") }
        BrowserEngine.submit("after", "GET\n/\n", "")

        assertEquals("after" to "200\n\n", next())
        assertTrue(allTried.await(WAIT_S, TimeUnit.SECONDS), "not every refused delivery was tried")
        assertNothingMore()
        assertEquals(refused, tries.get(), "a refused delivery was tried again")
        assertNoThreadLost()
    }

    @Test
    fun `with no deliverer the bare native fails on the JVM, and the threads go on`() {
        BrowserEngine.deliverer = null
        answeringOk()

        // No JavaScript here: each deliver is an UnsatisfiedLinkError, dropped.
        repeat(BrowserEngine.threads() * 2) { BrowserEngine.submit("unlinked-$it", "GET\n/\n", "") }
        Thread.sleep(500)

        BrowserEngine.deliverer = { id, answer -> delivered.put(id to answer) }
        BrowserEngine.submit("linked", "GET\n/\n", "")
        // An unlinked call still finishing may see the deliverer set; what
        // matters is that the next call is delivered.
        val got = generateSequence { delivered.poll(WAIT_S, TimeUnit.SECONDS) }.first { it.first == "linked" }
        assertEquals("200\n\n", got.second)
        assertNoThreadLost()
    }

    @Test
    fun `a missing id or head is refused at once, and nothing is delivered`() {
        assertTrue(BrowserEngine.submit(null, "GET\n/\n", "").startsWith("""{"error":"""))
        assertTrue(BrowserEngine.submit("no-head", null, "").startsWith("""{"error":"""))
        assertNothingMore()
    }

    @Test
    fun `a pool thread runs a deep regular expression without overflowing`() {
        // DeepStackAsyncRunnerTest's case: one recursion per repetition, about
        // 7 MB of stack, past a default thread's 1 MB.
        val longPage = "ab".repeat(10_000)
        val pattern = Regex("(?:a|b)*")
        BrowserCalls.call = { _, _ ->
            val matched = runCatching { pattern.matches(longPage) }
            if (matched.getOrNull() == true) "200\n\n" else "500\n\n${matched.exceptionOrNull()}"
        }

        BrowserEngine.submit("regex", "GET\n/\n", "")
        val (id, answer) = next()
        assertEquals("regex", id)
        assertEquals("200\n\n", answer)
    }

    @Test
    fun `threads answers the pool's size`() {
        assertEquals(BrowserCalls.THREADS, BrowserEngine.threads())
        // One thread would be handle again, run off the caller's thread.
        assertTrue(BrowserEngine.threads() in 2..8)
    }
}
