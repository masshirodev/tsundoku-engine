// The walk the headless check runs through BrowserEngine.handle, for one
// extension: the calls tsundoku's client makes (popular, search, details,
// chapters, pages), as POST /dalvik frames, timed. It only needs a
// `handle(head, bodyBase64)` that answers a frame, so the worker (CheerpJ)
// and any other driver share it.
//
// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

const enc = new TextEncoder();
const dec = new TextDecoder();

export function toBase64(bytes) {
	let s = '';
	for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
	return btoa(s);
}

export function fromBase64(text) {
	const s = atob(text);
	const out = new Uint8Array(s.length);
	for (let i = 0; i < s.length; i++) out[i] = s.charCodeAt(i);
	return out;
}

/** A frame `STATUS\nName: value\n...\n\nBASE64` as {status, headers, body}. */
export function parseFrame(frame) {
	const blank = frame.indexOf('\n\n');
	const lines = (blank < 0 ? frame : frame.slice(0, blank)).split('\n');
	const headers = {};
	for (const line of lines.slice(1)) {
		const i = line.indexOf(':');
		if (i > 0) headers[line.slice(0, i).trim().toLowerCase()] = line.slice(i + 1).trim();
	}
	return { status: Number(lines[0]), headers, body: blank < 0 ? new Uint8Array() : fromBase64(frame.slice(blank + 2)) };
}

// The engine uses the caller's User-Agent for a source's requests (as it does
// tsundoku's). Not a browser's: the check's relay fetches with Node's TLS, and
// a source may refuse a browser's User-Agent over a TLS that isn't one
// (MangaDex's API answers 403), which a real browser never shows.
const CHECK_UA = 'tsundoku-engine-check';

/** One POST /dalvik through the engine, its JSON answer and how long it took. */
async function dalvik(handle, body) {
	const t = performance.now();
	const frame = await handle(`POST\n/dalvik\nContent-Type: application/json\nUser-Agent: ${CHECK_UA}\n`, toBase64(enc.encode(JSON.stringify(body))));
	const ms = Math.round(performance.now() - t);
	const answer = parseFrame(String(frame));
	const text = dec.decode(answer.body);
	let json = null;
	try {
		json = JSON.parse(text);
	} catch {}
	return { ms, status: answer.status, json, text, handle: answer.headers['x-mangayomi-extension-id'] };
}

const short = (s, n = 70) => (s == null ? '' : String(s).replace(/\s+/g, ' ').slice(0, n));

/**
 * Walks one extension. `ext` is {name, kind, sourceId, query}; `apk` its
 * bytes. Every step is recorded, failures included, and the walk stops at
 * the first step that leaves nothing to walk on.
 */
export async function walk(handle, ext, apk, log = () => {}) {
	const steps = [];
	let extensionId = null;
	const base = () => (extensionId ? { extensionId } : { data: toBase64(apk) });
	const step = async (name, body, summarise) => {
		const r = await dalvik(handle, { ...base(), sourceId: ext.sourceId, ...body });
		if (r.handle) extensionId = r.handle;
		const ok = r.status === 200 && r.json != null;
		const summary = ok ? summarise(r.json) : `HTTP ${r.status} ${short(r.json?.error ?? r.text, 300)}`;
		steps.push({ name, ms: r.ms, ok, summary });
		log(`${ext.name.padEnd(12)} ${name.padEnd(9)} ${String(r.ms).padStart(6)} ms  ${ok ? '' : 'FAILED '}${summary}`);
		return ok ? r.json : null;
	};

	const popular = await step('popular', { method: 'getPopularManga', page: 1 }, (j) => `${j.mangas?.length} series, next ${j.hasNextPage}: ${short(j.mangas?.[0]?.title, 40)}`);
	await step('popular2', { method: 'getPopularManga', page: 2 }, (j) => `${j.mangas?.length} series: ${short(j.mangas?.[0]?.title, 40)}`);
	const search = await step('search', { method: 'getSearchManga', page: 1, search: ext.query, filterList: [] }, (j) => `${j.mangas?.length} series: ${short(j.mangas?.[0]?.title, 40)}`);
	const manga = popular?.mangas?.[0] ?? search?.mangas?.[0];
	if (!manga) return steps;
	await step('details', { method: 'getDetailsManga', mangaData: manga }, (j) => `${short(j.title, 30)} by ${short(j.author, 20)}, status ${j.status}`);
	const chapters = await step('chapters', { method: 'getChapterList', mangaData: manga }, (j) => `${j.length} chapters: ${short(j[0]?.name, 40)}`);
	// The oldest chapter: the newest is often locked or not out yet on official sources.
	const chapter = chapters?.[ext.chapter === 'first' ? 0 : chapters.length - 1];
	if (!chapter) return steps;
	const pages = await step('pages', { method: 'getPageList', chapterData: chapter }, (j) => `${j.pageList?.length ?? j.length} pages: ${short((j.pageList ?? j)[0]?.imageUrl ?? (j.pageList ?? j)[0]?.url, 60)}`);
	const first = (pages?.pageList ?? pages ?? [])[0];
	const imageUrl = first?.imageUrl ?? first?.url;
	// An image through the engine's own /image/ proxy, when it handed one out.
	const proxy = /\/image\/[^/?#]+$/.exec(imageUrl ?? '');
	if (proxy) {
		const t = performance.now();
		const answer = parseFrame(String(await handle(`GET\n${proxy[0]}\n`, '')));
		const ms = Math.round(performance.now() - t);
		const b = answer.body;
		const magic = [...b.slice(0, 4)].map((x) => x.toString(16).padStart(2, '0')).join('');
		const ok = answer.status === 200 && b.length > 100;
		const summary = `${answer.status} ${b.length} bytes ${answer.headers['content-type'] ?? ''} ${magic}`;
		steps.push({ name: 'image', ms, ok, summary });
		log(`${ext.name.padEnd(12)} ${'image'.padEnd(9)} ${String(ms).padStart(6)} ms  ${ok ? '' : 'FAILED '}${summary}`);
	}
	return steps;
}

/** How many series' details the small-call comparison asks for, each way. */
const SMALL = 16;

/**
 * The probe for calls at once (`--probe=covers`, README.md): a browse grid's
 * covers through `handle` one at a time (today's client), then through
 * `submit` several at a time, and a series' details alone and asked while the
 * covers run. `submit(head, body, { page })` is the client's side: it answers
 * when the engine delivers, keeps no more calls in flight than the engine has
 * threads, and starts a page's call before any waiting cover.
 *
 * Every batch is different covers (popular pages 1-5), so none is answered
 * from what another left in a cache. The first popular call sends
 * the APK and converts it, so it warms the extension before anything is timed.
 */
export async function covers(handle, submit, ext, apk, log = () => {}, count = 32) {
	const out = { extension: ext.name, count };
	let extensionId = null;
	const call = async (body) => {
		const r = await dalvik(handle, { ...(extensionId ? { extensionId } : { data: toBase64(apk) }), sourceId: ext.sourceId, ...body });
		if (r.handle) extensionId = r.handle;
		if (r.status !== 200 || r.json == null) throw new Error(`${body.method}: HTTP ${r.status} ${short(r.json?.error ?? r.text, 300)}`);
		return r;
	};
	const mangas = [];
	out.popular = [];
	for (let page = 1; mangas.length < count * 3 && page <= 10; page++) {
		const r = await call({ method: 'getPopularManga', page });
		out.popular.push(r.ms);
		mangas.push(...(r.json.mangas ?? []));
		log(`covers    popular ${page} ${String(r.ms).padStart(6)} ms  ${mangas.length} series`);
		if (!r.json.hasNextPage) break;
	}
	const urls = mangas.map((m) => /\/image\/[^/?#]+$/.exec(m.thumbnail_url ?? m.imageUrl ?? '')?.[0]).filter(Boolean);
	// The batches that only keep the threads busy while a series is opened are half as long.
	if (urls.length < count * 3) throw new Error(`only ${urls.length} /image/ covers in ${mangas.length} series, ${count * 3} needed`);
	const [before, after] = [urls.slice(0, count), urls.slice(count, count * 2)];
	const [busyAll, busyReserved] = [urls.slice(count * 2, count * 2.5), urls.slice(count * 2.5, count * 3)];

	const cover = async (path, run) => {
		const t = performance.now();
		const answer = parseFrame(String(await run(`GET\n${path}\n`, '')));
		const c = { ms: Math.round(performance.now() - t), status: answer.status, bytes: answer.body.length };
		if (answer.status !== 200) c.said = short(dec.decode(answer.body), 200);
		return c;
	};
	const summary = (calls, wallMs) => {
		const ms = calls.map((c) => c.ms).sort((a, b) => a - b);
		return {
			wallMs,
			ok: calls.filter((c) => c.status === 200 && c.bytes > 100).length,
			bytes: calls.reduce((n, c) => n + c.bytes, 0),
			perCallMs: { min: ms[0], median: ms[Math.floor(ms.length / 2)], max: ms.at(-1) },
			calls
		};
	};

	// 1. Today's client: one call into Java at a time, each waiting out its round trip.
	let t = performance.now();
	const serial = [];
	for (const path of before) serial.push(await cover(path, handle));
	out.handleSerial = summary(serial, Math.round(performance.now() - t));
	log(`covers    handle, one at a time ${String(out.handleSerial.wallMs).padStart(6)} ms  ${out.handleSerial.ok}/${count} ok`);

	// 2. Through submit, the client keeping its own queue.
	const pooled = async (paths) => {
		const t = performance.now();
		const calls = await Promise.all(paths.map((path) => cover(path, (h, b) => submit(h, b, { page: false }))));
		return summary(calls, Math.round(performance.now() - t));
	};
	const details = async (manga, run) => {
		const t = performance.now();
		const frame = await run(`POST\n/dalvik\nContent-Type: application/json\nUser-Agent: ${CHECK_UA}\n`, toBase64(enc.encode(JSON.stringify({ extensionId, sourceId: ext.sourceId, method: 'getDetailsManga', mangaData: manga }))));
		const answer = parseFrame(String(frame));
		return { ms: Math.round(performance.now() - t), status: answer.status, bytes: answer.body.length };
	};
	out.submitPooled = await pooled(after);
	log(`covers    submit, pooled        ${String(out.submitPooled.wallMs).padStart(6)} ms  ${out.submitPooled.ok}/${count} ok`);

	// Small calls, whose time is nearly all the round trip: the same comparison
	// without megabytes of cover to copy through Java, which shows whether the
	// engine's threads overlap on network waits at all.
	const smallSerial = [];
	t = performance.now();
	for (const manga of mangas.slice(2, 2 + SMALL)) smallSerial.push(await details(manga, handle));
	out.detailsSerial = summary(smallSerial, Math.round(performance.now() - t));
	log(`covers    ${SMALL} details, handle ${String(out.detailsSerial.wallMs).padStart(6)} ms`);
	t = performance.now();
	const smallPooled = await Promise.all(mangas.slice(2 + SMALL, 2 + SMALL * 2).map((manga) => details(manga, (h, b) => submit(h, b, { page: false }))));
	out.detailsPooled = summary(smallPooled, Math.round(performance.now() - t));
	log(`covers    ${SMALL} details, submit ${String(out.detailsPooled.wallMs).padStart(6)} ms`);

	// 3. A series opened with nothing else running, then 4. others opened
	// while a batch of covers runs, put ahead of the covers still waiting,
	// once with every thread open to covers, so the series waits for one to
	// finish, and once with a thread held back for pages, when the client can
	// (`reserve`). Each is asked alone again afterwards, but that re-asks the
	// series just opened, which a cache may answer: `detailsAlone`, a series
	// asked with nothing running before it, is the baseline to compare with.
	const page = (h, b) => submit(h, b, { page: true });
	out.detailsAlone = await details(mangas[0], page);
	log(`covers    details alone         ${String(out.detailsAlone.ms).padStart(6)} ms  HTTP ${out.detailsAlone.status}`);
	const opened = async (paths, manga, label) => {
		let done = 0;
		let markSecond;
		const second = new Promise((resolve) => (markSecond = resolve));
		const t = performance.now();
		const batch = Promise.all(
			paths.map((path) =>
				cover(path, (h, b) => submit(h, b, { page: false })).then((c) => {
					if (++done === 2) markSecond();
					return c;
				})
			)
		);
		await second;
		const askedAt = done;
		const during = { ...(await details(manga, page)), coversDoneWhenAsked: askedAt, coversDoneWhenAnswered: done };
		const covered = summary(await batch, Math.round(performance.now() - t));
		const alone = await details(manga, page);
		log(`covers    details during covers ${String(during.ms).padStart(6)} ms  HTTP ${during.status}, alone ${alone.ms} ms (${label})`);
		return { during, alone, covers: { wallMs: covered.wallMs, ok: covered.ok, perCallMs: covered.perCallMs } };
	};
	out.openedDuring = await opened(busyAll, mangas[1], 'every thread to covers');
	if (submit.reserve) {
		submit.reserve(1);
		try {
			out.openedDuringReserved = await opened(busyReserved, mangas[2 + SMALL * 2], 'a thread kept for pages');
		} finally {
			submit.reserve(0);
		}
	}
	return out;
}
