// "Fill in names", in Chromium, against the local site.
//
// Drops in a cases workbook the app really wrote (CasesTest writes one to
// CASES_OUT), pastes a key, downloads the result, and checks that the
// placeholders became names, that nothing else in the workbook changed, and
// that neither the key nor a name left the browser.
//
// usage: node e2e-names.js <door> <cases.xlsx from the app> <dir for output>   (site at http://127.0.0.1:8088)
const { chromium } = require('playwright');
const fs = require('fs');
const zlib = require('zlib');

const SITE = 'http://127.0.0.1:8088';
const [door, workbook, out] = process.argv.slice(2);
let fails = 0; const ok = (name, cond, extra) => { console.log((cond ? '  ok   ' : '  FAIL ') + name + (cond ? '' : '  ' + JSON.stringify(extra))); if (!cond) fails++; };

function unzip(buf) {
  const files = {}; let end = buf.length - 22; while (buf.readUInt32LE(end) !== 0x06054b50) end--;
  let at = buf.readUInt32LE(end + 16);
  for (let n = buf.readUInt16LE(end + 10); n > 0; n--) {
    const method = buf.readUInt16LE(at + 10), size = buf.readUInt32LE(at + 20), nl = buf.readUInt16LE(at + 28), local = buf.readUInt32LE(at + 42);
    const name = buf.subarray(at + 46, at + 46 + nl).toString();
    const start = local + 30 + buf.readUInt16LE(local + 26) + buf.readUInt16LE(local + 28);
    const data = buf.subarray(start, start + size);
    files[name] = (method === 8 ? zlib.inflateRawSync(data) : data).toString();
    at += 46 + nl + buf.readUInt16LE(at + 30) + buf.readUInt16LE(at + 32);
  }
  return files;
}

// Made-up people. The workbook holds Maple Lantern, Falcon and River Stone; Falcon is left out of the key.
const key = 'Placeholder\tName\nmaple  lantern\tOkafor, Dana\nRiver Stone\tShah & Sons, Priya\nNobody Here\tLee, Sam';

(async () => {
  const browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: { width: 1180, height: 760 }, acceptDownloads: true });
  const page = await ctx.newPage();
  const errors = []; page.on('pageerror', e => errors.push(String(e)));
  const wire = []; page.on('response', r => wire.push(r.request().method() + ' ' + r.url()));

  let res = await fetch(`${SITE}/?d=${door}x&names`);
  ok('a wrong door gets the ordinary site, not the page', !(await res.text()).includes('id="make"'));
  res = await fetch(`${SITE}/?d=${door}&names`);
  const csp = res.headers.get('content-security-policy') || '';
  ok('the page is served forbidden to connect anywhere', /connect-src 'none'/.test(csp) && /default-src 'none'/.test(csp) && /form-action 'none'/.test(csp), csp);
  ok('and never cached', /no-store/.test(res.headers.get('cache-control') || ''));

  await page.goto(`${SITE}/?d=${door}`);
  await page.click('#key', { force: true });
  await page.waitForSelector('#make');
  ok('the key relic leads here', /[?&]names\b/.test(page.url()));
  const ready = () => page.evaluate(() => document.body.dataset.ready);
  ok('nothing to do until there is a workbook and a key', (await ready()) === '0');

  await page.setInputFiles('#file', __filename);
  await page.waitForFunction(() => /not an Excel/.test(document.getElementById('fname').textContent));
  ok('a file that is not a workbook is turned away', (await ready()) === '0');

  await page.setInputFiles('#file', workbook);
  await page.waitForFunction(() => document.getElementById('drop').classList.contains('has'));
  await page.fill('#t', key);
  ok('a workbook and a key make it ready', (await ready()) === '1');
  await page.screenshot({ path: out + '/names.png' });

  wire.length = 0;
  const [dl] = await Promise.all([page.waitForEvent('download'), page.click('#make')]);
  const path = out + '/' + dl.suggestedFilename(); await dl.saveAs(path);
  ok('the download is named after the workbook', dl.suggestedFilename() === 'cases (names).xlsx', dl.suggestedFilename());

  const before = unzip(fs.readFileSync(workbook)), after = unzip(fs.readFileSync(path));
  const loss = after['xl/worksheets/sheet1.xml'], loa = after['xl/worksheets/sheet2.xml'];
  ok('the placeholders became names, on both tabs', loss.includes('>Okafor, Dana<') && !/Maple Lantern/i.test(loss) && loa.includes('>Shah &amp; Sons, Priya<') && !/River Stone/i.test(loa));
  ok('someone not in the key stays under the placeholder', loss.includes('>Falcon<'));
  const said = await page.textContent('#said');
  ok('and the page says who is left', /2 people named/.test(said) && /Falcon/.test(said) && !/Nobody Here/.test(said), said);
  ok('the same files, in the same order', JSON.stringify(Object.keys(before)) === JSON.stringify(Object.keys(after)));
  ok('nothing but the names changed', Object.keys(before).every(n => before[n].toLowerCase() === after[n].split('Okafor, Dana').join('Maple Lantern').split('Shah &amp; Sons, Priya').join('River Stone').toLowerCase()));
  ok('a placeholder typed in lower case in a note is named too', loa.includes('>Shah &amp; Sons, Priya FMLA starts'));
  ok('no request was made to make it', wire.length === 0, wire);

  // The page tries to phone home on purpose; the browser must refuse every route.
  const leaks = await page.evaluate(async () => {
    const tries = [];
    try { await fetch(location.href, { method: 'POST', body: 'x' }); tries.push('fetch'); } catch (e) {}
    try { await fetch('https://example.com/'); tries.push('fetch-out'); } catch (e) {}
    await new Promise(r => { const i = new Image(); i.onload = () => { tries.push('img'); r(); }; i.onerror = r; i.src = location.origin + '/wp-includes/images/w-logo-blue.png?' + encodeURIComponent(document.getElementById('t').value); });
    return tries;
  });
  ok('fetch and image requests are refused by the browser', leaks.length === 0 && wire.length === 0, [leaks, wire]);
  ok('nothing is kept in the browser', await page.evaluate(() => Object.keys(localStorage).every(k => !/Okafor|Lantern/i.test(localStorage.getItem(k))) && sessionStorage.length === 0));

  await page.fill('#t', 'Nobody Here\tLee, Sam');
  await page.click('#make');
  ok('a key that matches nobody makes no file and says so', /None of the placeholders/.test(await page.textContent('#said')));
  ok('no page errors', errors.length === 0, errors);

  await browser.close();
  console.log(fails ? `\n${fails} FAILED` : '\nall passed');
  process.exit(fails ? 1 : 0);
})();
