// The room's life: not there, launched from the phone's side, changed, and gone.
//   node test/control-test.js http://127.0.0.1:8088 <pairing line from Settings > Speqi Freqi>
// Needs the plugin on a local WordPress with the room not live.
const { chromium } = require('playwright');
const SITE = process.argv[2], KEY = new URL(process.argv[3]).searchParams.get('k');
const control = async (body, key = KEY) => { const r = await fetch(SITE + '/api/echo/control', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ key, ...body }) }); let j = null; try { j = await r.json(); } catch {} return [r.status, j]; };
const code = async (u, o) => { const r = await fetch(SITE + u, o); await r.arrayBuffer(); return r.status; };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
let fails = 0; const ok = (name, cond, extra) => { console.log((cond ? '  ok   ' : '  FAIL ') + name + (cond ? '' : '  ' + JSON.stringify(extra))); if (!cond) fails++; };

(async () => {
  let [s, j] = await control({ do: 'vanish' });
  ok('the right key is answered', s === 200 && j.ok && j.live === false, [s, j]);
  ok('not launched: the page is the site\'s own "not found"', await code('/' + j.slug) === 404);
  ok('and so is the API, for reading and for posting', await code('/api/echo?s=x') === 404 && await code('/api/echo', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: '{"m":"hi"}' }) === 404);
  ok('a wrong key gets "not found" too, like any other address', (await control({ do: 'status' }, 'f'.repeat(48)))[0] === 404 && await code('/api/echo/control') === 404);

  [s, j] = await control({ do: 'launch', slug: 'Bad Address!' });
  ok('a bad address is refused and nothing is launched', j.live === false && /address/.test(j.problem), j);
  [s, j] = await control({ do: 'launch', slug: 'night', tag: 'platform 9 <b>', note: 'the last train has gone', ttl: 20, open: true, hours: 0 });
  ok('launch takes the details', j.live === true && j.slug === 'night' && j.tag === 'PLATFORM 9' && j.note === 'the last train has gone' && j.ttl === 20 && j.until === 0 && j.url === SITE + '/night', j);
  ok('the old address is not the room', await code('/04') === 404);

  const browser = await chromium.launch(); const page = await browser.newPage({ viewport: { width: 400, height: 800 } });
  await page.goto(SITE + '/night');
  await page.click('#yes');
  await page.click('#pick button:nth-child(3)');
  await page.click('#go');
  await page.waitForFunction(() => /slipped in as Raven/.test(document.body.textContent));
  ok('the page carries the name and the opening line', (await page.textContent('#tag')) === 'PLATFORM 9' && (await page.title()) === 'PLATFORM 9' && /the last train has gone/.test(await page.textContent('#feed')) && /after 20 min/.test(await page.textContent('#feed')));
  await page.fill('#m', 'hello'); await page.press('#m', 'Enter');
  await page.waitForSelector('.m');
  [s, j] = await control({ do: 'status' });
  ok('status counts who is here and what was said', j.here === 1 && j.said === 1, j);
  [s, j] = await control({ do: 'save', tag: 'renamed', open: false });
  ok('details can change while live', j.live && j.tag === 'RENAMED' && j.open === false, j);
  await page.waitForFunction(() => document.getElementById('tag').textContent === 'RENAMED' && document.getElementById('m').disabled, null, { timeout: 8000 });
  ok('and the open page follows', true);

  [s, j] = await control({ do: 'vanish' });
  ok('vanish', j.live === false && j.here === 0 && j.said === 0, j);
  ok('the page and the API are "not found" at once', await code('/night') === 404 && await code('/api/echo?s=x') === 404);
  await page.waitForFunction(() => document.body.textContent === '' && document.title === '', null, { timeout: 8000 });
  ok('a page that was open goes blank and forgets its session', (await page.evaluate(() => localStorage.getItem('echo'))) === null);
  await sleep(6000);
  ok('and stays blank', (await page.evaluate(() => document.body.children.length)) === 0);
  await browser.close();

  [s, j] = await control({ do: 'launch', slug: '04', tag: 'SPEQI FREQI', note: '', ttl: 45, open: true, hours: 0.0006 });
  ok('launch with a timer', j.live && j.until > j.now, j);
  const said = await fetch(SITE + '/api/echo', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ s: 'a'.repeat(32), m: 'still here' }) }); await said.arrayBuffer();
  await sleep(3200);
  ok('when the time is up it is gone by itself', said.status === 200 && await code('/04') === 404);
  [s, j] = await control({ do: 'launch', hours: 0 });
  const back = await (await fetch(SITE + '/api/echo?s=' + 'a'.repeat(32))).json();
  ok('a new launch starts empty', j.live && back.messages.length === 0, back);
  await control({ do: 'vanish' });
  console.log(fails ? `\n${fails} FAILED` : '\nall passed'); process.exit(fails ? 1 : 0);
})();
