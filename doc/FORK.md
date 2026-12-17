# This fork

tsundoku-engine is a pinned fork of
[kodjodevf/M-Extension-Server](https://github.com/kodjodevf/M-Extension-Server)
(MPL-2.0), the headless engine that runs Mihon and Aniyomi extensions for
[tsundoku](https://github.com/masshirodev/tsundoku). Why this engine and not
one of our own, and what it was measured doing, is in tsundoku's
[`doc/EXTENSION-ENGINE.md`](https://github.com/masshirodev/tsundoku/blob/main/doc/EXTENSION-ENGINE.md)
("Why a fork of M-Extension-Server"). This file is what differs from
upstream, and how to follow it.

## Pinned at

Upstream `775a6fd` (2026-10-28, "feat(webview): secure WebView stubs and
bridge headless resolution to Mangayomi"). Everything after it on `main` is
ours.

## What differs, and why

| Change                                                                                 | Why                                                                                                                                                                                                                                                                                                                                                                                                                                         | Upstream?              |
| -------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------- |
| QuickJs reads the result after the whole `QUICJS_RESULT:` marker                       | It read from index 7 of a 14-character marker, so every JavaScript result failed to parse: every extension that evaluates JS broke (a source's page list, for one).                                                                                                                                                                                                                                                                                 | to send                |
| QuickJs takes the last result marker, not the first                                    | The runner's stdout accumulates, so a reused instance answered every call with its first result. Found writing the test for the fix above.                                                                                                                                                                                                                                                                                                  | to send                |
| Injekt provides `ProtoBuf` under its own type                                          | Mihon's app module does; protobuf sources died in a static initialiser without it.                                                                                                                                                                                                                                                                                                                                             | to send                |
| NewPipe Extractor and `/youtube/resolve` removed                                       | NewPipe is GPLv3, so a jar with it is GPLv3 as a whole. tsundoku has no YouTube-backed sources. `/capabilities` reports `"youtubeResolver":false`.                                                                                                                                                                                                                                                                                          | no (upstream wants it) |
| `ENGINE_TOKEN`: a bearer token on every route but `/`                                  | No endpoint was authenticated, `/stop` stops the server, and the proxies fetch through each source's client and cookies.                                                                                                                                                                                                                                                                                                                    | could offer            |
| `ENGINE_APK_DIR`: loaded APKs kept under their handle                                  | Handles lived in memory only, so every restart meant a 409 per source and every APK resent and reconverted.                                                                                                                                                                                                                                                                                                                                 | could offer            |
| `ENGINE_HOST`: the address to listen on                                                | NanoHTTPD bound every interface. In a container that is published to localhost only; run on a desktop (tsundoku's native bundle) it put the engine on the LAN and raised a firewall prompt.                                                                                                                                                                                                                                                 | could offer            |
| `filterSchemaManga` / `filterSchemaAnime`: a source's filters, typed                   | `filtersManga` returns the FilterList as Jackson dumps it: no type, and each extension's minified fields (`a`, `b`, ...) beside the base ones, so a client can only guess a tri-state from a header, and a Select's values may be objects. These say each filter's type from its base class, and give every label as the toString Mihon's UI draws (`impl/FilterSchema.kt`). `filtersManga` is untouched; filters still go back in by name. | could offer            |
| `GET /challenges`: hosts whose browser check is being solved, and when each last was   | A first call through a Cloudflare check takes 20-45 s, and nothing told the client why. `ChallengeLog` (beside `CloudflareInterceptor`) records the host while its solve runs and when it last succeeded; tsundoku asks while it waits and names the check at once. In memory only.                                                                                                                                                         | could offer            |
| Anime posters go through the `/image/` proxy, as manga posters do                      | Anime thumbnails came back as the site's bare URL, so a site that answers only the extension's client got nothing: one source's posters answer a plain request with a Cloudflare 403. The poster entry now holds a client and headers rather than an `HttpSource`, so an `AnimeHttpSource` fits too (`registerAnimePoster`, `bridgeAnime`).                                                                                                  | to send                |
| A dex allocation is restored when any ancestor was written, not only the direct parent | R8 drops trivial constructors all the way up a chain (legal on ART), and dex2jar then writes `new-instance Child` plus `Object.<init>` as `new Object`. `repairAllocation` put the type back only when the class extended Object directly, so a Kotlin `object` under an abstract base failed in `<clinit>`: "Type 'java/lang/Object' is not assignable to 'p'" (seen in two sources' extensions).                  | to send                |
| The bytecode repairs analyse a method with stack headroom, and say when they skip one | dex2jar can record a `max_stack` one short of what ASM's Analyzer needs, and ASM's own recount (`COMPUTE_MAXS`) agrees with dex2jar. The Analyzer then refused the method, and every repair skipped it in silence (`runCatching { }.getOrNull()`), so an erased allocation in it stayed `new Object` and the JVM refused the class: a source's extension, `h.intercept` @387, "Type 'java/lang/Object' is not assignable to 'x'". The analysis now runs with 16 slots of headroom (the declared size is put back; `transform()` writes the real one), and a skipped method is logged as a warning. | to send |
| Episodes carry their picture (`preview_url`), through the `/image/` proxy              | `JEpisode` dropped Aniyomi's `SEpisode.preview_url`, so tsundoku's episode list had no pictures even from extensions that set one. It goes through the poster proxy (`bridgeEpisode`) for the same reason posters do. The field is new and nullable; a client that ignores it sees upstream's answer.                                                                                                                                       | could offer            |
| `RenderProcessGoneDetail`, and `android.net`'s `Network`, `NetworkCapabilities` and `NetworkRequest`, are AndroidCompat's own classes | Suwayomi regenerated `android-jar` 1.0.0 in place on its `android-jar` branch without them (it ships its own copies now; the three `android.net` ones here are Suwayomi's), so a fresh resolve (the Dockerfile's) failed to compile `KcefWebViewProvider` and `ConnectivityManager` while a warm Gradle cache, holding the old jar, still passed. | to send |
| The `android-jar` stubs come from a pinned commit of Suwayomi's `android-jar` branch, not the branch (`build.gradle.kts`) | Suwayomi regenerates `android-jar` 1.0.0 in place whenever its AndroidCompat takes classes over, so the same coordinates change under a build. Its latest copy dropped `android.content.res.Configuration`, `Resources` and `android.util.DisplayMetrics` (its AndroidCompat now implements them), and a fresh resolve failed to compile `KcefWebViewProvider`. The pin is the jar this fork last built with; taking Suwayomi's own `Resources` implementation is a change of behaviour for extensions and goes in on its own. | no (upstream resolves the branch) |
| The app-dir argument is the root every engine file goes under                          | `Main` set `ts.server.rootDir`, which nothing reads (`ApplicationRootDir` reads `suwayomi.tachidesk.config.server.rootDir`). The argument was ignored, and preferences (`settings/<source>.xml`) went to Suwayomi's own default folder, `~/.local/share/Tachidesk`, beside a same-user Suwayomi's copies of the same files. | to send |
| The loader's working folder is made again before each load (`MExtensionServerLoader.workingDir`) | It is created once in the temp folder and kept for the process's life. When something removed it while the server ran (a reaper, someone tidying `/tmp`), every later load and update failed with `extension-<uuid>.apk (No such file or directory)` until a restart, and a client saw each of its extensions fail to load at once. | to send |
| Request threads have 64 MB stacks (`DeepStackAsyncRunner`)                             | Extensions run on the request thread. Android's regex (ICU) doesn't recurse; the JVM's recurses once per repetition, so a pattern over a whole page overflowed the default 1 MB: a source's extension died with `StackOverflowError` in `Pattern$Loop` and the client saw the connection close. The stack is reserved, not committed. (It looked like a WebView failure; that extension has no WebView code.) | to send |
| Request bodies are kept in the engine's own temporary files (`EngineTempFiles`), below | NanoHTTPD keeps any body over 1 KB (most `/dalvik` calls, not only an install) in a temporary file and reads it through a memory mapping it never releases. Windows refuses to delete a mapped file until the buffer is collected, so every such request logged a 7-line "could not delete temporary file" trace and left a `NanoHTTPD-*` file in `%TEMP%` for good. Proved on Linux with an injected refusal only; not yet run on Windows. | to send |
| `shouldOverrideUrlLoading` is asked about navigations only; `isForMainFrame` means the main frame's document | Every resource was put to it, with `isForMainFrame` true for anything the main frame loaded, so an extension's "stay on the site" check cancelled every script and stylesheet from a CDN and the page never ran. Android asks about navigations only, and not about the one `loadUrl` started. | to send |
| `evaluateJavascript` takes a null callback                                              | Android allows it and extensions pass one (from `onPageFinished`); the Kotlin override was non-null, so it threw before the script ran. | to send |
| An empty answer after the extension's WebView failed is that failure (`WebViewIncidents`) | An extension waits on its WebView from the request thread; when the WebView fails (none to be had, a page that won't load, the extension's own WebView callback throwing on the looper, where the Looper only logs it), the extension often gives up with an empty list, and the client took "no videos" for an answer. The provider keeps each such incident with the extension's class loader, and a call to that extension that comes back empty after one answers with an error saying what happened. | could offer |
| `ENGINE_WEBVIEW`: WebViews in a headless Chromium (below)                              | WebView extensions failed: `KcefWebViewProvider` was registered but `KCEF.init` was never called. | could offer |
| The routes live in `EngineRoutes`, outside the NanoHTTPD server class | Only a request read off a socket could reach the handlers. The browser target (below) builds the session itself and sends it through the same routes, so the two cannot drift apart. `/stop` answers 404 where there is nothing to stop. | no (ours) |
| The image and video proxies can point at a given origin (`configureOrigin`, `EngineRoutes.useProxyOrigin`) | Their URLs were always `http://127.0.0.1:<port>/...`. An engine with no listener answers its proxy URLs through whatever origin its client routes back to it. `configure(port)` still sets the loopback one. | no (ours) |
| Converted extensions can be kept (`MExtensionServerLoader.convertedJarDir`) | Every load converted the APK with dex2jar again. Set, the converted jar is kept under the APK's SHA-256 and the engine's revision (a newer engine may repair bytecode differently) and reused. Unset, as upstream. The browser target sets it. | could offer |
| `initApplication` is public, with `mainLooper` and `webView` switches | The browser target starts the engine from its own module and runs no WebView. Both default to on. | no (ours) |
| The browser target, `:browser` (below) | The engine run in a browser tab by CheerpJ, for tsundoku's web edition. A module of its own that depends on `:server`: the desktop jar has none of it. | no (ours) |
| The Android target, `android/` (below) | The engine inside tsundoku's Android app, for its edition with no computer. Sources only, compiled by tsundoku's app build; the desktop jar and the browser target have none of it. | no (ours) |
| `ApkDex.usesWebView`, out of `WebViewSupport` | The Android target asks the same question of the APKs it loads, and `WebViewSupport` is otherwise the desktop's Chromium. `WebViewSupport.usesWebView` still answers, through it. | no (ours) |
| A source's preference screen is made, listed, read and saved through `PreferenceAccess` | `MihonInvoker` used AndroidCompat's own additions (`PreferenceScreen(context)`, `setSharedPreferences`, `preferences`, `currentValue`, `saveNewValue`), which AndroidX hasn't got. The desktop's `PreferenceAccess` calls them as before; the Android target's does it as Mihon does, with a `PreferenceManager`. | could offer |
| `docker-compose.yml` publishes `127.0.0.1:8080` and requires `ENGINE_TOKEN` | Upstream's published `8080` on every interface with no token: anyone on the network could load and run an APK. Compose now refuses to start without a token, and the engine, listening on every interface inside the container, is reachable from the host's loopback only. | no |
| `scripts/test.sh`                                                                      | Runs the Gradle suite in a throwaway JDK container: no JDK on the host, no daemon left running (where another JVM, such as Suwayomi's, runs as the same user, killing "the java processes" is not safe). Behind a proxy (`HTTPS_PROXY`), the container shares the host's network and Gradle, its wrapper and curl go through the proxy.                                                                                                                                                                                                                                     | no                     |

Every environment variable is optional. Unset, the engine behaves exactly as
upstream does, which is what Mangayomi's embedded bridge relies on.

**Preferences are not persisted here, on purpose.** The engine writes a
preference it is sent only when the key isn't present yet (unless the
request's `__mangayomi_bridge_context__` says `preferenceApplyMode:
replace-present`). A copy kept across restarts would outlive the client's
change. tsundoku owns every source's values and sends them with every call in
replace mode, so the engine's copy is only ever this process's.

## Request bodies on Windows

NanoHTTPD 2.3.1's `parseBody` puts a request body over 1 KB
(`MEMORY_STORE_LIMIT`) in a file from the server's temp-file manager, maps
it, and reads the body out of the mapping; the `MappedByteBuffer` is a local
of `parseBody`, so nothing can unmap it, and `DefaultTempFile` also holds a
stream open on the file until it is deleted. After each request the session
clears its files. On Linux and macOS the delete succeeds whatever is mapped.
On Windows a mapped file can't be deleted until the buffer is garbage
collected, so `DefaultTempFileManager.clear` logged `could not delete file`
with a 7-line trace on every such request, and the file stayed in `%TEMP%`:
nothing tried it again. Closing a stream can't fix it, since what holds the
file is the mapping. (No newer NanoHTTPD release changes this.)

`EngineTempFiles` is the listener's temp-file manager instead
(`setTempFileManagerFactory`, beside the async runner):

- Its files are named `mextensionserver-body-*.tmp`, in `java.io.tmpdir` as
  NanoHTTPD's are, and it opens a stream on one only when a multipart upload
  asks (`open()`); `parseBody` opens the file by its absolute name.
- A refused delete is expected: the file goes into a process-wide set, quietly
  (one debug line per process), and is tried again after every later request,
  by when the buffer has usually been collected.
- At exit, what is still pending is tried again, then once more after a
  `System.gc()` (a collected buffer's cleaner unmaps it), for up to 0.5 s; what
  is left after that is named in one log line. `File.deleteOnExit` is not used:
  it can't be called once shutdown has begun, and called at each refusal it
  would keep every name for the process's life. No collection is ever asked
  for on the request path.
- A controller's creation sweeps the folder for files with that prefix older
  than an hour (a file is in use only while its body is parsed, so no running
  engine, of several sharing the folder, can still need one), which takes
  whatever an earlier run left.
- It never touches `NanoHTTPD-*` files: other programs use NanoHTTPD too. Those
  already left in `%TEMP%` by earlier engines stay there.

On Linux and macOS nothing changes but the files' names: each is deleted
after its request, as before. **Proved on Linux only**, with the refusal
injected (`EngineTempFilesTest`); the listener test fails without the hook,
since the body never reaches the engine's files. A run on Windows has not
been done ("Not done yet").

## GitHub Actions

**Only this fork's own workflow runs**: `.github/workflows/check.yml`, which
runs `scripts/test.sh build` (lint, every test, the jars) in the same JDK 21
container as on a workstation, on every push to `main` and every pull
request, and keeps the browser target's slim jar as an artifact
(`engine-browser`). The repository is public, so its runners are free.

Upstream's two workflows stay in `.github/workflows/` unchanged, so a rebase
onto upstream doesn't conflict on them, and stay **disabled** in the
repository's Actions settings (`gh workflow disable`), since neither does
anything this fork wants:

- `build-ios-runtime.yml` builds and tests Mangayomi's on-device iOS runtime
  (`-PiosRuntime=true`) on every push and pull request, and publishes it as an
  immutable `ios-runtime-v*` release. This fork makes no iOS runtime: the
  `iosRuntime` build switch is upstream's and is left as it is, untested here.
- `publish.yml` fires on any `v*` tag and builds and publishes desktop
  installers (DMG, Windows zip and installer, deb, AppImage) and platform JREs
  as a GitHub release. This fork publishes no releases of its own: tsundoku
  builds the shadow jar from a commit and ships it inside its own release.
  Enabled, any `v*` tag pushed here would publish a release of installers
  built by upstream's packaging scripts.

A rebase that brings a new upstream workflow brings it enabled: disable it
in the settings before pushing, unless the fork wants it. `scripts/test.sh
build` is the same check, by hand.

## Headless WebView

The engine's WebView support. `ENGINE_WEBVIEW=on` gives every extension that
uses `android.webkit.WebView`, Mihon (manga) or Aniyomi (anime), for any site,
a real browser nobody sees: a page loaded in a hidden WebView, a script
evaluated in it, a JavaScript interface, the requests the page makes seen in
`shouldInterceptRequest`, its cookies shared with the extension's HTTP client.
Nothing here knows any extension or site. (The engine loads no novel
extensions at all; one that did would get the same WebView.) Off, nothing below happens and a WebView fails
as upstream's does (Mangayomi's bridge, or a load error).

| Variable               | Default                       | What it is                                                     |
| ---------------------- | ----------------------------- | -------------------------------------------------------------- |
| `ENGINE_WEBVIEW`       | off                           | `on` (or `1`, `true`, `yes`) turns it on                        |
| `ENGINE_WEBVIEW_DIR`   | `<app dir>/webview/chromium`  | where Chromium is downloaded to and runs from                  |
| `ENGINE_WEBVIEW_PAGES` | 2 (1 to 8)                    | pages open at once; one renderer each, more wait for a slot    |

The code: `ChromiumRuntime` (the lifecycle, generic so it is tested without
Chromium), `KcefChromium.kt` (the switches, the display, the start check),
`HeadlessWebView` (the engine's one runtime, its status, the cookie copy), the
headless branches of `KcefWebViewProvider`, and `WebViewSupport` on the
server's side.

### Decisions, and why

- **Chromium comes when something needs it.** Loading an extension whose dex
  names `android.webkit.WebView` (a byte search, `WebViewSupport.usesWebView`)
  starts the download in the background, so it is there by the extension's
  first call: extensions give a WebView 10 to 60 s, a download doesn't fit in
  that. A first page asked for also starts it. An install whose extensions
  never use a WebView never downloads anything. Bundled instead, every
  release would carry 170-190 MB per platform for the few extensions that
  need it.
- **What KCEF downloads is pinned**: the JetBrains Runtime release
  `jbr-release-17.0.10b1087.23` (`ChromiumSetup.JBR_RELEASE`), the one KCEF
  2024.04.20.4's `jcef` jar was built against; its native side must match the
  jar, and KCEF's default, the latest release, would not. It is Chromium
  111.0.5563.64: 178.7 MB to download (linux-x64; 181.1 linux-aarch64, 186.4
  windows-x64, 176.5 osx-x64, 169.1 osx-aarch64), 359 MB unpacked; seconds
  on a fast line, with progress in the log every 10 %.
- **Chromium is started in a child JVM first** (`ChromiumProbe`), with the
  engine's switches, and only then in the engine. A Chromium that can't start
  often doesn't throw: it aborts its process (no X display:
  `Check failed: g_xdisplay`; a missing library; a GPU driver), and in the
  engine that is every loaded extension and every proxied stream with it.
  The child also does the download. It costs about 5 s once per engine run.
  Seen working: an engine whose child died of exactly that abort stayed up and
  said why.
- **Nothing is ever on a screen.** Pages render windowless into a handler that
  throws every frame away (`CefRenderingWithHandler` with no AWT component, so
  no JOGL canvas either); AWT is headless on Linux and kept out of macOS's
  Dock (`apple.awt.UIElement`). On Linux, CEF 111 still wants an X display even
  windowless, and aborts without one (also with `--ozone-platform=headless`),
  so the engine starts a **private Xvfb** (`:90` up, numbered by hand:
  `-displayfd` can hand back a display the desktop already uses) even
  on a desktop, so Chromium never touches the user's display. No Xvfb but a
  `DISPLAY`: that one, windowless (logged as a warning). Neither: the WebView
  fails with what to install, and nothing is downloaded. Xvfb runs with
  `-noreset`, not `-terminate`: with `-terminate` it exits when its last
  client lets go, which took the display away under a starting Chromium. It
  stops with the engine (a shutdown hook; tsundoku's launcher stops the
  engine's process group).
- **Lean Chromium.** KCEF already runs it with `no_sandbox` (JCEF has no
  working sandbox here), so `--no-zygote` costs nothing; GPU and the network
  service run in the browser process; no spare renderer; renderers capped at
  `ENGINE_WEBVIEW_PAGES`; no calls home (component updates, metrics). Measured
  on an Arch Linux desktop: Chromium's defaults left five processes after a page
  closed (two zygotes, GPU, network service, a spare renderer); with these,
  one page is one renderer (110-130 MB), and none stays.
- **Pages are given back.** A WebView's page is closed when the extension
  destroys it, and after 120 s at the latest (`WebViewConfig.PAGE_LIFETIME_MS`,
  past every extension timeout seen), so a leaked WebView can't hold a
  renderer. A page beyond the cap waits; a WebView destroyed while waiting
  never gets one. A WebView has one browser, navigated by each later
  `loadUrl` or `postUrl` as on Android (upstream closed it and made another
  each time), and its page goes back only once Chromium says its browsers
  are closed (5 s at most): a browser is created asynchronously, and one
  closed before it existed outlived its client and kept its renderer, one
  per call of an extension that loads about:blank and then destroys its WebView.
- **"Shut down when idle" means the pages, not Chromium.** Chromium (and KCEF)
  can be initialised once per process: after `KCEF.dispose` it can't come back
  without an engine restart. So at idle every page and renderer is gone, and
  what stays is Chromium's runtime inside the engine plus the private Xvfb.
  Measured with one WebView extension loaded: 318 MB RSS without Chromium, 576 MB with it
  idle, of which about 200 MB is file-backed (`libcef.so` and friends, which
  the kernel can drop), plus Xvfb 37 MB. Running Chromium in its own process
  instead (JetBrains' remote JCEF) would give that back; KCEF's download
  doesn't include its server.
- **A failure is an answer, never a throw.** A WebView that can't get a page
  hears `onReceivedError` and `onPageFinished` on its own thread, as a real
  WebView reports a failed load; a script asked for with no page coming is
  answered null at once (an extension evaluating from `onPageFinished`
  otherwise looped: 538 reports in 30 s, now 1). The WebView constructor never
  waits for Chromium (it runs on the main looper every extension shares). A
  failed start is retried after 60 s (no network comes back); one that can't
  get better without a restart (no display, a failure inside the engine) is
  not retried.
- **Cookies cross.** In Mihon a WebView and OkHttp share one jar
  (AndroidCookieJar over CookieManager) and WebView extensions rely on it:
  they clear a check or earn a token in the page, then fetch. Here the
  extensions' client keeps its own jar, so cookies a page set go into it (and
  into `CookieManager`) when a page finishes and when it closes, and its
  cookies for a URL go into Chromium before the page loads it.
- **The client can tell.** `GET /capabilities` has `"webview": true|false`
  (whether this engine runs them at all); `GET /webview` says how it is
  (`off`, `idle`, `starting` with the phase and download percent, `ready`,
  `failed` with the reason; pages open and waiting); `extensionInfo` has
  `usesWebView`; and an error from a WebView extension carries the same status
  under `webview`, since the extension's own message is just "timed out".

### Proven, and not

- An Arch Linux desktop (Temurin 21.0.13, `DISPLAY` unset): an extension
  that uses a page, a JavaScript interface and a script evaluated on
  `onPageFinished`, with the site's own app decrypting the reply, resolves an
  episode's 8 videos in 8-17 s; an extension that runs its site's own player
  in the page, presses Play from a script and catches the playlist request in
  `shouldInterceptRequest` resolves HLS episodes in 3-11 s; the desktop's
  window list did not change while pages ran; after each call no renderer
  remained, only the Xvfb.
- A container with no X and no Xvfb: the WebView fails at once with what to
  install, nothing is downloaded, the engine stays up.
- A headless Ubuntu 22.04 container with Xvfb and Chromium's libraries
  (`xvfb libnss3 libatk1.0-0 libatk-bridge2.0-0 libcups2 libdrm2
  libxkbcommon0 libxcomposite1 libxdamage1 libxrandr2 libgbm1 libpango-1.0-0
  libcairo2 libasound2 libxshmfence1 libxtst6`; without `libxtst6` the start
  check names the missing file): Chromium starts and a bare page loads, but
  a WebView extension's page did not finish loading in the engine in that container (3
  runs), and the start check failed once in 3. Not the network, `/dev/shm`,
  fonts or the user; not resolved.
- Not run: Windows, macOS, WSL, a desktop without Xvfb.

## The browser target

`:browser` runs the engine inside a browser tab, for tsundoku's web edition:
CheerpJ (a JVM compiled to WebAssembly) loads `engine-browser.jar`, and the
page calls the engine with no socket in between. Nothing in it changes the
desktop engine: it is a module of its own that depends on `:server`, and
`:server:shadowJar` contains none of it.

### The contract

What the app calls, and what it implements, all as strings (a Java object
reaching JavaScript can't even be printed there, and strings cross cheaply):

| Side | Signature | What |
| ---- | --------- | ---- |
| Java, called by the app | `tsundoku.browser.BrowserEngine.start(String dataDir)`, `start(String dataDir, String selfOrigin)` | Starts the engine once; later calls answer at once. Answers `{"ok":true,"ms":<n>}` or `{"error":"<text>"}`. |
| Java, called by the app | `tsundoku.browser.BrowserEngine.handle(String head, String bodyBase64)` | One request to the engine, as it would have gone over HTTP. Answers a response frame; any failure is a `500` frame whose body is the stack trace. |
| Java, called by the app | `tsundoku.browser.BrowserEngine.submit(String id, String head, String bodyBase64)` | The same request, run on one of the engine's own threads ("Calls at once", below). Answers at once: `{"ok":true}` when the call was taken, and then its answer, the frame `handle` would have answered, comes through `deliver` with the same `id`, exactly once; or `{"error":"<text>"}` when it was not taken (no `id` or head, the pool refused it, the JVM out of memory), and then nothing is delivered for that `id`. `id` is the app's own token, any string. |
| Java, called by the app | `tsundoku.browser.BrowserEngine.threads()` | How many calls `submit` runs at once (4): the most the app should keep in flight. |
| JavaScript, called by the engine | `static native void deliver(String id, String answer)` in `tsundoku.browser.BrowserEngine` (`Java_tsundoku_browser_BrowserEngine_deliver`) | The answer to a `submit`ted call, called from one of the engine's threads: `id` as it was given, `answer` a response frame. Must not throw; a throw is dropped, and there is no second delivery. |
| JavaScript, called by the engine | `static native String fetchNative(String head, String bodyBase64)` in `tsundoku.browser.BrowserTransport` (`Java_tsundoku_browser_BrowserTransport_fetchNative`) | Every request the engine makes to a source. Answers a response frame, or `ERR <message>`. |
| JavaScript, called by the engine | `static native String evaluateNative(String script)` in `tsundoku.browser.BrowserScripts` (`Java_tsundoku_browser_BrowserScripts_evaluateNative`) | An extension's JavaScript (below). Answers `{"value":<JSON>}` (no `value` for `undefined`) or `{"error":"<message>"}`. |

The frames (`Frames.kt`):

- a request head is `METHOD\nURL\nName: value\n...`; its body travels
  separately, as base64, empty for none;
- a response is `STATUS\nName: value\n...\n\nBASE64BODY`.

No Java method ever throws. `handle` before `start` is a `503` frame, and
so is the answer `deliver`ed for a call `submit`ted before `start`.

- **`submit` is still one call from JavaScript into Java at a time.** CheerpJ
  takes one such call at a time, so the app awaits each `submit` before the
  next (a few milliseconds: it only queues); what runs at once is the calls
  themselves, on the engine's threads.
- **The app keeps the order.** The pool's own queue is first come, first
  served, so a call `submit`ted behind 32 covers waits behind them. The app
  keeps its own queue (a page's call first, covers after) and keeps no more
  calls in flight than `threads()`; then the pool's queue stays empty and the
  app's order is the order calls start.
- **At most one `/dalvik` call per extension in flight.** The engine runs
  one extension's `/dalvik` calls one at a time ("Calls at once", below), so
  a second one waits in Java for the first while holding a thread covers
  could use, and a series opened then waits behind the page call already
  running. Give the other threads to `/image/` covers, `/video/` slices and
  other extensions' calls.

- **`dataDir`** is where the engine's files go: CheerpJ's `/files/` persists
  across visits. Under it, `tmp/` (an APK being converted; a tab has no
  system temporary folder) and `extensions/` (converted extensions, below);
  source preferences go where they go on a desktop, under the same root.
- **`selfOrigin`** is where the engine's `/image/` and `/video/` URLs point
  (`EngineRoutes.useProxyOrigin`), for example `https://app.example/engine`.
  The app routes requests there back into `handle`. A head's URL may be a
  path (`/dalvik`) or absolute: one under `selfOrigin` is routed by what
  follows it. Without one, the URLs are `http://127.0.0.1/...`, which
  tsundoku's client already rewrites onto the engine's address.
- **No bearer token.** There is no listener, so nothing outside the tab can
  reach the engine; `handle` takes an `Authorization` header and ignores it.
  `/stop` is a 404.
- **`X-Tsundoku-Final-Url`**, optional in `fetchNative`'s answer: the URL the
  browser's fetch ended at (`response.url`). The browser follows redirects
  itself, but some extensions read where a request ended up or turn
  redirects off to read `Location`, so when it differs from the URL asked
  for, OkHttp is shown a 302 to it and its follow-up is answered with what
  was already fetched: one fetch, the redirect OkHttp would have seen.

### How a request leaves the engine

`ConnectInterceptor` in `browser/src/main/java/okhttp3/internal/connection/`
takes the place of OkHttp's (first on this module's classpath, in its place
in the slim jar). OkHttp's opens the socket; this one ends the chain by
handing the request to `BrowserTransport`. Everything above it still runs:
the extension's interceptors, the engine's user-agent and Cloudflare
interceptors, rate limits, the cookie jar, the cache. Network interceptors
and `CallServerInterceptor` never do. `Accept-Encoding` goes out unset (the
browser decompresses and won't let a page choose), and `Content-Encoding`
and `Content-Length` are dropped on the way back, since they describe bytes
that are no longer there. OkHttp's cache needs an https response to carry a
TLS handshake; it gets a stand-in. `-Dtsundoku.browser.transport=jdk` sends
the same frames through `HttpURLConnection` instead, for the tests.

### Calls at once

`handle` runs on the thread of the JavaScript call into Java, and CheerpJ
takes one such call at a time, so a client calling it waits out every round
trip one after another. But most of a call's time is the network, spent in
the async native `fetchNative`, where Java waits and does nothing, and
CheerpJ can run another Java thread meanwhile. So `submit` queues the call
on a pool of the engine's own threads (`BrowserCalls`) and returns; each
thread runs `handle` and calls `deliver` with the answer.

- **Four threads, fixed.** CheerpJ runs Java on the page's one WebAssembly
  thread, so more threads overlap more network waits but add no computing,
  and every call in flight holds its answer, a whole frame, in memory. Four
  was chosen before measuring, to keep a browse grid's covers several at a
  time and still leave a call the app puts first a thread within one call's
  time; only four was run in the probe ("Checked, and how"), so whether
  more or fewer would do better is not known. Made on the first `submit`,
  daemon, so a client that only calls `handle` starts none.
- **One extension's `/dalvik` calls still run one at a time.** Upstream's
  `ExtensionInstanceCache` holds a lock per extension instance around each
  whole call, network included (`useAndGetKey` and `useByKey`), because
  sources keep pagination cursors and other state on the instance; it is
  kept on purpose. Such a call takes a pool thread while it waits for that
  lock. The `/image/` and `/video/` proxies take no such lock, so covers and
  video slices overlap, and so do calls to different extensions.
- **64 MB stacks**, the desktop's (`DeepStackAsyncRunner.STACK_BYTES`,
  internal to `:server`, so repeated in `BrowserCalls`): extensions run on
  the call's thread, and the JVM's regex recurses once per repetition, so a
  pattern an extension runs over a whole page overflows the default 1 MB.
- **Exactly one `deliver` per accepted id.** `handle` never throws, so a
  failure is a delivered `500` frame; a `deliver` that throws is caught and
  dropped, not retried (JavaScript has already failed to take the answer; a
  second attempt would be a second answer to one id), and the thread takes
  the next call. `submit` never delivers itself: that would be a call from
  Java into JavaScript while JavaScript's own call into Java still runs.

### Extensions' JavaScript

The engine's QuickJS is quickjs4j: QuickJS built to WebAssembly and
interpreted by Chicory, in Java. In CheerpJ it works, and is too slow to
use: about 20 s to create one, and a source's page script (an unpacker that
`eval`s the page's packed code) ran for more than ten minutes without
finishing, where the browser's own engine takes milliseconds. So the browser
target has its own `app.cash.quickjs.QuickJs`, in AndroidCompat's place: the
same API extensions are compiled against, each script sent to
`evaluateNative`, results translated exactly as AndroidCompat's QuickJs
translates them (a script's error included: a map with `error`, not a
throw). Binding a Java object into a script (`set`) is refused, since the
script runs where it can't call back into Java.

The scripts are a site's, so the app must run them where they reach nothing
of its own: a worker made from a `data:` URL, or an iframe sandboxed without
`allow-same-origin`, both of which have an opaque origin (no storage, no
cookies, no fetcher), with a time limit. The headless check does the first
(`browser/test/page/worker.js`).

### Start-up

`BrowserEngine.start` runs `initApplication` with the WebView bridge off (a
tab runs no Chromium) and sets `convertedJarDir`. It took 10-21 s in CheerpJ (Chromium
153 and Firefox 155, headless), against the spike's 7.7 s, but every number
here was taken on a workstation running far more than it has cores (load
average about 55 on 12 threads), so they are upper bounds and noisy: the same
start measured 12.7 s and 19.4 s in two runs a minute apart. Whether also
leaving out the Android main looper (`BrowserEngine.setMainLooper(false)`,
`?noLooper` in the check) shortens it could not be told apart from that
noise (looper on: 19.4, 19.5, 15.0 s; off: 12.7, 16.4, 17.2 s), so the looper
stays on: an extension may post to it. Measuring both on a quiet machine is
still to do.

### Converting extensions in the tab

The engine takes an extension as its APK and converts it with dex2jar, which
works inside CheerpJ unchanged. The first call to an extension
carries its conversion: in Chromium a first `getPopularManga` took 18-32 s
(cold), and 2.9-5.0 s once the converted jar was kept under
`dataDir/extensions/` and the tab reloaded (warm), for three of the four
extensions walked; so converting one extension in a tab costs about 15-27 s,
once. (The fourth, a plain HTML source, took 20 s warm as well: not yet
explained, and not seen with the others.) Prebuilt extension jars, which
Keiyoushi publishes beside its APKs, would skip the conversion entirely
("Not done yet", above).

### The slim jar

`./gradlew :browser:slimJar` writes `browser/build/libs/engine-browser.jar`
(the list of classes kept, with counts, goes to
`browser/build/slim/report.txt`). The builder is `browser/src/slim`, a build
tool that is never in the jar it builds. A tab downloads and caches the
whole jar it runs (a service worker has to: the browser's HTTP cache doesn't
keep the range responses CheerpJ reads jars with), so it gets only what a tab
can load:

- **Classes reachable** from `BrowserEngine` and from every class in the
  packages extensions are compiled against (`extensionApi` in
  `browser/build.gradle.kts`: Mihon's and Aniyomi's source API, the Android
  shim, OkHttp, okio, jsoup, Kotlin's standard library, kotlinx.coroutines and
  kotlinx.serialization, RxJava, Injekt, QuickJs), through any reference a
  class file holds, a type named only in a signature included. CheerpJ loads
  such a class where HotSpot would not, which is why a list of what one
  desktop run loaded (the spike's) was too small, and keeping those packages
  whole is what lets an extension this build was never run with find what
  it names. `./gradlew :browser:extensionSurface -Pjars=<dir>` lists the
  packages a folder of extension jars names, to check the list against.
- **Minus what a tab never runs** (`neverInBrowser`), neither kept nor
  followed: Chromium's bridge (KCEF, JCEF), JOGL, JNA, the desktop window,
  and quickjs4j with Chicory, which only AndroidCompat's QuickJs reached.
- **Resources go with their code**: one is dropped when the nearest folder
  above it holding classes holds none that were kept (ICU's 14 MB of data,
  whose classes nothing reaches; JNA's native libraries). Fonts, Android's
  resources and multi-release variants are dropped outright.
- Inputs are read with this module's classes first, and the first copy of a
  name wins: that is how its `ConnectInterceptor` and `QuickJs` replace
  OkHttp's and AndroidCompat's.

Measured: the shadow jar is 101.6 MB (27,416 classes);
`engine-browser.jar` is 21.1 MB (13,211 classes, 168 resources). The spike's
hand-made jar was 9.1 MB, but held only one extension's walk plus one level;
this one keeps every package extensions are compiled against whole. A run
read 17-19 MB of it by range.

### Checked, and how

`browser/src/test/kotlin` (part of `scripts/test.sh`): the frames, the
transport through a real OkHttp client with the native stood in for, the
redirect replay, `handle` never throwing (no start, a broken head, a bad
body, an unknown method), the routes through a frame, a chunked response
read back whole, and the QuickJs replacement's results. `BrowserCallsTest`
pins `submit`'s contract with the call stood in for: `submit` answers
before its call finishes; as many calls as `threads()` run at once and one
more waits for a thread (with a one-thread pool, that test fails); exactly
one delivery for a failed call, a call before `start` and a good one; a
`deliver` that throws, or the bare native on the JVM, loses no thread; a
pool thread runs a deep regular expression.

`browser/test/` is the headless check (its `README.md`): the slim jar in
CheerpJ in a dedicated worker, in headless Chromium and Firefox, walking real
Keiyoushi extensions through `handle`. It reaches real sites, so it is run by
hand and is not part of `scripts/test.sh`. Measured with four Keiyoushi
extensions, one of each kind: a plain HTML source, a JSON API, a ProtoBuf
API, and one that runs the site's packed JavaScript through QuickJS. Every
step answered in both browsers, cold and warm, with the same counts and the
same image bytes as the desktop engine. Per call after the first, in
milliseconds (cold run; the machine was overloaded, see "Start-up"):

| Kind | Chromium | Firefox | Desktop engine |
| ---- | -------- | ------- | -------------- |
| Plain HTML | 540-3,822 | 600-5,970 | 1,156-2,193 |
| JSON API | 693-2,098 (a 7 MB image) | 1,768-6,259 | 282-1,828 |
| ProtoBuf | 691-7,933 | 604-5,769 | not run |
| QuickJS | 914-3,231 (pages 2,469) | 1,154-5,294 (pages 4,570) | 884-4,028 (pages 3,274) |

Start: CheerpJ ready 0.2-1.0 s, the jar opened 6.3-11.5 s, the engine started
10.5-28.0 s. A first call to an extension: Chromium 18-32 s cold, 2.9-5.0 s
warm; Firefox 46-71 s cold, 4.9-17.9 s warm.

**Calls at once** (`--probe=covers`, `browser/test/README.md`): MangaDex
(`all.mangadex` 1.6.0), 32 `/image/` covers from its popular pages, through
`handle` one at a time, then 32 others through `submit` with 4 in flight; 16
series' details each way; and one series' details alone, then asked while 16
covers run (put ahead of the covers still waiting), once with every thread
open to covers and once with one held back for page calls. Warm run (the
second, the extension already converted), cold in brackets; the relay
reached the sites through this box's HTTPS proxy:

| | Chromium 153 | Firefox 155 |
| - | - | - |
| Load average (20 threads) | 8.3-8.7 | 7.6-8.0 |
| 32 covers, `handle` | 25.5 s (41.2) | 38.2 s (27.2) |
| 32 covers, `submit` | 32.7 s (38.6) | 28.3 s (15.3) |
| 16 details, `handle` / `submit` | 13.1 / 13.0 s (14.4 / 12.1) | 19.1 / 12.3 s (14.8 / 12.3) |
| A series alone, nothing else running | 0.76 s (1.55) | 0.82 s (0.78) |
| Another series during covers, every thread to covers | 2.8 s (4.6) | 3.3 s (2.0) |
| The same series again, alone right after | 0.82 s (1.13) | 1.35 s (1.10) |
| A third series during covers, a thread held back | 4.3 s (1.2) | 3.5 s (2.0) |
| The same series again, alone right after | 0.83 s (0.94) | 1.07 s (1.12) |
| A `submit` itself, longest | 53 ms (60) | 167 ms (122) |

What that answers:

- **CheerpJ's threads overlap on network waits, in both browsers.** The
  relay saw four cover downloads open at once for 31.4 of the pooled
  batch's 32.7 s in Chromium and 22.7 of 28.3 s in Firefox, and a `submit`
  made while pool threads were busy in Java was taken every time (85 per
  run, none refused, no "missing await").
- **The covers got only as much faster as the network let them**: 1.3-1.8x
  in Firefox, none in Chromium (1.07x cold, slower warm). Four downloads
  at once each took about four times as long through the relay (Node's
  `fetch` through the proxy), so the bytes per second did not grow; the
  threads were waiting on a pipe that was already full. A real fetcher's
  network is untested.
- **Details did not overlap at all**, and could not: all 16 were `/dalvik`
  calls to one extension, which `ExtensionInstanceCache` runs one at a time
  ("Calls at once"), so their requests reached the relay one at a time with
  four in flight. The covers, through `/image/`, take no such lock. Calls
  spread over two extensions should overlap; that was not run.
- **A series opened during covers took 3.7-5.7 times as long as a series
  alone** in the warm runs (2.6-3.0 times cold, except Chromium's
  held-back case, 0.8 times), even with a thread free for it: the covers'
  multi-megabyte frames are decoded and encoded in Java on the page's one
  WebAssembly thread, which the series' call shares. The ratio is against
  the first row, a different series asked with nothing running; the "again,
  alone" rows re-ask the series just opened, which a cache may answer. So
  the card's "about the time it takes alone" is not met with MangaDex's
  covers on this box. No other `/dalvik` call to the extension was in
  flight meanwhile; one would add its whole time.
- 1-6 of the pooled 32 covers came back `404 Image not found`: the relay's
  Node `fetch` failed ("fetch failed") on a few parallel downloads, and the
  image proxy answers a failed poster fetch with a 404. The engine and
  CheerpJ were not at fault; serially there were none.

### Not done yet

- **Start-up on a quiet machine**, with and without the main looper, and
  where the start's seconds go: the numbers above are upper bounds.
- **The client's half of calls at once**, in tsundoku: its engine worker
  registering `deliver`, sending calls through `submit` and answering each
  on its `deliver` (or from `submit`'s `{"error":...}`); its queue keeping
  page calls first with no more in flight than `threads()`; its own browser
  test; a build carrying this jar.
- **Calls at once, unanswered**: whether a real fetcher's network gives
  parallel covers more bytes per second than this box's relay did; how to
  keep a series opened during covers near its time alone (fewer covers in
  flight while a page call runs, smaller covers, or less copying of frames
  in Java). The card's "a series opened during covers" also needs no other
  `/dalvik` call to the same extension in flight (a next page, a search),
  since that one holds the extension's lock; the client's queue has to see
  to it. `handle` called again before the last answered, with no `submit`,
  is still untested in CheerpJ.
- **`/video/`**: `handle` reads a whole response into one frame, so a video
  asked for without a bounded `Range` would be held in memory whole. The app
  should ask for bounded ranges; untested.
- **Deep regular expressions**: on a desktop, request threads have 64 MB
  stacks (`DeepStackAsyncRunner`). `submit`'s threads ask for 64 MB too;
  whether CheerpJ honours a Java thread's requested stack size is
  unmeasured. `handle` still runs on the caller's thread, whose stack in
  CheerpJ is unmeasured.
- **WebView extensions** fail in a tab, as with `ENGINE_WEBVIEW` off.
- **Prebuilt extension jars**, to skip dex2jar in the tab.

## The Android target

`android/src/main/kotlin` is the engine inside tsundoku's Android app
(tsundoku's `doc/ANDROID-EDITION.md`): the extensions run on the phone, with
no computer. It is sources only, not a Gradle module of this build: tsundoku's
app build compiles this repository's `server/src/main/kotlin`, the browser
target's `BrowserEngine`, `BrowserSession` and `Frames`, AndroidCompat's pure
`WebViewIncidents`, and `android/` together, against the real `android.jar`.
So the routes, the dispatch (`DalvikHandler`, `MihonInvoker`), the proxies
and both source APIs are this repository's, unchanged, on every target.

What `android/` holds is what differs on a phone, each a file of the same
name and API in place of the desktop's, which the app build leaves out:

| File | On the desktop | On Android |
| ---- | -------------- | ---------- |
| `mextensionserver/AndroidApplication.kt` (`initApplication`) | `Main.kt`'s: AndroidCompat's Application, a main looper, the Chromium cookie bridge | Injekt's module on the real Application; nothing else to start |
| `mextensionserver/impl/MExtensionServerLoader.kt` | dex2jar, then a `URLClassLoader` | the APK kept under its SHA-256 (`ApkStore`), marked read-only (Android 14 refuses a writable one), and a `PathClassLoader`, as Mihon loads a private extension |
| `mextensionserver/impl/PreferenceAccess.kt` | AndroidCompat's preference additions | AndroidX, as Mihon makes a source's screen |
| `eu/kanade/tachiyomi/network/NetworkHelper.kt` | FlareSolverr, a temp-folder cache | the app's cache folder; the WebView's User-Agent as the default; the desktop's API kept for the dispatch |
| `eu/kanade/tachiyomi/network/interceptor/UserAgentInterceptor.kt` | the client's User-Agent over the extension's | Mihon's rule: the extension's own stands. A source that checks its own refused the desktop's on a phone |
| `eu/kanade/tachiyomi/network/interceptor/CloudflareInterceptor.kt` | asks FlareSolverr | passes requests through (extensions refuse a client without one of this name); a WebView solver is not done yet |
| `eu/kanade/tachiyomi/network/JavaScriptEngine.kt` | quickjs4j | `app.cash.quickjs:quickjs-android`, which extensions also call directly |
| `eu/kanade/tachiyomi/AppModule.kt`, `BuildConfig.kt` | AndroidCompat's Application; the server's BuildConfig | the real Application; a BuildConfig of its own |
| `xyz/nulldev/androidcompat/webkit/HeadlessWebView.kt`, `KcefWebViewProvider.kt` | the headless Chromium | stand-ins: on a phone the WebView is the system's, always there |
| `tsundoku/android/AndroidEngine.kt` | — | `start(application, dataDir, selfOrigin)` and `handle(head, bodyBase64)`: the browser target's `BrowserEngine` on the real Android |

The app build also leaves out what only the desktop has: `Main.kt`,
`EmbeddedBridge.kt`, `ui/`, the NanoHTTPD listener
(`MExtensionServerController`), `WebViewSupport`, `BytecodeEditor`,
`PackageTools` and `App.kt`. Its list is in tsundoku's
`android/app/build.gradle.kts`.

**What a host has to give extensions** on Android, found by running them
(tsundoku's `doc/ANDROID-EDITION.md`, "The spike"): OkHttp 5 with its Brotli,
Zstd, DNS-over-HTTPS and logging modules, jsoup, RxJava 1, Injekt,
kotlinx.serialization (JSON, its okio streams, ProtoBuf), coroutines,
androidx.preference, Jackson, NanoHTTPD, QuickJS for Android, kotlin-logging
with SLF4J's API, and a `minSdk` of at least 24 (26, as Mihon's): below 24 the
build rewrites library interfaces' default methods and an extension's
generated serializer fails with `AbstractMethodError`.

**Checked, and how:** compiled by tsundoku's app build; on an Android 14
emulator, MangaDex loaded, browsed, opened a series and read a chapter
through tsundoku's own screens, covers through `/image/`. Nothing in this
repository compiles `android/`, so a change to an API it replaces (the
loader's, `NetworkHelper`'s, `PreferenceAccess`'s) is caught by tsundoku's
app build, not here.

**Not done yet:** a Cloudflare solver in a WebView; extensions that drive a
WebView, untried; anime, untried.

## Following upstream

`upstream` is the original repository; `origin` is this one.

```sh
git fetch upstream
git log --oneline 775a6fd..upstream/main     # what upstream did since the pin
git rebase upstream/main                      # or merge: our changes are small and separate
scripts/test.sh                               # the whole suite
```

Then move the pin above, and check that tsundoku's contract still holds
(`doc/EXTENSION-ENGINE.md`, "API reference"): upstream is shaped around
Mangayomi and has one active maintainer, so a rename there is a break here.
Once a fix marked "to send" is merged upstream, drop our copy in the rebase.

## Not done yet

- **Prebuilt extension JARs.** Some Mihon extension repositories publish
  JARs beside the APKs. Loading those instead of converting APKs with dex2jar
  most likely fixes search in sources whose code dex2jar gets wrong
  (tsundoku's `doc/EXTENSION-ENGINE.md` has the case); the Aniyomi
  repositories publish APKs only, so dex2jar stays either way.
- **The upstream pull requests** for the fixes marked "to send".
- **Request bodies on Windows**, run there: an engine on Windows, an
  extension installed (a `/dalvik` body far over 1 KB), and `engine.log` with
  no `could not delete` line and no `mextensionserver-body-*` file left in
  `%TEMP%` once the engine has stopped. Only Linux, with the refusal injected,
  has been run.
- **Cloudflare through the same browser.** `CloudflareInterceptor` solves a
  challenge through FlareSolverr only. With the WebView running it could solve
  one itself, as Mihon's own interceptor does in its WebView: on a 403/503
  from a Cloudflare server, open a page at the URL with the client's user
  agent (`ChallengeLog.solving` already marks the host), wait until a
  `cf_clearance` cookie appears for the host (`visitUrlCookies`, polled, a
  30-60 s budget), copy the cookies across (the copy here already does) and
  set the client's user agent for the host to the page's (`setSolvedUA`), then
  retry. What it needs: a third branch beside FlareSolverr and the bridge,
  behind a switch; the request thread to wait without holding a page slot
  longer than the solve; and testing against real checks. Chromium 111 is the
  risk: Turnstile and managed challenges may fingerprint an old, headless
  browser and refuse it, which only trying shows. FlareSolverr would stay the
  first choice where it runs.
- **The headless WebView on a headless server**: the container case above
  ("Proven, and not"), and Windows, macOS and WSL, which nobody has run.
- **Chromium 111, unsandboxed**, runs the scripts of the sites extensions
  open as the engine's user; whether to accept that or harden it is open.
  `--js-flags=--jitless` would shrink
  what an exploit can do but turns WebAssembly off, which players and
  decryptors use, so it is not set. A newer Chromium means a newer KCEF/JCEF
  pair, and KCEF's last release is 2024.04.20.4.
