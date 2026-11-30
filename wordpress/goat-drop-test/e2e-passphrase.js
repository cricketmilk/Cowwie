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
  ok('a wrong door gets the ordinary site, not the page', !(await res.text()).includes('<title>Drop</title>'));

  await page.goto(`${SITE}/?d=${door}`);
  ok('the door asks for the passphrase and shows no paste box', await page.isVisible('#unlock') && !(await page.isVisible('#app')));
  await page.screenshot({ path: shots + '/drop-door.png' });

  await page.fill('#pass', 'wrong words entirely not the phrase');
  await page.click('#open');
  await page.waitForFunction(() => /not right|Too many/.test(document.getElementById('ustatus').textContent), null, { timeout: 30000 });
  ok('a wrong passphrase is told so, and gets no further', (await page.textContent('#ustatus')).includes('not right') && !(await page.isVisible('#app')), await page.textContent('#ustatus'));

  // Typed sloppily: capitals, doubled spaces, a hyphen. Still the same passphrase.
  const sloppy = passphrase.split(' ').map((w, i) => i === 0 ? w.toUpperCase() : w).join('  ').replace('  ', '-');
  await page.fill('#pass', sloppy);
  await page.check('#keep');
  await page.click('#open');
  await page.waitForSelector('#app:not([hidden])', { timeout: 30000 });
  ok('the phone\'s passphrase opens the paste box', await page.isVisible('#app') && !(await page.isVisible('#unlock')));

  await page.evaluate(t => navigator.clipboard.writeText(t), sheet);
  await page.focus('#t'); await page.keyboard.press('Control+V');
  await page.click('#send');
  await page.waitForFunction(() => document.getElementById('status').textContent.startsWith('Sent'), null, { timeout: 8000 }).catch(() => {});
  ok('the page says sent', (await page.textContent('#status')).startsWith('Sent 3 rows'), await page.textContent('#status'));

  const sent = wire.join('\n');
  ok('the passphrase never left the browser', !sent.includes(passphrase) && !sent.includes(encodeURIComponent(passphrase)));
  ok('nor the key, nor a name', !sent.includes(key) && !/Alvarez|Wei Chen/.test(sent));
  ok('no page errors', errors.length === 0, errors);

  let [s, j] = await post(`/c/${channel}/take`, { take });
  ok('the phone\'s take-secret collects it', s === 200 && j.drops.length === 1, [s, j]);
  ok('and the phone\'s key decrypts it to exactly what was pasted', s === 200 && j.drops.length === 1 && decrypt(j.drops[0].iv, j.drops[0].ct) === sheet);

  // Remembered: next visit goes straight to the paste box, no typing.
  await page.goto(`${SITE}/?d=${door}`);
  await page.waitForSelector('#app:not([hidden])', { timeout: 8000 }).catch(() => {});
  ok('"Remember on this computer" skips the passphrase next time', await page.isVisible('#app') && await page.isVisible('#forget'));
  const stored = await page.evaluate(() => localStorage.getItem('goat-drop'));
  ok('what is remembered is not the passphrase itself', stored && !passphrase.split(' ').some(w => stored.includes(' ' + w)) && stored === channel + '.' + key, stored);
  await page.click('#forget');
  await page.waitForSelector('#unlock:not([hidden])', { timeout: 8000 }).catch(() => {});
  ok('"Forget this computer" brings the passphrase prompt back', await page.isVisible('#unlock') && (await page.evaluate(() => localStorage.getItem('goat-drop'))) === null);

  await browser.close();
  console.log(fails ? `\n${fails} FAILED` : '\nall passed');
  process.exit(fails ? 1 : 0);
})();
