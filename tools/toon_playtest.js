// Play-through test of one cartoon lesson in the real app (phone WebView or the Windows app), over the DevTools protocol.
// node tools/toon_playtest.js <devtools http base, e.g. http://127.0.0.1:9222> <toon slug> <folder for screenshots and result>
// Passes only if every line played its own voice file to the end (no errors, no fallback voice),
// the cartoon reached its end, and "Start 10 questions" opened 10 questions of the topic doctor.
const fs = require('fs');
const [BASE, SLUG, OUT] = process.argv.slice(2);
const sleep = ms => new Promise(r => setTimeout(r, ms));
fs.mkdirSync(OUT, { recursive: true });
const log = m => { console.log(m); fs.appendFileSync(`${OUT}/log.txt`, m + '\n'); };
async function page() {
  for (let k = 0; k < 90; k++) {
    try { const j = await (await fetch(BASE + '/json')).json(); const t = j.find(x => x.type === 'page' && /index\.html/.test(x.url)); if (t) return t; } catch (e) {}
    await sleep(2000);
  }
  throw new Error('app page not found');
}
(async () => {
  const t = await page(); log('page: ' + t.url);
  const ws = new WebSocket(t.webSocketDebuggerUrl); let id = 0; const wait = {}; const errs = [];
  await new Promise((r, j) => { ws.onopen = r; ws.onerror = j; });
  ws.onmessage = e => {
    const m = JSON.parse(typeof e.data === 'string' ? e.data : e.data.toString());
    if (m.id && wait[m.id]) { wait[m.id](m); delete wait[m.id]; }
    if (m.method === 'Runtime.exceptionThrown') errs.push((m.params.exceptionDetails.exception || {}).description || m.params.exceptionDetails.text);
    if (m.method === 'Runtime.consoleAPICalled' && m.params.type === 'error') errs.push(m.params.args.map(a => a.value || a.description).join(' '));
  };
  const cmd = (method, params = {}) => new Promise(r => { const n = ++id; wait[n] = r; ws.send(JSON.stringify({ id: n, method, params })); });
  const ev = async (expression, gesture) => { const r = await cmd('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true, userGesture: !!gesture }); return r.result && r.result.result ? r.result.result.value : undefined; };
  let shot = 0;
  const snap = async name => { const r = await cmd('Page.captureScreenshot', { format: 'png' }); if (r.result) fs.writeFileSync(`${OUT}/${require('path').basename(OUT)}-${String(++shot).padStart(2, '0')}-${name}.png`, Buffer.from(r.result.data, 'base64')); };
  await cmd('Runtime.enable'); await cmd('Page.enable');
  let ready = false;
  for (let k = 0; k < 60 && !ready; k++) { ready = await ev(`!!(window.mtsToonTest&&mtsToonTest.has(${JSON.stringify(SLUG)}))`); if (!ready) await sleep(2000); }
  if (!ready) { await snap('not-ready'); log('FAIL: cartoon data did not load'); process.exit(1); }
  await snap('app-open');
  log('start: ' + await ev(`mtsToonTest.play(${JSON.stringify(SLUG)})`, true));
  const t0 = Date.now(); let s = {}, lastShot = 0;
  while (Date.now() - t0 < 25 * 60000) {
    await sleep(5000);
    s = await ev('mtsToonTest.stat()') || {};
    if (Date.now() - lastShot > 60000) { lastShot = Date.now(); await snap('line' + s.play); log(JSON.stringify(s)); }
    if (s.done || s.err > 3 || s.fb > 3) break;
  }
  await snap('end');
  const go = await ev('mtsToonTest.go()', true); await sleep(2500);
  const q = await ev('mtsToonTest.q()') || {}; await snap('questions');
  const res = { slug: SLUG, lines: s.lines, played: s.play, ended: s.end, audio_errors: s.err, fallback_voice: s.fb, stalls: s.stall || 0, reached_end: !!s.done, questions: q.n, topic_doctor: q.fix, go, minutes: Math.round((Date.now() - t0) / 6000) / 10, page_errors: errs.slice(0, 10) };
  const pass = res.reached_end && res.played === res.lines && res.ended === res.lines && !res.audio_errors && !res.fallback_voice && !res.stalls && res.questions === 10 && res.topic_doctor && !errs.length;
  res.pass = pass; log(JSON.stringify(res)); fs.writeFileSync(`${OUT}/${require('path').basename(OUT)}-result.json`, JSON.stringify(res, null, 1));
  ws.close(); process.exit(pass ? 0 : 1);
})().catch(e => { log('FAIL: ' + e.message); process.exit(1); });
