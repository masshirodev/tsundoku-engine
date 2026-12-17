package tsundoku.browser

/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * The machinery behind [BrowserEngine.submit] and [BrowserEngine.deliver]
 * (`doc/FORK.md`, "Calls at once"): calls run on threads of the engine's own
 * and their answers go back to JavaScript as they finish.
 *
 * Most of a call's time is the network, and the engine spends it in the
 * async native `BrowserTransport.fetchNative`, where its Java thread waits
 * and does nothing. [BrowserEngine.handle] runs on the thread of the
 * JavaScript call into Java, and CheerpJ takes one such call at a time, so a
 * client calling it serially waits out every round trip one after another.
 * Each call here gets a Java thread instead, and CheerpJ can run another
 * Java thread while one waits on its fetch.
 */
internal object BrowserCalls {
    /**
     * The pool's size. Small and fixed: CheerpJ runs Java threads one at a
     * time on the page's one WebAssembly thread, so more threads overlap more
     * network waits but add no computing, and every call in flight holds its
     * answer, a whole frame, in memory. Four keep a browse grid's covers
     * several at a time, and still leave a call the client puts first
     * (opening a series) a thread within one call's time.
     */
    const val THREADS = 4

    /**
     * The desktop's request threads' stack (`DeepStackAsyncRunner.STACK_BYTES`,
     * internal to `:server`, so repeated here): extensions run on the call's
     * thread, and the JVM's regex recurses once per repetition, so a pattern
     * an extension runs over a whole page overflows the default 1 MB. Reserved,
     * not committed: a thread only uses what it touches.
     */
    const val STACK_BYTES = 64L * 1024 * 1024

    /** Tests only: runs in place of [BrowserEngine.handle]. */
    @Volatile
    internal var call: ((head: String, bodyBase64: String?) -> String)? = null

    private val threadCount = AtomicLong()

    /** Made on the first submit, so a client that only calls `handle` starts no thread. */
    private val pool: ExecutorService by lazy {
        ThreadPoolExecutor(
            THREADS,
            THREADS,
            0L,
            TimeUnit.MILLISECONDS,
            // Unbounded, since the client keeps no more calls in flight than
            // there are threads (its own queue decides the order): this one is
            // meant to stay empty.
            LinkedBlockingQueue(),
        ) { runnable ->
            Thread(null, runnable, "tsundoku-engine call #${threadCount.incrementAndGet()}", STACK_BYTES).apply {
                isDaemon = true
            }
        }
    }

    /**
     * Queues the call and answers at once: `{"ok":true}`, or `{"error":...}`
     * when it was not taken, and then there will be no delivery for [id].
     * Never throws, and never delivers from here: that would be a call from
     * Java into JavaScript while JavaScript's own call into Java still runs.
     */
    fun submit(
        id: String?,
        head: String?,
        bodyBase64: String?,
    ): String =
        try {
            when {
                id == null -> """{"error":"No call id"}"""
                head == null -> """{"error":"No request head"}"""
                else -> {
                    pool.execute { deliver(id, run(head, bodyBase64)) }
                    """{"ok":true}"""
                }
            }
        } catch (error: Throwable) {
            // Refused by the pool, or out of memory: the task never ran, so
            // nothing will be delivered for this id.
            try {
                """{"error":${BrowserEngine.jsonString(error.toString())}}"""
            } catch (_: Throwable) {
                """{"error":"The call was not taken"}"""
            }
        }

    private fun run(
        head: String,
        bodyBase64: String?,
    ): String =
        try {
            (call ?: BrowserEngine::handle).invoke(head, bodyBase64)
        } catch (_: Throwable) {
            // handle never throws; only a stand-in can. Still one answer.
            "500\n\n"
        }

    /**
     * Exactly one delivery per accepted id. A delivery that throws is
     * dropped, not retried: the JavaScript side has already failed to take
     * the answer, and a second attempt would be a second answer to one id.
     * Catching it keeps this thread alive for the next call.
     */
    private fun deliver(
        id: String,
        answer: String,
    ) {
        try {
            val hook = BrowserEngine.deliverer
            if (hook != null) hook(id, answer) else BrowserEngine.deliver(id, answer)
        } catch (_: Throwable) {
        }
    }
}
