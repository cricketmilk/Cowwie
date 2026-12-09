// End-to-end test of the Goat Drop plugin and its paste page against a real local WordPress.
// usage: node e2e.js <dir containing wordpress/> <dir for screenshots>   (site at http://127.0.0.1:8088)
const { chromium } = require('playwright');
const crypto = require('crypto');
const { execSync } = require('child_process');
const SITE = 'http://127.0.0.1:8088';
const b64 = (b) => Buffer.from(b).toString('base64url');
const api = (r) => `${SITE}/?rest_route=/goat-drop/v1${r}`;
const post = async (r, body) => { const res = await fetch(api(r), { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }); let j = null; try { j = await res.json(); } catch {} return [res.status, j]; };
const opt = (name) => execSync(`php -r 'define("WP_USE_THEMES",false); require "${process.argv[2]}/wordpress/wp-load.php"; echo get_option("${name}");'`).toString().trim();
let fails = 0; const ok = (name, cond, extra) => { console.log((cond ? '  ok   ' : '  FAIL ') + name + (cond ? '' : '  ' + JSON.stringify(extra))); if (!cond) fails++; };
function decrypt(key, channel, iv, ct) { const c = Buffer.from(ct, 'base64url'); const d = crypto.createDecipheriv('aes-256-gcm', Buffer.from(key, 'base64url'), Buffer.from(iv, 'base64url')); d.setAAD(Buffer.from(channel)); d.setAuthTag(c.subarray(c.length - 16)); return Buffer.concat([d.update(c.subarray(0, c.length - 16)), d.final()]).toString(); }

(async () => {
  const channel = b64(crypto.randomBytes(16)), key = b64(crypto.randomBytes(32)), take = b64(crypto.randomBytes(32));
  const takeHash = crypto.createHash('sha256').update(take).digest('hex');
  // A fresh run must not trip over the last run's rate limits.
  execSync(`php -r 'define("WP_USE_THEMES",false); require "${process.argv[2]}/wordpress/wp-load.php"; global $wpdb; foreach ($wpdb->get_col("SELECT option_name FROM $wpdb->options WHERE option_name LIKE \\"_transient_goat_drop_r_%\\"") as $n) { delete_transient(substr($n, 11)); }'`);
  const code = opt('goat_drop_code');

  let [s, j] = await post('/register', { channel, take_hash: takeHash, code: 'wrongwrongwr' });
  ok('a wrong setup code is refused', s === 403, [s, j]);
  [s, j] = await post('/register', { channel, take_hash: takeHash, code });
  ok('the right setup code pairs and returns the slug', s === 200 && j.ok && j.slug === opt('goat_drop_slug'), [s, j]);
  const slug = j.slug;
  ok('the setup code changed after use', opt('goat_drop_code') !== code);
  [s, j] = await post('/register', { channel: b64(crypto.randomBytes(16)), take_hash: takeHash, code });
  ok('the used setup code no longer works', s === 403, [s, j]);

  // --- the page
  let res = await fetch(`${SITE}/?goat-drop=${slug}`);
  const html = await res.text();
  ok('the page is served at the secret address', res.status === 200 && html.includes('id="world"'));
  ok('with no-store, noindex and a strict CSP', /no-store/.test(res.headers.get('cache-control')) && /noindex/.test(res.headers.get('x-robots-tag')) && /default-src 'none'/.test(res.headers.get('content-security-policy')), Object.fromEntries(res.headers));
  ok('the page loads nothing from anywhere else', !/(src|href)=["']https?:/.test(html));
  res = await fetch(`${SITE}/?goat-drop=${slug.slice(0, -1)}x`);
  ok('a wrong slug gets the ordinary site, not the page', !(await res.text()).includes('id="world"'));
  for (const u of ['/wp-sitemap.xml', '/wp-sitemap-posts-page-1.xml', '/robots.txt', '/']) {
    const t = await (await fetch(SITE + u)).text();
    ok(`the slug is not in ${u}`, !t.includes(slug));
  }

  const sheet = 'Name\tDepartment\tManager\tStart Date\nDana Okafor\tICU\tSam Lee\t11/3/2026\nPriya Shah\tPharmacy\tKim Park\t11/10/2026\nJosé Núñez\tMed-Surg, 4 West\tRenee Carter\t12/1/2026';
  const browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: { width: 1100, height: 760 }, permissions: ['clipboard-read', 'clipboard-write'] });
  const page = await ctx.newPage();
  const errors = []; page.on('console', m => { if (m.type() === 'error') errors.push(m.text()); }); page.on('pageerror', e => errors.push(String(e)));
  const requests = []; page.on('request', r => requests.push(r.method() + ' ' + r.url() + ' ' + (r.postData() || '')));
  const state = () => page.evaluate(() => document.body.dataset.state);
  await page.goto(`${SITE}/?goat-drop=${slug}#${channel}.${key}`);
  await page.waitForFunction(() => document.body.dataset.state === 'open', null, { timeout: 8000 }).catch(() => {});
  ok('the link opens the void without asking for anything', (await state()) === 'open', await state());
  ok('the page shows no words at all', (await page.evaluate(() => document.body.innerText.trim())) === '');
  ok('with the key in hand the two sealed relics open', (await page.locator('.relic.sealed').count()) === 0);
  await page.click('#tome', { force: true });
  await page.waitForFunction(() => document.body.dataset.view === 'rite', null, { timeout: 8000 }).catch(() => {});
  ok('the grimoire opens on the place to paste', (await page.evaluate(() => document.body.dataset.view + ' ' + document.body.dataset.mode)) === 'rite list');
  ok('the send star starts disabled', await page.isDisabled('#send'));
  await page.evaluate(t => navigator.clipboard.writeText(t), sheet);
  await page.focus('#t'); await page.keyboard.press('Control+V');
  ok('pasting counts the rows', (await page.evaluate(() => document.body.dataset.rows)) === '4' && (await page.textContent('#count')) === '4', await page.textContent('#count'));
  await page.screenshot({ path: process.argv[3] + '/drop-page.png' });
  await page.click('#send');
  await page.waitForFunction(() => document.body.dataset.state === 'sent', null, { timeout: 8000 }).catch(() => {});
  ok('the page shows it sent and empties itself', (await state()) === 'sent' && (await page.evaluate(() => document.body.dataset.sent)) === '4' && (await page.inputValue('#t')) === '', await state());
  await page.screenshot({ path: process.argv[3] + '/drop-page-sent.png' });
  ok('no console or CSP errors', errors.length === 0, errors);
  const wire = requests.join('\n');
  ok('the key never left the browser', !wire.includes(key));
  ok('no name left the browser in the clear', !/Okafor|Priya|Pharmacy|N%C3%BA|Núñez/.test(wire));

  // --- a page with no key shows nothing
  const bare = await ctx.newPage(); await bare.goto(`${SITE}/?goat-drop=${slug}`);
  ok('without the key the page stays shut: only the passphrase line', (await bare.evaluate(() => document.body.dataset.state)) === 'locked' && (await bare.evaluate(() => getComputedStyle(document.getElementById('t')).pointerEvents)) === 'none' && (await bare.locator('.relic.sealed').count()) === 3);

  // --- what the site is holding
  const stored = execSync(`php -r 'define("WP_USE_THEMES",false); require "${process.argv[2]}/wordpress/wp-load.php"; echo json_encode(get_transient("goat_drop_q_${channel}"));'`).toString();
  ok('the site holds one drop, unreadable', JSON.parse(stored).length === 1 && !/Okafor|Priya/.test(stored));
  const db = execSync(`find ${process.argv[2]}/wordpress/wp-content/database -name .ht.sqlite`).toString().trim();
  const grepDb = (pattern) => execSync(`strings -n 6 "${db}" | grep -c -E "${pattern}" || true`).toString().trim();
  ok('the ciphertext is in the database (so the next check is looking in the right place)', grepDb(JSON.parse(stored)[0].ct.slice(0, 40)) !== '0');
  ok('neither a name nor the key is anywhere in the database', grepDb(`Okafor|Priya Shah|${key}`) === '0');

  // --- collecting
  [s, j] = await post(`/c/${channel}/take`, { take: 'not-the-secret' });
  ok('take with a wrong secret is refused', s === 403, [s, j]);
  [s, j] = await post(`/c/${b64(crypto.randomBytes(16))}/take`, { take });
  ok('take on an unknown channel is refused the same way', s === 403, [s, j]);
  [s, j] = await post(`/c/${channel}/take`, { take });
  ok('take with the secret returns the drop', s === 200 && j.drops.length === 1, [s, j]);
  const text = decrypt(key, channel, j.drops[0].iv, j.drops[0].ct);
  ok('and it decrypts to exactly what was pasted', text === sheet, text);
  console.log('VECTOR ' + JSON.stringify({ key, channel, iv: j.drops[0].iv, ct: j.drops[0].ct }));
  [s, j] = await post(`/c/${channel}/take`, { take });
  ok('a second take finds nothing: it was deleted', s === 200 && j.drops.length === 0, [s, j]);

  // --- limits
  [s, j] = await post(`/c/${b64(crypto.randomBytes(16))}`, { iv: b64(crypto.randomBytes(12)), ct: b64(crypto.randomBytes(40)) });
  ok('sending to an unpaired channel is refused', s === 404, [s, j]);
  [s, j] = await post(`/c/${channel}`, { iv: b64(crypto.randomBytes(12)), ct: 'A'.repeat(310000) });
  ok('an oversized drop is refused', s === 413, [s, j]);
  [s, j] = await post(`/c/${channel}`, { iv: 'short', ct: b64(crypto.randomBytes(40)) });
  ok('a malformed drop is refused', s === 400, [s, j]);
  for (let i = 0; i < 5; i++) await post(`/c/${channel}`, { iv: b64(crypto.randomBytes(12)), ct: b64(crypto.randomBytes(40)) });
  [s, j] = await post(`/c/${channel}`, { iv: b64(crypto.randomBytes(12)), ct: b64(crypto.randomBytes(40)) });
  ok('a sixth waiting drop is refused', s === 429 && j.error === 'queue_full', [s, j]);

  // --- expiry: age the queue past fifteen minutes
  execSync(`php -r 'define("WP_USE_THEMES",false); require "${process.argv[2]}/wordpress/wp-load.php"; $q=get_transient("goat_drop_q_${channel}"); foreach($q as &$d){$d["t"]-=1000;} set_transient("goat_drop_q_${channel}",$q,900);'`);
  [s, j] = await post(`/c/${channel}/take`, { take });
  ok('drops older than fifteen minutes are not handed over', s === 200 && j.drops.length === 0, [s, j]);

  // --- reset link from the phone
  const c2 = b64(crypto.randomBytes(16)), t2 = b64(crypto.randomBytes(32));
  [s, j] = await post('/register', { channel: c2, take_hash: crypto.createHash('sha256').update(t2).digest('hex'), old_channel: channel, old_take: 'nope' });
  ok('re-keying with a wrong secret is refused', s === 403, [s, j]);
  [s, j] = await post('/register', { channel: c2, take_hash: crypto.createHash('sha256').update(t2).digest('hex'), old_channel: channel, old_take: take });
  ok('the paired phone can re-key without a code', s === 200 && j.ok, [s, j]);
  [s, j] = await post(`/c/${channel}`, { iv: b64(crypto.randomBytes(12)), ct: b64(crypto.randomBytes(40)) });
  ok('and the old link is dead', s === 404, [s, j]);

  await browser.close();
  console.log(fails ? `\n${fails} FAILED` : '\nall passed');
  process.exit(fails ? 1 : 0);
})();
