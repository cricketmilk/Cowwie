// Two phones in the same room, in a real browser.
//   node test/browser-test.js http://127.0.0.1:8088/04 <dir for screenshots>
// Works against the plugin on a local WordPress or against pocket/server.js; a fresh room is assumed.
const { chromium, devices } = require('playwright');
const URL_ = process.argv[2] || 'http://127.0.0.1:8040/', OUT = process.argv[3] || '.';
let fails = 0; const ok = (name, cond, extra) => { console.log((cond ? '  ok   ' : '  FAIL ') + name + (cond ? '' : '  ' + JSON.stringify(extra))); if (!cond) fails++; };

(async () => {
  const browser = await chromium.launch();
  const errors = [], outside = []; let first = true;
  const phone = async () => {
    const ctx = await browser.newContext({ ...devices['Pixel 7'] });
    const page = await ctx.newPage();
    page.on('console', (m) => { // Expected: the slow-down reply, and the quick door saying "not found" on a site where it cannot be used.
    if (m.type() === 'error' && !/status of 429/.test(m.text()) && !/api\.php/.test(m.location().url)) errors.push(m.text()); });
    page.on('pageerror', (e) => errors.push(String(e)));
    page.on('request', (r) => { if (new URL(r.url()).origin !== new URL(URL_).origin) outside.push(r.url()); });
    await page.goto(URL_);
    // The door: choose a creature (the moth, then the owl), read what it says, come in.
    const pick = first ? 7 : 10;
    if (await page.isVisible('#pick')) errors.push('the creatures were shown before the question was answered');
    await page.click('#yes');
    await page.click(`#pick button:nth-child(${pick + 1})`);
    if (!/^The (moth|owl)\. /.test(await page.textContent('#read')) || !/COME IN AS THE (MOTH|OWL)/.test(await page.textContent('#go'))) errors.push('the door did not answer the choice');
    if (first) { first = false; await page.screenshot({ path: OUT + '/door.png' }); }
    await page.click('#go');
    await page.waitForFunction(() => /slipped in as [A-Z][a-z]+ \d\d/.test(document.getElementById('feed').textContent));
    return page;
  };
  const a = await phone();
  ok('alone, the page says so', /^1 here/.test(await a.textContent('#here')) && /just you/.test(await a.textContent('#st')), await a.textContent('#st'));
  const b = await phone();
  const nameA = (await a.textContent('#feed')).match(/slipped in as ([A-Z][a-z]+ \d\d)/)[1];
  const nameB = (await b.textContent('#feed')).match(/slipped in as ([A-Z][a-z]+ \d\d)/)[1];
  ok('each is the creature they chose, and the room says so in that creature\'s way', /^Moth \d\d$/.test(nameA) && /^Owl \d\d$/.test(nameB) && (await a.textContent('#feed')).includes(nameA + ' fluttered in, drawn to the light.'), [nameA, nameB]);
  await a.waitForFunction((n) => document.getElementById('feed').textContent.includes(n + ' arrived, and is listening.'), nameB, { timeout: 8000 });
  ok('the one already inside is told who arrived, in that creature\'s way', true);

  await a.fill('#m', 'is anyone else <b>seeing</b> this');
  ok('the counter counts down', (await a.textContent('#n')) === String(200 - 'is anyone else <b>seeing</b> this'.length));
  await a.press('#m', 'Enter');
  await b.waitForFunction(() => /is anyone else seeing this/.test(document.getElementById('feed').textContent), null, { timeout: 8000 });
  ok('a message crosses to the other phone under the sender\'s name and face', (await b.textContent('.m')).includes(nameA) && (await b.locator('.m .av').count()) === 1);
  ok('markup arrives as text, never as elements', (await b.locator('#feed b').count()) === (await b.locator('.m').count()));
  ok('the sender sees their own line marked', (await a.locator('.m.mine').count()) === 1 && (await b.locator('.m.mine').count()) === 0);
  ok('the box is cleared after sending', (await a.inputValue('#m')) === '');
  await a.waitForFunction(() => /^2 here/.test(document.getElementById('here').textContent), null, { timeout: 8000 });
  ok('both are counted', true);

  await b.fill('#m', 'yes. who is this');
  await b.press('#m', 'Enter');
  await a.waitForFunction(() => /who is this/.test(document.getElementById('feed').textContent), null, { timeout: 8000 });
  await b.fill('#m', 'too fast');
  await b.press('#m', 'Enter');
  await b.waitForFunction(() => /slow down/.test(document.getElementById('st').textContent), null, { timeout: 4000 });
  ok('sending again at once is told to wait, and the words are kept', (await b.inputValue('#m')) === 'too fast');

  await b.reload();
  await b.waitForFunction(() => /slipped in as [A-Z][a-z]+ \d\d/.test(document.getElementById('feed').textContent));
  ok('someone who already came in is not shown the door again', !(await b.isVisible('#door')));
  ok('a reload keeps the same handle', (await b.textContent('#feed')).includes('slipped in as ' + nameB));
  ok('and shows what was said before', /is anyone else seeing this/.test(await b.textContent('#feed')));

  // Someone who answers "no" at the door: a goodnight, then an empty page, and the room never counted them.
  const c = await (await browser.newContext(devices['Pixel 7'])).newPage();
  await c.goto(URL_);
  await c.click('#no');
  ok('"no" is answered with a goodnight', /goodnight/.test(await c.textContent('#qq')));
  await c.waitForFunction(() => document.body.textContent === '', null, { timeout: 6000 });
  ok('and then the page empties itself', true);
  await a.waitForTimeout(3000);
  ok('they were never counted as here', /^2 here/.test(await a.textContent('#here')), await a.textContent('#here'));

  await a.screenshot({ path: OUT + '/room.png' });
  ok('no console errors (the strict policy blocks nothing the page needs)', errors.length === 0, errors);
  ok('nothing was loaded from anywhere else', outside.length === 0, outside);
  await browser.close();
  console.log(fails ? `\n${fails} FAILED` : '\nall passed');
  process.exit(fails ? 1 : 0);
})();
