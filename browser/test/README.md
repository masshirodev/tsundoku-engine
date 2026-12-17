# The browser target's headless check

A manual check, not part of `scripts/test.sh`: it reaches real sources. It
loads `engine-browser.jar` into CheerpJ in a dedicated worker, in headless
Chromium or Firefox, starts the engine with `BrowserEngine.start`, and walks
several extensions through `BrowserEngine.handle` with the calls tsundoku's
client makes: `getPopularManga` (two pages), `getSearchManga`,
`getDetailsManga`, `getChapterList`, `getPageList`, and one page image
through the engine's `/image/` proxy. The first call sends the APK, so it
also converts it with dex2jar, in the browser.

What it stands in for, and how:

- **The fetcher extension.** The worker's `fetchNative` posts each request
  frame to this server's `/__fetch`, which fetches it with Node's `fetch` (no
  CORS, any header) and answers the frame, with `X-Tsundoku-Final-Url`.
  Node's TLS is not a browser's, so the walk gives the engine a non-browser
  User-Agent: MangaDex's API refuses a browser's User-Agent over another TLS
  (403), which a real browser never shows.
- **The page's script runner.** The worker's `evaluateNative` runs an
  extension's JavaScript in a worker made from a `data:` URL, which has an
  opaque origin, with a 30 s limit (`page/worker.js`). That is also how the
  app should do it.

| File               | What                                                                                       |
| ------------------ | ------------------------------------------------------------------------------------------ |
| `extensions.json`  | The extensions walked, one per kind (plain HTML, JSON API, ProtoBuf, QuickJS), and their source |
| `walk.mjs`         | The walk, over any `handle(head, bodyBase64)`; `covers`, the calls-at-once probe           |
| `page/worker.js`   | CheerpJ, the natives, the engine and the walk, in a dedicated worker; `submit`'s client side |
| `page/index.html`  | Starts the worker and reports what it says                                                 |
| `server.mjs`       | Serves the page, the jar (with HTTP Range), the APKs; `/__fetch`; `/__results`             |
| `run.mjs`          | Playwright: a cold run and a warm one in the same profile, timings as JSON                 |
| `desktop.mjs`      | The same walk against the desktop shadow jar over HTTP: the baseline to compare with       |

## Running it

```sh
# the slim jar, from the repository's root
./gradlew :browser:slimJar && ./gradlew --stop

cd browser/test
npm install                      # Playwright; its browsers: npx playwright install chromium firefox
# the APKs, from Keiyoushi's index.json (each extension's apkUrl), into data/ext/<name>.apk
node run.mjs chromium            # cold, then warm: the extensions converted before are reused
node run.mjs firefox
node run.mjs chromium --only=mangahere --runs=1
node run.mjs chromium --probe=start      # start-up only
node run.mjs chromium --probe=quickjs    # QuickJs as extensions call it, no source
node run.mjs chromium --noLooper         # start without the Android main looper
node run.mjs chromium --only=mangadex --probe=covers --runs=2   # calls at once, below

# the baseline
(cd .. && cd .. && ./gradlew :server:shadowJar && ./gradlew --stop)
node desktop.mjs ../../server/build/MExtensionServer-*.jar
```

Behind an HTTPS proxy, run with `NODE_USE_ENV_PROXY=1`, so the relay's
`fetch` goes through it (without, MangaDex answered 403 on this box).

## Calls at once (`--probe=covers`)

`BrowserEngine.submit` runs calls on the engine's own threads and answers
each through the `deliver` native (`doc/FORK.md`, "Calls at once").
`page/worker.js` registers `Java_tsundoku_browser_BrowserEngine_deliver` and
plays the client's part as tsundoku's worker is to: its own queue, page
calls before covers, each `submit` awaited before the next, and no more
calls in flight than `BrowserEngine.threads()`. `covers` in `walk.mjs`
(over any `handle` and `submit`) takes one extension, the first `--only`
names, and needs one whose popular pages give at least 96 `/image/`
covers (MangaDex does). It measures:

1. 32 covers through `handle`, one at a time: today's client;
2. 32 others through `submit`, 4 in flight;
3. 16 series' details each way, small calls whose time is nearly all the
   round trip;
4. one series' details alone, and others asked while 16 covers run, put
   ahead of the covers still waiting: once with every thread open to covers,
   once with one held back for page calls.

Every batch takes different covers, so none is answered from a cache
another filled. The first popular page converts the extension, so with
`--runs=2` the warm run's numbers are the ones to read. `run.mjs` prints
them under `probe`; with `TRACE=1`, `server.mjs` logs each relayed fetch
with its time, which shows how many were open at once.

Run with MangaDex 1.6.0 in Chromium 153 and Firefox 155, one browser at a
time, at a load average of about 8 on 20 threads; the numbers and what they
answer are in `doc/FORK.md`, "Checked, and how". In short: the engine's
threads do overlap on network waits in both browsers, but through this
box's relay four downloads at once took four times as long each, so the
covers gained 1.3-1.8x in Firefox and nothing in Chromium; the details did
not overlap at all, since the engine runs one extension's `/dalvik` calls
one at a time (upstream's per-instance lock in `ExtensionInstanceCache`),
while `/image/` takes no lock; and a series opened during covers took
3.7-5.7 times as long as a series alone in the warm runs. A few pooled
covers came back `404 Image not found`: the relay's `fetch` failed on them,
not the engine.

`data/` (gitignored) holds the APKs, the browser profiles while a run lasts,
and the desktop engine's folder. Keep it here rather than in `/tmp`, which
may be memory.

CheerpJ comes from its CDN, as its free licence requires, with the "Built
with CheerpJ" credit on the page.
