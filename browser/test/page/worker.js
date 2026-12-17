// The engine in a dedicated worker, driven as the app will drive it: CheerpJ
// from its CDN, the slim jar, BrowserEngine.start, then the walk
// (../walk.mjs) through BrowserEngine.handle for each extension. The native
// the engine fetches through posts each request to the server's /__fetch.
//
// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

const t0 = performance.now();
const say = (type, data) => self.postMessage({ type, at: Math.round(performance.now() - t0), ...data });
const log = (line) => say('log', { line });

// tsundoku.browser.BrowserTransport.fetchNative: the engine's one door to the network.
async function Java_tsundoku_browser_BrowserTransport_fetchNative(lib, head, body) {
	try {
		const res = await fetch('/__fetch', { method: 'POST', body: JSON.stringify({ head, body }) });
		return await res.text();
	} catch (e) {
		return `ERR ${e?.message ?? 'the relay failed'}`;
	}
}

// tsundoku.browser.BrowserScripts.evaluateNative: an extension's JavaScript,
// run by the browser's own engine in a worker made from a data: URL, which
// has an opaque origin: none of the app's storage, cookies or fetcher. A
// script that runs too long has its worker thrown away.
const SANDBOX_SOURCE = `onmessage = ({ data }) => {
	let answer;
	try {
		const value = (0, eval)(data);
		answer = JSON.stringify(value === undefined ? {} : { value });
	} catch (e) {
		answer = JSON.stringify({ error: String((e && e.message) || e) });
	}
	postMessage(answer);
};`;
const SCRIPT_LIMIT_MS = 30_000;
let sandbox = null;
const scriptQueue = [];
function evaluateInSandbox(script) {
	return new Promise((resolve) => {
		scriptQueue.push({ script, resolve });
		if (scriptQueue.length === 1) runNextScript();
	});
}
function runNextScript() {
	const job = scriptQueue[0];
	if (!job) return;
	sandbox ??= new Worker('data:text/javascript,' + encodeURIComponent(SANDBOX_SOURCE));
	const done = (answer) => {
		clearTimeout(timer);
		sandbox.onmessage = sandbox.onerror = null;
		scriptQueue.shift();
		job.resolve(answer);
		runNextScript();
	};
	const timer = setTimeout(() => {
		sandbox.terminate();
		sandbox = null;
		done(JSON.stringify({ error: `The script ran longer than ${SCRIPT_LIMIT_MS / 1000} s` }));
	}, SCRIPT_LIMIT_MS);
	sandbox.onmessage = ({ data }) => done(data);
	sandbox.onerror = (e) => {
		e.preventDefault?.();
		done(JSON.stringify({ error: e.message || 'The script failed' }));
	};
	sandbox.postMessage(job.script);
}
async function Java_tsundoku_browser_BrowserScripts_evaluateNative(lib, script) {
	return evaluateInSandbox(script);
}

// tsundoku.browser.BrowserEngine.deliver: the answer to a submitted call,
// called from one of the engine's own threads. It settles what the call's
// submit left waiting and never throws: an id it doesn't know (already
// answered, or never its own) is ignored.
let onDeliver = null;
function Java_tsundoku_browser_BrowserEngine_deliver(lib, id, answer) {
	try {
		onDeliver?.(String(id), String(answer));
	} catch {}
}

// The client's side of BrowserEngine.submit, as tsundoku's engine worker is
// to do it: its own queue, a page's call before any waiting cover, and no
// more calls in flight than the engine has threads, so the engine's own
// queue (first come, first served) stays empty and this order is the order
// calls start. It can also hold threads back from covers (`reserve`), so a
// page's call never waits for a cover to finish. The submits themselves
// still go into Java one at a time, each awaited: CheerpJ takes one call
// from JavaScript at a time.
function submitter(Engine, threads, stats) {
	const waiting = { pages: [], covers: [] };
	const answering = new Map();
	let inFlight = 0;
	let pumping = false;
	let nextId = 0;
	let reserved = 0;
	onDeliver = (id, answer) => {
		const call = answering.get(id);
		if (!call) return;
		answering.delete(id);
		inFlight--;
		call.done(answer);
		// Not from inside the native: that is a call into Java made while
		// one of Java's own threads is calling out.
		setTimeout(pump, 0);
	};
	async function pump() {
		if (pumping) return;
		pumping = true;
		try {
			while (inFlight < threads) {
				// A cover may not take a thread held back for pages.
				const call = waiting.pages.shift() ?? (inFlight < threads - reserved ? waiting.covers.shift() : undefined);
				if (!call) break;
				const id = `c${++nextId}`;
				answering.set(id, call);
				inFlight++;
				stats.maxInFlight = Math.max(stats.maxInFlight, inFlight);
				const t = performance.now();
				let taken;
				try {
					taken = String(await Engine.submit(id, call.head, call.body));
				} catch (e) {
					taken = JSON.stringify({ error: await text(e) });
				}
				stats.submitMs.push(Math.round(performance.now() - t));
				if (!taken.startsWith('{"ok"')) {
					// Not taken: there will be no deliver for this id.
					stats.refused.push(taken.slice(0, 300));
					answering.delete(id);
					inFlight--;
					call.done(`ERR ${taken}`);
				}
			}
		} finally {
			pumping = false;
		}
	}
	const submit = (head, body, { page = true } = {}) =>
		new Promise((done) => {
			(page ? waiting.pages : waiting.covers).push({ head, body, done });
			void pump();
		});
	// How many threads covers leave free for a page's call to start at once.
	submit.reserve = (n) => {
		reserved = n;
	};
	return submit;
}

// A Java exception reaching here is a Java object; String() on it throws.
async function text(e) {
	try {
		return e instanceof Error ? `${e.message}\n${e.stack}` : String(e);
	} catch {
		try {
			return 'Java ' + (await e.toString());
		} catch {
			return 'unprintable ' + Object.prototype.toString.call(e);
		}
	}
}

self.onmessage = async ({ data: params }) => {
	const timings = {};
	const mark = async (name, run) => {
		const t = performance.now();
		const value = await run();
		timings[name] = Math.round(performance.now() - t);
		log(`${name.padEnd(12)} ${String(timings[name]).padStart(6)} ms ${typeof value === 'string' ? value.slice(0, 200) : ''}`);
		return value;
	};
	const results = { timings, walks: [], error: null };
	try {
		const { walk } = await import('/walk.mjs');
		const extensions = (await (await fetch('/extensions.json')).json()).filter((e) => !params.only || params.only.includes(e.name));
		importScripts('https://cjrtnc.leaningtech.com/5.0/loader.js');
		await mark('cheerpjInit', () => cheerpjInit({ version: 21, natives: { Java_tsundoku_browser_BrowserTransport_fetchNative, Java_tsundoku_browser_BrowserScripts_evaluateNative, Java_tsundoku_browser_BrowserEngine_deliver } }));
		const lib = await mark('runLibrary', () => cheerpjRunLibrary('/app/engine-browser.jar'));
		const Engine = await mark('class', () => lib.tsundoku.browser.BrowserEngine);
		if (params.noLooper) await Engine.setMainLooper(false);
		const started = await mark('start', () => Engine.start('/files/engine', params.origin));
		if (!String(started).startsWith('{"ok"')) throw new Error('start: ' + started);
		results.start = JSON.parse(started);
		// Start-up only, for measuring it.
		if (params.probe === 'start') throw new Error('probe done');
		if (params.probe === 'quickjs') {
			// QuickJs as extensions call it (the browser target's, which runs
			// the script in the sandbox above), without a source.
			const QuickJs = await mark('quickjsClass', () => lib.app.cash.quickjs.QuickJs);
			const q = await mark('quickjsCreate', () => QuickJs.create());
			for (let i = 1; i <= 3; i++) await mark(`evaluate${i}`, async () => String(await (await q.evaluate('1 + 1')).toString()));
			throw new Error('probe done');
		}
		const handle = (head, body) => Engine.handle(head, body);
		await mark('capabilities', () => handle('GET\n/capabilities\n', ''));
		if (params.probe === 'covers') {
			// Calls at once (walk.mjs, covers): one extension, the first asked for.
			const { covers } = await import('/walk.mjs');
			const ext = extensions[0];
			const threads = Number(await Engine.threads());
			const stats = { threads, maxInFlight: 0, submitMs: [], refused: [] };
			const submit = submitter(Engine, threads, stats);
			const apk = new Uint8Array(await (await fetch(`/ext/${ext.name}.apk`)).arrayBuffer());
			results.probe = await covers(handle, submit, ext, apk, log);
			results.probe.submit = { ...stats, submitMs: { max: Math.max(...stats.submitMs), count: stats.submitMs.length } };
			throw new Error('probe done');
		}
		for (const ext of extensions) {
			const apk = new Uint8Array(await (await fetch(`/ext/${ext.name}.apk`)).arrayBuffer());
			const t = performance.now();
			const steps = await walk(handle, ext, apk, log);
			results.walks.push({ ...ext, totalMs: Math.round(performance.now() - t), steps });
		}
	} catch (e) {
		results.error = await text(e);
		log('ERROR ' + results.error);
	}
	results.totalMs = Math.round(performance.now() - t0);
	say('done', { results });
};
