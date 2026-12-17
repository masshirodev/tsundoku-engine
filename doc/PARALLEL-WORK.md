## Wave 1 (2026-12-17): the browser engine runs several calls at once (c1139 in part), and request bodies stop filling a Windows %TEMP% (c1035, engine half)

- **Run by Kantoku**, loop 7, on this box: the first wave of this repository. All times are UTC, as the event log prints them. The outline, both briefs, the tempfiles worker and its review ran on `frialto-claude`; browserasync's first run hit that profile's 5-hour limit at 13:24:20 and moved to `ULTRA`, where its rest, both its reviews and this close ran. All `claude opus` at effort medium (`claude-opus-5-5`). Two cards, none left out.
  - Planning took 2.4 minutes, to 12:34:28.
  - tempfiles: a brief of 2.7 minutes, one run of 6.5 minutes (12:38:05 to 12:44:35), a review of 4.3 minutes, merged at 12:49:20.
  - browserasync, briefed on tempfiles' merge (12:49:36 to 12:53:07): a first run of 31 minutes on `frialto-claude`, cut by the quota, and 12 more on `ULTRA` (to 13:36:35), a review of 1.9 minutes, a second run of 3.3 minutes, a review of 1 minute, merged at 13:43:36.
  - From dispatch (12:34:50) to the last green gate (13:44:35) took 1 h 10 m. One seat, so the slots ran one after the other.

- **Slots:**
  - `tempfiles`: c1035, NanoHTTPD's temp files only (wave 59 of tsundoku took the launcher half), from `7933d344`.
  - `browserasync`: c1139, the engine half, from `8be8d97c`.

- **Landed:** two merges on `integrate/e1`, both pushed to `main`, two commits, 10 files, +1213/-10. Nothing under `AndroidCompat/`; `server/` gained one file and one constructor parameter.
  - `88b1708` (merge `8be8d97`): `EngineTempFiles`, a `TempFileManagerFactory` whose files are `mextensionserver-body-*.tmp`, opened by name with no stream held. A delete Windows refuses is kept quietly and retried at every later `clear()`, then by a shutdown hook after a GC; a sweep at start takes the engine's own files over an hour old and never `NanoHTTPD-*`. `MExtensionServerController` sets it. `EngineTempFilesTest.kt`, 5 tests. FORK.md: a row (`to send` upstream), "Request bodies on Windows", a "Not done yet" bullet.
  - `21f700a` (merge `ad0f1c1`): `BrowserCalls`, 4 daemon threads with 64 MB stacks, and `BrowserEngine.submit`, `threads()` and the native `deliver`; `start` and `handle` unchanged. `BrowserCallsTest.kt`, 11 tests. The headless `--probe=covers` in walk.mjs and worker.js, which plays the client. FORK.md "Calls at once", the contract, "Checked, and how"; browser/test/README.md.

- **Two premises were wrong.** c1035 guessed a body stream left open before `clear`. NanoHTTPD 2.3.1 maps any body over 1 KB into a `MappedByteBuffer` nobody can unmap, so closing a stream fixes nothing; the fix is a temp-file manager of the engine's own. And c1139's "a series answers in about the time it takes alone" did not hold on this box: CheerpJ's threads do overlap on network waits, but a series opened during covers took 3.7-5.7x a fresh one alone, the covers' frames sharing the one WebAssembly thread with it.

- **The probe**, MangaDex 1.6.0 through this box's HTTPS proxy relay, load average about 8 (warm runs): 32 covers 25.5 s with `handle`, 32.7 s with `submit` in Chromium 153; 38.2 s and 28.3 s in Firefox 155. Four downloads were open together for most of each run, but through the relay each took four times as long, so the gain was 1.3-1.8x in Firefox and none in Chromium. 16 details never overlapped. tempfiles' fix can't fail on Linux (unlink always succeeds), so it was proved with an injected refusal; the base test failed with the hook line out.

- **Review found** (tempfiles: round 1, merge; browserasync: round 1, round 2; round 2, merge).
  - browserasync, one medium held it: the doc blamed the source's rate limit for the details not overlapping. The engine itself serializes every `/dalvik` call to one extension under `ExtensionInstanceCache`'s `invocationLock` (lines 50 and 61), and `/image/` takes no such lock. Round 2 put the mechanism in four places in FORK.md and in the contract (at most one `/dalvik` per extension in flight), and fixed three lows: a race in the refused-delivery test (now a `CountDownLatch`), "four threads" presented as measured, and an "alone" baseline a cache could answer. One low left: calls to other extensions don't overlap an extension's first load, which holds the cache's global lock.
  - tempfiles, four lows: a race in the listener test, two `nanoWarnings` assertions that can't fail on Linux, docs giving a wrong reason for the lazy `open()` (2.3.1 never calls it), and "the next start removes them" where the sweep waits an hour.
  - Both reviews recorded 0 carded, so every low is filed now.

- **Gate**, two batches, each green on the first try. Batch 1 (`8be8d97c`, 12:49:35 to 12:51:20): identity 1 s, build 1m32s. Batch 2 (`ad0f1c10`, 13:43:50 to 13:44:35): identity 8 s, build 34 s. Nothing broken, flaky or pre-existing. The gate is `scripts/test.sh build` and runs no browser, so the probe's numbers rest on the worker's runs, re-read against its logs by the round-2 review. Both batches pushed to `main`.

- **Predictions graded:**
  - (1) right. The body stream was not it; the `MappedByteBuffer` was, and the fix is a `TempFileManagerFactory`.
  - (2) right. Not reproducible on Linux, an injected failing delete, and the Zen run stays with `Action needed`.
  - (3) half right. `submit`/`deliver` landed with exactly those JVM tests (returns before the call ends, overlap with a slow stand-in, one delivery per id on failure). But the 32-cover before/after was measured in full, in both Chromium and Firefox.
  - (4) wrong. A throwing `deliver` is caught and dropped and the threads have 64 MB stacks, both built in from the start. The review caught a wrong explanation instead: the per-extension lock.
  - (5) right. `start` and `handle` kept their signatures, and both batches passed the gate first time. No lint round-trip shows in the events or the notes.
  - Overall: three right, one half, one wrong.

- **Lesson:**
  - Before explaining a measurement by the remote site, read the engine's own locks. The details result had its cause in `ExtensionInstanceCache` all along, and the rate-limit guess would have sent the next worker after a false lead.
  - A card's "Done when" for a client of this engine can't close here. c1139 needed its tsundoku half; cut such cards into an engine card and a client card before the wave, as wave 59 of tsundoku learned with c1035.
  - A fix only Windows can show needs a test that fails at the base on Linux anyway: tempfiles' listener test checks the body went through the engine's manager, which the base cannot do.
  - Two slots on one seat ran one after the other, and a single profile's 5-hour limit cut the longer one. Move a long probe slot first, or onto the fresher profile.

- **Board:**
  - Partial: c1139 (the engine half landed; tsundoku's engine-worker.js and engine-queue.js, its browser test and a build with the new engine-browser.jar remain, and the "alone" bar is not met); c1035 (both halves now landed; a release with the new engine.jar and the Zen run remain, `Action needed`).
  - Filed:
    - FORK.md: other extensions' calls wait out an extension's first load;
    - load an extension outside the cache's global lock;
    - a series during covers takes 3.7-5.7x its time alone (`Owner decision`);
    - CheerpJ and the 64 MB thread stack;
    - `handle` re-entered concurrently, untested;
    - EngineTempFilesTest's listener race and its Linux-blind assertions;
    - EngineTempFiles' wording on `open()` and the hour-old sweep;
    - send EngineTempFiles upstream;
    - old `NanoHTTPD-*` files in friends' %TEMP% (`Owner decision`).
  - For the owner:
    - c1035: build a tsundoku release with this engine.jar, then the Zen run (`ops/winvm/zen.sh`): no `could not delete` in engine.log, no `mextensionserver-body-*` left in %TEMP% after the engine stops, and wave 59's UTF-8 Japanese check.
    - c1139: the bar "about the time it takes alone" needs your call (the filed card's options) before the tsundoku half is built against it.
