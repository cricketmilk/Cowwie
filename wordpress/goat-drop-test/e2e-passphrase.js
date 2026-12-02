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
  const until2 = (v) => page.waitForFunction(x => document.body.dataset.view === x, v, { timeout: 8000 }).catch(() => {});
  const until = (s, ms) => page.waitForFunction(x => document.body.dataset.state === x, s, { timeout: ms || 30000 }).catch(() => {});
  await page.goto(`${SITE}/?d=${door}`);
  ok('the door is shut: a passphrase line and no way to paste', (await state()) === 'locked' && await page.isVisible('#pass') && (await page.evaluate(() => getComputedStyle(document.getElementById('t')).pointerEvents)) === 'none');
  ok('the page shows no words at all', (await page.evaluate(() => document.body.innerText.trim())) === '');
  await page.screenshot({ path: shots + '/drop-door.png' });

  // The drawings are behind the same door as the page, and nowhere else.
  res = await fetch(`${SITE}/?d=${door}&a=moth`);
  ok('the drawings are served through the door', res.status === 200 && res.headers.get('content-type') === 'image/webp' && (await res.arrayBuffer()).byteLength > 20000);
  res = await fetch(`${SITE}/?d=${door.slice(0, -1)}${door.endsWith('x') ? 'y' : 'x'}&a=moth`);
  await res.arrayBuffer();
  ok('and not through a wrong one', !/image/.test(res.headers.get('content-type') || ''));
  res = await fetch(`${SITE}/?d=${door}&a=../goat-drop.php`); await res.arrayBuffer();
  ok('nor anything but the drawings', res.status === 404);
  await page.waitForFunction(() => /scale/.test(document.getElementById('world').style.transform) && getComputedStyle(document.documentElement).getPropertyValue('--boil').includes('#b'), null, { timeout: 8000 }).catch(() => {});
  ok('the void is drawn and the lines boil', await page.evaluate(() => { const c = document.getElementById('void'), d = c.getContext('2d').getImageData(0, 0, c.width, c.height).data; let lit = 0; for (let i = 0; i < d.length; i += 4000) if (d[i] + d[i + 1] + d[i + 2] > 40) lit++; return lit > 20 && getComputedStyle(document.documentElement).getPropertyValue('--boil').includes('#b'); }));
  ok('seven relics stand in the ring, the three that need the key sealed', (await page.locator('.relic:visible').count()) === 7 && (await page.locator('.relic.sealed').count()) === 3 && await page.isHidden('#forget'));
  const frames = await page.evaluate(async () => { const f = document.querySelector('#seal i'), seen = new Set(); for (let i = 0; i < 12; i++) { seen.add(f.style.backgroundPosition); await new Promise(r => setTimeout(r, 90)); } return seen.size; });
  ok('each sticker steps through its three drawings', frames === 3, frames);
  await page.click('#tome', { force: true });
  ok('a sealed relic will not open without the passphrase', (await page.evaluate(() => document.body.dataset.view)) === 'void' && (await page.evaluate(() => document.activeElement.id)) === 'pass');
  // Dragging the dark moves the camera; the compass brings it back.
  await page.mouse.move(200, 300); await page.mouse.down(); await page.mouse.move(420, 380, { steps: 5 }); await page.mouse.up();
  ok('the void can be dragged, and the compass says how far', /\d{4}/.test(await page.getAttribute('#home', 'data-at')));
  await page.click('#home'); await page.waitForFunction(() => document.getElementById('home').dataset.at === '', null, { timeout: 5000 }).catch(() => {});
  ok('the compass comes back to the centre', (await page.getAttribute('#home', 'data-at')) === '');
  await page.click('#veil');
  ok('the veil hides everything but the dark', await page.evaluate(() => getComputedStyle(document.getElementById('world')).opacity === '0' && getComputedStyle(document.getElementById('world')).pointerEvents === 'none'));
  await page.keyboard.press('Escape');
  ok('and Escape lifts it', await page.evaluate(() => !document.body.dataset.veil));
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
  await page.click('#open', { force: true }); // the goat itself is the way in
  await until('open');
  ok('the phone\'s passphrase opens the void', (await state()) === 'open', await state());

  ok('and unseals the relics, with a lock to shut it again', (await page.locator('.relic.sealed').count()) === 0 && !(await page.locator('#flame.sealed').count()));
  await page.keyboard.press('3'); // the grimoire, by its number
  await until2('rite');
  await page.waitForFunction(() => document.activeElement.id === 't', null, { timeout: 3000 }).catch(() => {});
  ok('going in lands on the place to paste', (await page.evaluate(() => document.body.dataset.view + ' ' + document.body.dataset.mode + ' ' + document.activeElement.id)) === 'rite list t');
  await page.screenshot({ path: shots + '/drop-rite.png' });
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
  ok('remembering skips the passphrase next time', (await state()) === 'open' && !(await page.locator('#flame.sealed').count()));

  // A note for Cases: what goes in through the moth is marked, so the phone files it there and not as a hire list.
  const note = 'maple lantern cleared full duty 12/20';
  await page.click('#moth', { force: true });
  await until2('rite');
  ok('the moth opens on a note', (await page.evaluate(() => document.body.dataset.mode)) === 'note');
  await page.fill('#t', note);
  await page.click('#send');
  await until('sent', 8000);
  [s, j] = await post(`/c/${channel}/take`, { take });
  const arrived = s === 200 && j.drops.length === 1 ? decrypt(j.drops[0].iv, j.drops[0].ct) : '';
  ok('a note arrives marked as a note, and decrypts with the phone\'s key', arrived === '#case\n' + note, [s, arrived]);
  ok('and what went over the wire shows neither the mark nor the note', !wire.join('\n').includes('#case') && !wire.join('\n').includes('lantern'));
  await until('open', 8000);
  await page.keyboard.press('Escape');
  await until2('void');
  ok('Escape comes back out to the star', (await page.evaluate(() => document.body.dataset.view)) === 'void');
  const stored = await page.evaluate(() => localStorage.getItem('goat-drop'));
  ok('what is remembered is not the passphrase itself', stored && !passphrase.split(' ').some(w => stored.includes(' ' + w)) && stored === channel + '.' + key, stored);
  await page.click('#flame', { force: true });
  await until('locked', 8000);
  ok('the lock shuts it again', (await state()) === 'locked' && (await page.evaluate(() => localStorage.getItem('goat-drop'))) === null);

  await browser.close();
  console.log(fails ? `\n${fails} FAILED` : '\nall passed');
  process.exit(fails ? 1 : 0);
})();
