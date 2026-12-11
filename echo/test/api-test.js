// Holds any implementation of the room to the same behaviour.
//   node test/api-test.js http://127.0.0.1:8040 [api path, default /api/echo]
// Start the room under test with ECHO_GAP_MS=600 so the waits here are short; a
// fresh (or wiped) room is assumed.
const BASE = process.argv[2] || 'http://127.0.0.1:8040';
const API = BASE + (process.argv[3] || '/api/echo');
const Q = API.includes('?') ? '&' : '?';
const tok = () => require('crypto').randomBytes(16).toString('hex');
const get = async (s, since) => { const r = await fetch(`${API}${Q}s=${s}${since ? '&since=' + since : ''}`); return [r.status, await r.json(), r]; };
const post = async (s, m, type = 'application/json') => { const r = await fetch(API, { method: 'POST', headers: { 'Content-Type': type }, body: JSON.stringify({ s, m }) }); let j = null; try { j = await r.json(); } catch {} return [r.status, j]; };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
let fails = 0; const ok = (name, cond, extra) => { console.log((cond ? '  ok   ' : '  FAIL ') + name + (cond ? '' : '  ' + JSON.stringify(extra))); if (!cond) fails++; };

(async () => {
  const a = tok(), b = tok();
  let [s, j, r] = await get(a);
  ok('GET answers with the room', s === 200 && Array.isArray(j.messages) && j.here === 1 && j.open === true && j.ttl > 0 && Math.abs(j.now - Date.now()) < 5000, j);
  ok('and is never cached', /no-store/.test(r.headers.get('cache-control')));
  ok('a handle looks like WITNESS_09', /^[A-Z]+_\d\d$/.test(j.you), j.you);
  const nameA = j.you;
  [s, j] = await get(a);
  ok('the same session keeps its handle and is counted once', j.you === nameA && j.here === 1, j);
  [s, j] = await get(b);
  ok('a second session makes two here', j.here === 2, j);

  [s, j] = await post(a, 'hello <b>out</b> there <script>alert(1)</script> i <3 this');
  ok('a message is accepted', s === 200 && j.ok && j.id > 0, [s, j]);
  const firstId = j.id;
  [s, j] = await get(b);
  const m = j.messages[j.messages.length - 1];
  ok('and comes back with the sender\'s handle', m && m.id === firstId && m.h === nameA, m);
  ok('with tags removed and a lone < kept', m.m === 'hello out there alert(1) i <3 this', m.m);
  [s, j] = await post(a, 'again');
  ok('a second message straight away is told to wait', s === 429 && j.error === 'slow' && j.wait > 0 && j.wait <= 3000, [s, j]);
  [s, j] = await post(b, 'x'.repeat(500) + '‮evil\nline\ttwo');
  ok('another session is not held up by the first', s === 200, [s, j]);
  [s, j] = await get(a, firstId);
  ok('since= returns only what is newer', j.messages.length === 1 && j.messages[0].id > firstId, j.messages);
  ok('long messages are cut to 200 characters on one line', Array.from(j.messages[0].m).length === 200 && !/[\n\t‮]/.test(j.messages[0].m));

  [s, j] = await post(tok(), '   \n ');
  ok('an empty message is refused', s === 400, [s, j]);
  [s, j] = await post(tok(), '<i></i>');
  ok('so is one that is only tags', s === 400, [s, j]);
  [s, j] = await post(tok(), 'sneaky', 'text/plain');
  ok('a post that is not JSON is refused (no cross-site posting)', s === 415, [s, j]);
  let res = await fetch(API, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: '{"s":"' + tok() + '","m":"' + 'y'.repeat(9000) + '"}' });
  ok('an oversized body is refused', res.status === 413, res.status);
  res = await fetch(API, { method: 'DELETE' });
  ok('other verbs are refused', res.status === 405, res.status);

  // One address may send 8 messages in 20 seconds however many sessions it invents. Two are already in.
  const codes = [];
  for (let i = 0; i < 8; i++) codes.push((await post(tok(), 'flood ' + i))[0]);
  ok('a flood from fresh sessions stops at the address limit', codes.filter((c) => c === 200).length === 6 && codes.slice(6).every((c) => c === 429), codes);

  console.log('  ...waiting out the limits');
  await sleep(21000);
  const c = tok();
  for (let i = 0; i < 45; i++) {
    [s, j] = await post(c, 'm' + i);
    if (s === 429) { await sleep(j.wait + 30); i--; }
  }
  [s, j] = await get(a);
  ok('only the last 40 messages are kept', j.messages.length === 40 && j.messages[39].m === 'm44' && j.messages[0].m === 'm5', [j.messages.length, j.messages[0], j.messages[39]]);
  ok('ids only ever rise', j.messages.every((x, i, l) => i === 0 || x.id > l[i - 1].id));
  await sleep(31000);
  [s, j] = await get(a);
  ok('sessions that stopped polling are no longer counted', j.here === 1, j.here);

  console.log(fails ? `\n${fails} FAILED` : '\nall passed');
  process.exit(fails ? 1 : 0);
})();
