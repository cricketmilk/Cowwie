// The eye and the chat, end to end, against a phone that really paired.
//
// The app's DropLiveTest pairs with the local site and writes what the phone
// holds to a file. Here Node plays that phone (it has the take-secret) and
// Chromium is the computer: the hub's eye opens and shuts with the phone,
// text and files cross both ways and arrive byte for byte, the site lets go
// of each thing once the other side has it, and nothing readable is ever on
// the wire.
//
// usage: node e2e-talk.js <file written by DropLiveTest> <dir for screenshots> <wp dir>   (site at http://127.0.0.1:8088)
const { chromium } = require('playwright');
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const { execSync } = require('child_process');

const SITE = 'http://127.0.0.1:8088';
const [door, , channel, key, take] = fs.readFileSync(process.argv[2], 'utf8').trim().split('\n');
const shots = process.argv[3];
const wp = path.join(process.argv[4], 'wordpress');
fs.mkdirSync(shots, { recursive: true });
const php = (code) => require('child_process').execFileSync('php', ['-r', 'define("WP_USE_THEMES",false); require "wp-load.php"; ' + code], { cwd: wp, encoding: 'utf8' });
const api = (r) => `${SITE}/?rest_route=/goat-drop/v1${r}`;
const post = async (r, body) => { const res = await fetch(api(r), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }); let j = null; try { j = await res.json(); } catch {} return { status: res.status, json: j }; };
let fails = 0; const ok = (name, cond, extra) => { console.log((cond ? '  ok   ' : '  FAIL ') + name + (cond ? '' : '  ' + JSON.stringify(extra))); if (!cond) fails++; };
const K = Buffer.from(key, 'base64url');
function seal(bytes, aad) { const iv = crypto.randomBytes(12); const c = crypto.createCipheriv('aes-256-gcm', K, iv); c.setAAD(Buffer.from(aad)); const ct = Buffer.concat([c.update(bytes), c.final(), c.getAuthTag()]); return { iv: iv.toString('base64url'), ct: ct.toString('base64url') }; }
function unseal(iv, ct, aad) { const b = Buffer.from(ct, 'base64url'); const d = crypto.createDecipheriv('aes-256-gcm', K, Buffer.from(iv, 'base64url')); d.setAAD(Buffer.from(aad)); d.setAuthTag(b.subarray(b.length - 16)); return Buffer.concat([d.update(b.subarray(0, b.length - 16)), d.final()]); }
const newId = () => crypto.randomBytes(16).toString('base64url');
const sleep = (ms) => new Promise(r => setTimeout(r, ms));
const PIECE = 180000;
const phone = (body) => post(`/c/${channel}/talk`, Object.assign({ take }, body || {}));
async function phoneSendText(text) { const h = seal(Buffer.from(JSON.stringify({ k: 'text', text })), channel); return post(`/c/${channel}/talk/put`, { take, id: newId(), iv: h.iv, ct: h.ct, n: 0 }); }
async function phoneSendFile(name, bytes) {
  const id = newId(), n = Math.ceil(bytes.length / PIECE);
  const h = seal(Buffer.from(JSON.stringify({ k: 'file', name, type: '', size: bytes.length })), channel);
  let r = await post(`/c/${channel}/talk/put`, { take, id, iv: h.iv, ct: h.ct, n });
  for (let i = 0; i < n && r.status === 200; i++) { const p = seal(bytes.subarray(i * PIECE, (i + 1) * PIECE), `${channel}|${id}|${i}`); r = await post(`/c/${channel}/talk/put`, { take, id, i, iv: p.iv, ct: p.ct }); }
  return r;
}

(async () => {
  php('goat_drop_talk_wipe(null);');
  // ---- who may ask
  let r = await post(`/c/${channel}/talk`, { take: 'x'.repeat(43) });
  ok('a wrong take-secret is refused', r.status === 403, r);
  r = await post(`/c/${'A'.repeat(22)}/talk`, {});
  ok('an unpaired channel is not found', r.status === 404, r);
  r = await phone({ quiet: true });
  ok('the phone asks quietly: nothing waiting, the page never seen', r.status === 200 && r.json.there === null && r.json.items.length === 0, r);

  const browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: { width: 1100, height: 760 }, acceptDownloads: true });
  const page = await ctx.newPage();
  const errors = []; page.on('pageerror', e => errors.push(String(e))); page.on('console', m => { if (m.type() === 'error') errors.push(m.text()); });
  const wire = []; page.on('request', q => wire.push(q.method() + ' ' + q.url() + ' ' + (q.postData() || '').slice(0, 4000)));

  // ---- the eye on the hub
  await page.goto(`${SITE}/?d=${door}#${channel}.${key}`);
  await page.waitForFunction(() => document.body.dataset.state === 'open');
  await page.waitForFunction(() => document.body.dataset.eye === 'shut');
  ok('the hub shows the eye, shut: a quiet phone is not here', await page.locator('#eye').isVisible());
  r = await phone();
  ok('the phone hears the page was just here', r.json.there !== null && r.json.there <= 6, r.json);
  await page.waitForFunction(() => document.body.dataset.eye === 'open', null, { timeout: 9000 });
  ok('the eye opens when the phone says it is here', true);
  ok('the hub still shows no words', (await page.evaluate(() => document.body.innerText.trim())) === '');
  await sleep(700);
  await page.screenshot({ path: `${shots}/hub-eye-open.png` });
  await phoneSendText('from the phone: the door code is on the fridge');
  await page.waitForFunction(() => document.body.dataset.waiting === '1', null, { timeout: 9000 });
  ok('something waiting shows on the eye', true);
  await page.waitForFunction(() => document.body.dataset.eye === 'shut', null, { timeout: 22000 });
  ok('the eye shuts when the phone stops asking', true);
  await sleep(700);
  await page.screenshot({ path: `${shots}/hub-eye-shut.png` });

  // ---- through the eye to the chat
  await page.locator('#eye').click();
  await page.waitForFunction(() => document.body.dataset.ready === '1');
  ok('the eye leads to the chat', /[?&]talk/.test(page.url()));
  const head = await fetch(`${SITE}/?d=${door}&talk`);
  const csp = head.headers.get('content-security-policy') || '';
  ok('the chat page may reach this site and nothing else', /default-src 'none'/.test(csp) && /connect-src 'self'/.test(csp) && !/https?:/.test(csp) && !/img-src/.test(csp), csp);
  await page.waitForFunction(() => /door code is on the fridge/.test(document.getElementById('log').innerText), null, { timeout: 9000 });
  ok('what the phone said is shown', true);
  ok('it says the phone is not connected', /not connected/.test(await page.locator('#state').innerText()));
  await sleep(4000);
  r = await post(`/c/${channel}/talk`, {});
  ok('the site let go of it once the page had it', r.json.items.length === 0, r.json);
  const keeper = setInterval(() => { phone().catch(() => {}); }, 3000); await phone();
  await page.waitForFunction(() => document.body.dataset.eye === 'open', null, { timeout: 9000 });
  ok('the chat shows the phone connected', /^Phone connected/.test(await page.locator('#state').innerText()));
  clearInterval(keeper);

  // ---- page to phone: text
  await page.locator('#t').fill('from the computer: line one\nline two');
  await page.locator('#t').press('Enter');
  await page.waitForFunction(() => document.querySelectorAll('.m.me').length === 1);
  r = await phone();
  ok('the phone finds one thing waiting', r.json.items.length === 1 && r.json.items[0].n === 0, r.json);
  let item = r.json.items[0];
  ok('it opens with the phone\'s key to exactly what was typed', JSON.parse(unseal(item.iv, item.ct, channel)).text === 'from the computer: line one\nline two');
  r = await phone();
  ok('it waits until the phone says it has it', r.json.items.length === 1);
  r = await phone({ got: [item.id] });
  ok('and is gone once it does', r.json.items.length === 0, r.json);

  // ---- page to phone: a file of exactly 10 MB
  const big = crypto.randomBytes(10 * 1024 * 1024);
  await page.locator('#pick').setInputFiles({ name: 'scan of the binder.pdf', mimeType: 'application/pdf', buffer: big });
  await page.waitForFunction(() => /sent$/.test((document.querySelector('.m.me:last-child .f span') || {}).textContent || ''), null, { timeout: 180000 });
  r = await phone();
  item = r.json.items[0];
  ok('a 10 MB file arrives as one thing in 59 pieces', r.json.items.length === 1 && item.n === 59, r.json.items.map(i => i.n));
  const label = JSON.parse(unseal(item.iv, item.ct, channel));
  ok('its name and size are sealed in its label', label.k === 'file' && label.name === 'scan of the binder.pdf' && label.size === big.length, label);
  const parts = [];
  for (let i = 0; i < item.n; i++) { const p = await post(`/c/${channel}/talk/get`, { take, id: item.id, i }); parts.push(unseal(p.json.iv, p.json.ct, `${channel}|${item.id}|${i}`)); }
  ok('the pieces open to the same bytes', Buffer.concat(parts).equals(big));
  r = await post(`/c/${channel}/talk/get`, { id: item.id, i: 0 });
  ok('the page cannot fetch what is waiting for the phone', r.status === 404, r);
  await phone({ got: [item.id] });
  ok('nothing of it is left on the site', php(`echo count(glob(goat_drop_talk_dir(${JSON.stringify(channel)}, false) . "/phone-*"));`).trim() === '0');
  await page.locator('#pick').setInputFiles({ name: 'too big.bin', mimeType: 'application/octet-stream', buffer: Buffer.alloc(10 * 1024 * 1024 + 1) });
  await page.waitForFunction(() => /over 10 MB/.test(document.getElementById('note').textContent));
  ok('a file over 10 MB is refused on the page', true);

  // ---- phone to page: a file
  const small = crypto.randomBytes(400000);
  r = await phoneSendFile('photo of the form.jpg', small);
  ok('the phone sends a file in three pieces', r.status === 200, r);
  await page.waitForFunction(() => /photo of the form\.jpg/.test(document.getElementById('log').innerText), null, { timeout: 9000 });
  const [download] = await Promise.all([page.waitForEvent('download'), page.locator('.m.them button').click()]);
  const saved = fs.readFileSync(await download.path());
  ok('the page saves it under its name, byte for byte', download.suggestedFilename() === 'photo of the form.jpg' && saved.equals(small), download.suggestedFilename());
  await sleep(4000);
  ok('and the site lets go of it', php(`echo count(glob(goat_drop_talk_dir(${JSON.stringify(channel)}, false) . "/page-*"));`).trim() === '0');
  await page.screenshot({ path: `${shots}/chat.png` });

  // ---- what crossed the wire
  const all = wire.join('\n');
  ok('the key never crossed the wire', !all.includes(key));
  ok('nothing typed crossed the wire in the clear', !all.includes('line one') && !all.includes('binder'));
  ok('every request went to this site', wire.every(w => w.split(' ')[1].startsWith(SITE)), wire.filter(w => !w.split(' ')[1].startsWith(SITE)).slice(0, 3));
  ok('no page errors', errors.length === 0, errors.slice(0, 3));
  await browser.close();

  // ---- the rules of the waiting lines
  const id = newId(); const h = seal(Buffer.from('{}'), channel);
  r = await post(`/c/${channel}/talk/put`, { take, id, iv: h.iv, ct: h.ct, n: 65 });
  ok('more than 64 pieces is refused', r.status === 400, r);
  r = await post(`/c/${channel}/talk/put`, { take, id, iv: h.iv, ct: h.ct, n: 2 });
  r = await post(`/c/${channel}/talk/put`, { take, id, iv: h.iv, ct: h.ct, n: 2 });
  ok('an id cannot be used twice', r.status === 400, r);
  r = await post(`/c/${channel}/talk/put`, { take, id, i: 2, iv: h.iv, ct: h.ct });
  ok('a piece beyond the count is refused', r.status === 400, r);
  r = await post(`/c/${channel}/talk`, {});
  ok('a file still arriving is not offered', r.json.items.length === 0, r.json);
  await post(`/c/${channel}/talk/put`, { take, id, i: 0, iv: h.iv, ct: h.ct });
  await post(`/c/${channel}/talk/put`, { take, id, i: 1, iv: h.iv, ct: h.ct });
  r = await post(`/c/${channel}/talk`, {});
  ok('and is once its last piece lands', r.json.items.length === 1 && r.json.items[0].id === id, r.json);
  php(`$d = goat_drop_talk_dir(${JSON.stringify(channel)}, false); foreach (glob($d . "/page-*.h") as $f) { $j = json_decode(file_get_contents($f), true); $j["t"] = time() - 90000; file_put_contents($f, json_encode($j)); } foreach (glob($d . "/page-*") as $f) { touch($f, time() - 90000); }`);
  r = await post(`/c/${channel}/talk`, {});
  ok('after a day it is no longer offered', r.json.items.length === 0, r.json);
  php('goat_drop_talk_sweep();');
  ok('and the sweep deletes it', php(`echo count(glob(goat_drop_talk_dir(${JSON.stringify(channel)}, false) . "/page-*"));`).trim() === '0');
  // Fill the line: three files of 64 small pieces are 195 things waiting; a fourth would pass 240.
  for (let f = 0; f < 3; f++) { const fid = newId(); await post(`/c/${channel}/talk/put`, { take, id: fid, iv: h.iv, ct: h.ct, n: 64 }); for (let i = 0; i < 64; i++) await post(`/c/${channel}/talk/put`, { take, id: fid, i, iv: h.iv, ct: h.ct }); }
  r = await post(`/c/${channel}/talk/put`, { take, id: newId(), iv: h.iv, ct: h.ct, n: 64 });
  ok('a full line tells the sender to wait', r.status === 429 && r.json.error === 'queue_full', r);
  r = await post(`/c/${channel}/talk/put`, { take, id: newId(), iv: h.iv, ct: h.ct, n: 0 });
  ok('a short message still fits', r.status === 200, r);
  php('goat_drop_talk_wipe(null);');
  ok('unpairing wipes every line', php('$u = wp_upload_dir(null, false); echo count(glob($u["basedir"] . "/goat-drop-talk/*", GLOB_ONLYDIR));').trim() === '0');
  const db = fs.readdirSync(path.join(wp, 'wp-content', 'database')).filter(f => !f.startsWith('.') && !f.endsWith('.php') && !f.endsWith('.html')).map(f => fs.readFileSync(path.join(wp, 'wp-content', 'database', f))).reduce((a, b) => Buffer.concat([a, b]), Buffer.alloc(0));
  ok('neither the key nor anything said is in the database', !db.includes(key) && !db.includes('door code is on the fridge') && !db.includes('line one'));

  console.log(fails === 0 ? '\nall passed' : `\n${fails} failed`);
  process.exit(fails === 0 ? 0 : 1);
})().catch(e => { console.error(e); process.exit(1); });
