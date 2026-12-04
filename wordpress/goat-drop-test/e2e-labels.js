// The label maker, in Chromium, against the local site.
//
// Pastes rows the way Excel hands them over, downloads the Word file, and
// checks the two promises the page makes: the sheet geometry is exact, and
// nothing that was pasted leaves the browser.
//
// usage: node e2e-labels.js <door> <dir for output>   (site at http://127.0.0.1:8088)
const { chromium } = require('playwright');
const fs = require('fs');

const SITE = 'http://127.0.0.1:8088';
const [door, out] = process.argv.slice(2);
let fails = 0; const ok = (name, cond, extra) => { console.log((cond ? '  ok   ' : '  FAIL ') + name + (cond ? '' : '  ' + JSON.stringify(extra))); if (!cond) fails++; };

// Made-up people. The third SSN lost its leading zero, as a number does in Excel.
const full = ['EMPLOYEE #\tLAST\tFIRST\tSSN\tHIRE DATE',
  '10482\tALVAREZ\tROSA\t900-11-2233\t12/7/2026', '10483\tCHEN\tWEI\t900112244\t12/7/2026', '10484\tOKAFOR\tDANA\t12345678\t46363',
  '10485\tVANDERBILT-MONTGOMERY\tALEXANDRIA CATHERINE\t900-11-2266\t12/14/2026', '10486\tLEE\tSAM\t900-11-2277\t12/14/2026',
  '10487\tORTEGA\tLUIS\t900-11-2288\t12/14/2026', '10488\tNGUYEN\tAN\t900-11-2299\t12/21/2026', '10489\tSMITH\tJO\t900-11-2300\t12/21/2026',
  'this line is not a row'].join('\n');
const bare = '10482\tALVAREZ\tROSA\t12/7/2026\n10483\tCHEN\tWEI\t12/7/2026';

(async () => {
  const browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: { width: 1180, height: 760 }, acceptDownloads: true, permissions: ['clipboard-read', 'clipboard-write'] });
  const page = await ctx.newPage();
  const errors = []; page.on('pageerror', e => errors.push(String(e)));
  // Chromium announces a request before its policy check refuses it, so what counts is what got an answer.
  const wire = []; page.on('response', r => wire.push(r.request().method() + ' ' + r.url()));

  let res = await fetch(`${SITE}/?d=${door}x&labels`);
  ok('a wrong door gets the ordinary site, not the label maker', !(await res.text()).includes('id="make"'));
  res = await fetch(`${SITE}/?d=${door}&labels`);
  const csp = res.headers.get('content-security-policy') || '';
  ok('the page is served forbidden to connect anywhere', /connect-src 'none'/.test(csp) && /default-src 'none'/.test(csp) && /form-action 'none'/.test(csp), csp);
  ok('and never cached', /no-store/.test(res.headers.get('cache-control') || ''));

  await page.goto(`${SITE}/?d=${door}`);
  await page.click('#labels');
  await page.waitForSelector('#make');
  ok('the portal leads to it', page.url().endsWith('&labels'));
  wire.length = 0;

  await page.evaluate(t => navigator.clipboard.writeText(t), full);
  await page.focus('#t'); await page.keyboard.press('Control+V');
  ok('eight people read, the header skipped, the stray line counted out', (await page.textContent('#count')) === '8' && (await page.textContent('#bad')) === '(1 ?)');
  ok('two sheets of seven in the preview', (await page.locator('.sheet').count()) === 2 && (await page.locator('.label').count()) === 14);
  const first = await page.locator('.label').first().innerText();
  ok('a label reads name, number, SSN, date', first.replace(/\s+/g, ' ').trim() === 'ALVAREZ, ROSA 10482 900-11-2233 12/7/2026', first);
  const third = await page.locator('.label').nth(2).innerText();
  ok('a bare-number SSN gets its zero and dashes back; a serial date becomes a date', /012-34-5678/.test(third) && /12\/7\/2026/.test(third), third);
  await page.screenshot({ path: out + '/labels-page.png' });

  let [dl] = await Promise.all([page.waitForEvent('download'), page.click('#make')]);
  await dl.saveAs(out + '/labels-full.docx');
  ok('the Word file downloads', dl.suggestedFilename() === 'labels.docx' && fs.statSync(out + '/labels-full.docx').size > 1500);

  // The page tries to phone home on purpose; the browser must refuse every route.
  const leaks = await page.evaluate(async () => {
    const tries = [];
    try { await fetch(location.href, { method: 'POST', body: 'x' }); tries.push('fetch'); } catch (e) {}
    try { await fetch('https://example.com/'); tries.push('fetch-out'); } catch (e) {}
    try { if (navigator.sendBeacon(location.href, 'x')) tries.push('beacon?'); } catch (e) {}
    await new Promise(r => { const i = new Image(); i.onload = () => { tries.push('img'); r(); }; i.onerror = r; i.src = '/?leak=1'; });
    return tries;
  });
  await page.waitForTimeout(400);
  const got = wire.filter(w => !w.startsWith('GET blob:'));
  ok('fetch, beacon and image requests are all refused by the browser', leaks.filter(x => x !== 'beacon?').length === 0 && got.length === 0, [leaks, got]);
  ok('no request of any kind left the page after it loaded', got.length === 0, got);

  await page.fill('#t', bare);
  ok('four columns: the SSN is left open', (await page.locator('.label .empty').count()) === 2 && (await page.textContent('#count')) === '2');
  await page.fill('#dy', '0.05'); await page.fill('#dx', '-0.03'); await page.check('#lines');
  [dl] = await Promise.all([page.waitForEvent('download'), page.click('#make')]);
  await dl.saveAs(out + '/labels-bare.docx');
  const stored = await page.evaluate(() => JSON.stringify(Object.assign({}, localStorage)));
  ok('only the two nudges are remembered, never a row', !/ALVAREZ|10482|900/.test(stored) && /"dy\\":0.05/.test(stored), stored);
  await page.reload();
  ok('a reload brings back the nudge and none of the paste', (await page.inputValue('#dy')) === '0.05' && (await page.inputValue('#t')) === '');
  await page.evaluate(() => localStorage.clear());

  ok('no page errors', errors.length === 0, errors);
  await browser.close();
  console.log(fails ? `\n${fails} FAILED` : '\nall passed');
  process.exit(fails ? 1 : 0);
})();
