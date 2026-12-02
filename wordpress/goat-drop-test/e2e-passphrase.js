// The passphrase door, end to end, against a phone that really paired.
//
// The app's DropLiveTest pairs with the local site and writes what the phone
// then holds (door, passphrase, channel, key, take-secret) to a file. This
// script is the other computer: it types the phone's passphrase into the page
// in Chromium, pastes a sheet, sends it, and checks that what arrives can be
// collected and decrypted with exactly what the phone has.
//
// usage: node e2e-passphrase.js <file written by DropLiveTest> <dir for screenshots>   (site at http://127.0.0.1:8088)
const { chromium } = require('playwright');
const crypto = require('crypto');
const fs = require('fs');

const SITE = 'http://127.0.0.1:8088';
const [door, passphrase, channel, key, take] = fs.readFileSync(process.argv[2], 'utf8').trim().split('\n');
const shots = process.argv[3];
const api = (r) => `${SITE}/?rest_route=/goat-drop/v1${r}`;
const post = async (r, body) => { const res = await fetch(api(r), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }); let j = null; try { j = await res.json(); } catch {} return [res.status, j]; };
let fails = 0; const ok = (name, cond, extra) => { console.log((cond ? '  ok   ' : '  FAIL ') + name + (cond ? '' : '  ' + JSON.stringify(extra))); if (!cond) fails++; };
function decrypt(iv, ct) { const c = Buffer.from(ct, 'base64url'); const d = crypto.createDecipheriv('aes-256-gcm', Buffer.from(key, 'base64url'), Buffer.from(iv, 'base64url')); d.setAAD(Buffer.from(channel)); d.setAuthTag(c.subarray(c.length - 16)); return Buffer.concat([d.update(c.subarray(0, c.length - 16)), d.final()]).toString(); }

(async () => {
  const sheet = 'Name\tDepartment\tManager\tStart Date\nRosa Alvarez\tICU\tSam Lee\t12/7/2026\nWei Chen\tPharmacy\tLuis Ortega\t12/7/2026';
  const browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: { width: 1100, height: 760 }, permissions: ['clipboard-read', 'clipboard-write'] });
  const page = await ctx.newPage();
  const errors = []; page.on('pageerror', e => errors.push(String(e)));
  const wire = []; page.on('request', r => wire.push(r.method() + ' ' + r.url() + ' ' + (r.postData() || '')));

  let res = await fetch(`${SITE}/?d=${door.slice(0, -1)}${door.endsWith('x') ? 'y' : 'x'}`);
  ok('a wrong door gets the ordinary site, not the page', !(await res.text()).includes('id="swirl"'));

  const state = () => page.evaluate(() => document.body.dataset.state);
  const until = (s, ms) => page.waitForFunction(x => document.body.dataset.state === x, s, { timeout: ms || 30000 }).catch(() => {});
  await page.goto(`${SITE}/?d=${door}`);
  ok('the door is shut: a passphrase line and no way to paste', (await state()) === 'locked' && await page.isVisible('#pass') && (await page.evaluate(() => getComputedStyle(document.getElementById('t')).pointerEvents)) === 'none');
  ok('the page shows no words at all', (await page.evaluate(() => document.body.innerText.trim())) === '');
  await page.screenshot({ path: shots + '/drop-door.png' });

  // The film is behind the same door as the page, and nowhere else.
  res = await fetch(`${SITE}/?d=${door}&v`, { headers: { Range: 'bytes=0-99' } });
  ok('the film is served through the door, in ranges', res.status === 206 && res.headers.get('content-type') === 'video/mp4' && (await res.arrayBuffer()).byteLength === 100);
  res = await fetch(`${SITE}/?d=${door.slice(0, -1)}${door.endsWith('x') ? 'y' : 'x'}&v`);
  await res.arrayBuffer();
  ok('and not through a wrong one', !/video/.test(res.headers.get('content-type') || ''));
  await page.waitForFunction(() => document.getElementById('swirl').currentTime > 0.2, null, { timeout: 8000 }).catch(() => {});
  ok('it plays behind the mark', await page.evaluate(() => { const v = document.getElementById('swirl'); return !v.paused && v.currentTime > 0.2 && v.muted; }));
  ok('six points wait on the ring, one hidden until there is something to forget', (await page.locator('.point:visible').count()) === 5 && (await page.locator('.point').count()) === 6);
  // Sound is made in the page; the star turns it off and on and the choice is kept.
  await page.click('#sound');
  ok('the sound star turns the music off, and remembers', (await page.getAttribute('#sound', 'aria-pressed')) === 'false' && (await page.evaluate(() => localStorage.getItem('goat-sound'))) === '0');
  await page.click('#sound');
  ok('and on again', (await page.getAttribute('#sound', 'aria-pressed')) === 'true' && (await page.evaluate(() => localStorage.getItem('goat-sound'))) === '1');

  await page.fill('#pass', 'wrong words entirely not the phrase');
  await page.keyboard.press('Enter');
  await until('denied');
  ok('a wrong passphrase is refused, and gets no further', (await state()) === 'denied' && (await page.evaluate(() => document.body.dataset.status)) === '404', await state());
  await until('locked', 5000);

  // Typed sloppily: capitals, doubled spaces, a hyphen. Still the same passphrase.
  const sloppy = passphrase.split(' ').map((w, i) => i === 0 ? w.toUpperCase() : w).join('  ').replace('  ', '-');
  await page.fill('#pass', sloppy);
  await page.click('#keep');
  ok('the star lights when asked to remember', (await page.getAttribute('#keep', 'aria-pressed')) === 'true');
  await page.click('#open', { position: { x: 300, y: 250 } }); // the goat itself is the way in
  await until('open');
  ok('the phone\'s passphrase opens the void', (await state()) === 'open', await state());

  await page.evaluate(t => navigator.clipboard.writeText(t), sheet);
  await page.focus('#t'); await page.keyboard.press('Control+V');
  await page.click('#send');
  await until('sent', 8000);
  ok('the page shows it sent', (await state()) === 'sent' && (await page.evaluate(() => document.body.dataset.sent)) === '3', await state());

  const sent = wire.join('\n');
  ok('the passphrase never left the browser', !sent.includes(passphrase) && !sent.includes(encodeURIComponent(passphrase)));
  ok('nor the key, nor a name', !sent.includes(key) && !/Alvarez|Wei Chen/.test(sent));
  ok('no page errors', errors.length === 0, errors);

  let [s, j] = await post(`/c/${channel}/take`, { take });
  ok('the phone\'s take-secret collects it', s === 200 && j.drops.length === 1, [s, j]);
  ok('and the phone\'s key decrypts it to exactly what was pasted', s === 200 && j.drops.length === 1 && decrypt(j.drops[0].iv, j.drops[0].ct) === sheet);

  // Remembered: next visit goes straight to the paste box, no typing.
  await page.goto(`${SITE}/?d=${door}`);
  await until('open', 8000);
  ok('remembering skips the passphrase next time', (await state()) === 'open' && await page.isVisible('#forget'));

  // A note for Cases: the pencil star marks what is sent, so the phone files it there and not as a hire list.
  const note = 'maple lantern cleared full duty 12/20';
  await page.click('#note');
  ok('the pencil star turns on note mode', (await page.getAttribute('#note', 'aria-pressed')) === 'true' && (await page.evaluate(() => document.body.dataset.mode)) === 'note');
  await page.fill('#t', note);
  await page.click('#send');
  await until('sent', 8000);
  [s, j] = await post(`/c/${channel}/take`, { take });
  const arrived = s === 200 && j.drops.length === 1 ? decrypt(j.drops[0].iv, j.drops[0].ct) : '';
  ok('a note arrives marked as a note, and decrypts with the phone\'s key', arrived === '#case\n' + note, [s, arrived]);
  ok('and what went over the wire shows neither the mark nor the note', !wire.join('\n').includes('#case') && !wire.join('\n').includes('lantern'));
  await page.click('#note');
  ok('the star turns it off again', (await page.getAttribute('#note', 'aria-pressed')) === 'false' && (await page.evaluate(() => document.body.dataset.mode || '')) !== 'note');
  await until('open', 8000);
  const stored = await page.evaluate(() => localStorage.getItem('goat-drop'));
  ok('what is remembered is not the passphrase itself', stored && !passphrase.split(' ').some(w => stored.includes(' ' + w)) && stored === channel + '.' + key, stored);
  await page.click('#forget');
  await until('locked', 8000);
  ok('the forget star shuts it again', (await state()) === 'locked' && (await page.evaluate(() => localStorage.getItem('goat-drop'))) === null);

  await browser.close();
  console.log(fails ? `\n${fails} FAILED` : '\nall passed');
  process.exit(fails ? 1 : 0);
})();
