// The newsletter maker, end to end, in Chromium against the local site.
//
// Two made-up flyers are produced here (a picture and a PDF), dropped on the
// page, and turned into an issue: the PDF's words are read off as a first
// draft, the picture's are typed. The issue is copied for Outlook, saved,
// reopened and laid out for print, and the page is checked to have reached
// nothing but itself and the PDF reader that comes with the plugin.
//
// usage: node e2e-news.js <door> <dir for screenshots>   (site at http://127.0.0.1:8088)
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');

const SITE = 'http://127.0.0.1:8088';
const [door, shots] = process.argv.slice(2);
fs.mkdirSync(shots, { recursive: true });
let fails = 0; const ok = (name, cond, extra) => { console.log((cond ? '  ok   ' : '  FAIL ') + name + (cond ? '' : '  ' + JSON.stringify(extra))); if (!cond) fails++; };

const flyer = (head, lines, colour) => `<!doctype html><html><body style="margin:0;font-family:Arial,sans-serif;background:${colour};color:#fff;width:612px;height:792px">
<div style="padding:60px 50px"><div style="font-size:58px;font-weight:bold;line-height:1.05">${head}</div>
${lines.map(l => `<div style="font-size:22px;margin-top:22px">${l}</div>`).join('')}</div></body></html>`;

(async () => {
  const browser = await chromium.launch();
  // ---- the flyers
  const maker = await browser.newPage({ viewport: { width: 612, height: 792 } });
  await maker.setContent(flyer('Flu Shot Clinic', ['Tuesday, December 15, 7 am to 3 pm', 'Location: Main Lobby', 'Free for all staff. Bring your badge and wear short sleeves.', 'Questions? Call Employee Health at ext. 4410', 'https://example.org/flu'], '#0f766e'));
  const pdf = await maker.pdf({ width: '612px', height: '792px', printBackground: true });
  await maker.setContent(flyer('Holiday Potluck', ['Friday, December 18 at noon', 'Cafeteria', 'Sign up for a dish at the nurses station.'], '#7a1f2b'));
  const png = await maker.screenshot();
  await maker.close();

  // ---- how the page is served
  let res = await fetch(`${SITE}/?d=${door}&news`);
  await res.arrayBuffer();
  const csp = res.headers.get('content-security-policy') || '';
  ok('the page is forbidden to connect to anything', /default-src 'none'/.test(csp) && /connect-src 'none'/.test(csp) && !/https?:/.test(csp), csp);
  ok('it may show pictures made on this computer only', /img-src blob: data:;/.test(csp), csp);
  res = await fetch(`${SITE}/?d=${door}&j=pdf`);
  ok('the PDF reader is sent through the door', res.status === 200 && /javascript/.test(res.headers.get('content-type') || '') && (await res.text()).length > 200000);
  res = await fetch(`${SITE}/?d=${door}&j=../goat-drop`);
  ok('and nothing else is', res.status === 404, res.status);
  await res.arrayBuffer();
  res = await fetch(`${SITE}/?d=wrong1&j=pdf`);
  ok('not without the door', !/javascript/.test(res.headers.get('content-type') || ''));
  await res.arrayBuffer();
  res = await fetch(`${SITE}/?d=${door}`);
  ok('the hub has a way in', /id="news"/.test(await res.text()));

  const ctx = await browser.newContext({ viewport: { width: 1400, height: 900 }, acceptDownloads: true, permissions: ['clipboard-read', 'clipboard-write'] });
  const page = await ctx.newPage();
  const errors = []; page.on('pageerror', e => errors.push(String(e))); page.on('console', m => { if (m.type() === 'error') errors.push(m.text()); });
  const wire = []; page.on('request', q => { if (!/^(data|blob):/.test(q.url())) wire.push(q.method() + ' ' + q.url()); });
  page.on('dialog', d => d.accept());
  await page.goto(`${SITE}/?d=${door}&news`);
  ok('it shows its version', /newsletter · \d+\.\d+\.\d+/.test(await page.locator('#ver').innerText()));
  ok('nothing can be copied or printed before there is anything', await page.locator('#copy').isDisabled() && await page.locator('#print').isDisabled());

  // ---- flyers in
  await page.locator('#pick').setInputFiles([{ name: 'flu clinic.pdf', mimeType: 'application/pdf', buffer: pdf }, { name: 'potluck.png', mimeType: 'image/png', buffer: png }, { name: 'notes.txt', mimeType: 'text/plain', buffer: Buffer.from('hello') }]);
  await page.waitForFunction(() => document.body.dataset.items === '2' && /added/.test(document.getElementById('said').textContent), null, { timeout: 30000 });
  ok('two flyers become two items, and the text file is named as not one', /2 flyers added/.test(await page.locator('#said').innerText()) && /notes\.txt is not a picture or a PDF/.test(await page.locator('#said').innerText()), await page.locator('#said').innerText());
  const card = (n) => page.locator('#items .card').nth(n);
  const input = (n, label) => card(n).locator('label', { hasText: label }).locator('input,textarea');
  ok('the PDF\'s largest words are its headline', (await input(0, 'Headline').inputValue()) === 'Flu Shot Clinic', await input(0, 'Headline').inputValue());
  ok('its date line is when', /December 15/.test(await input(0, 'When').inputValue()), await input(0, 'When').inputValue());
  ok('its place is where, without the label', (await input(0, 'Where').inputValue()) === 'Main Lobby', await input(0, 'Where').inputValue());
  ok('its contact line is who to contact', /Employee Health/.test(await input(0, 'Who to contact').inputValue()), await input(0, 'Who to contact').inputValue());
  ok('its link is the link', (await input(0, 'Link').inputValue()) === 'https://example.org/flu', await input(0, 'Link').inputValue());
  ok('the rest is the body', /Bring your badge/.test(await input(0, 'What people need').inputValue()), await input(0, 'What people need').inputValue());
  ok('a picture is left for typing', (await input(1, 'Headline').inputValue()) === '');
  ok('both flyers are shown beside their fields', await page.locator('#items .pic img').count() === 2 && await page.evaluate(() => Array.from(document.querySelectorAll('#items .pic img')).every(i => i.naturalWidth > 300)));
  await card(1).locator('.pic img').click();
  ok('a flyer opens large to read from', await page.locator('#zoom').isVisible());
  await page.keyboard.press('Escape');

  // ---- typed in
  await input(1, 'Headline').fill('Holiday <b>Potluck</b>');
  await input(1, 'When').fill('Fri, Dec 18, noon');
  await input(1, 'Where').fill('Cafeteria');
  await input(1, 'What people need').fill('Sign up for a dish at the nurses station.\nBring a serving spoon.');
  await input(1, 'Link').fill('javascript:alert(1)');
  await page.locator('#m-title').fill('The Weekly Rounds');
  await page.locator('#m-sub').fill('December 2026');
  await page.locator('#m-org').fill('Human Resources');
  await page.locator('#m-intro').fill('Two things for your calendar this month.');
  const paper = page.locator('#paper');
  ok('the preview carries the masthead and both items', /The Weekly Rounds/.test(await paper.innerText()) && /Flu Shot Clinic/.test(await paper.innerText()) && /Holiday <b>Potluck<\/b>/.test(await paper.innerText()));
  ok('what is typed is shown as typed, never run as markup', await paper.locator('b').count() === 0);
  ok('dates are gathered at a glance', /DATES AT A GLANCE/.test(await paper.innerText()));
  ok('the preview is styled', await page.evaluate(() => getComputedStyle(document.querySelector('#paper td')).backgroundColor) === 'rgb(31, 58, 95)');
  ok('a link that is not a web address is left out', !/javascript:/.test(await paper.innerHTML()) && /href="https:\/\/example\.org\/flu"/.test(await paper.innerHTML()));
  await page.locator('#swatches button').nth(1).click();
  ok('the colour can be changed', await page.evaluate(() => getComputedStyle(document.querySelector('#paper td')).backgroundColor) === 'rgb(15, 118, 110)');
  await card(0).locator('button', { hasText: '↓' }).click();
  ok('items can be reordered', (await paper.innerText()).indexOf('Potluck') < (await paper.innerText()).indexOf('Flu Shot Clinic'));
  await page.screenshot({ path: `${shots}/newsletter.png` });

  // ---- copied for Outlook
  const clip = async () => page.evaluate(async () => { const items = await navigator.clipboard.read(); const o = {}; for (const t of items[0].types) o[t] = await (await items[0].getType(t)).text(); return o; });
  await page.locator('#copy').click();
  let c = await clip();
  ok('Copy puts a formatted table on the clipboard', /<table/.test(c['text/html'] || '') && /The Weekly Rounds/.test(c['text/html']) && /Holiday &lt;b&gt;Potluck/.test(c['text/html']), (c['text/html'] || '').slice(0, 200));
  ok('with the flyer pictures inside it', (c['text/html'].match(/src="data:image\/jpeg;base64,/g) || []).length === 2);
  ok('and plain text for anywhere plain', /EVENT: Flu Shot Clinic/.test(c['text/plain']) && /When: Fri, Dec 18, noon/.test(c['text/plain']), c['text/plain']);
  await page.locator('#m-pics').uncheck();
  await page.locator('#copy').click();
  c = await clip();
  ok('pictures can be left out of the email', !/data:image/.test(c['text/html']) && /Flu Shot Clinic/.test(c['text/html']));
  await page.locator('#m-pics').check();

  // ---- saved, reopened
  const [dl] = await Promise.all([page.waitForEvent('download'), page.locator('#save').click()]);
  ok('the issue saves as one file, named for it', dl.suggestedFilename() === 'Newsletter - The Weekly Rounds - December 2026.json', dl.suggestedFilename());
  const saved = path.join(shots, 'issue.json'); await dl.saveAs(saved);
  await page.reload();
  ok('a fresh page remembers nothing', await page.evaluate(() => document.body.dataset.items) === '0' && (await page.locator('#m-title').inputValue()) === '');
  await page.locator('#pick').setInputFiles(saved);
  await page.waitForFunction(() => document.body.dataset.items === '2');
  ok('the saved issue opens as it was', (await page.locator('#m-title').inputValue()) === 'The Weekly Rounds' && (await input(0, 'Headline').inputValue()) === 'Holiday <b>Potluck</b>' && (await input(1, 'Headline').inputValue()) === 'Flu Shot Clinic' && await page.locator('#items .pic img').count() === 2);
  ok('with its colour', await page.evaluate(() => getComputedStyle(document.querySelector('#paper td')).backgroundColor) === 'rgb(15, 118, 110)');
  await page.locator('#pick').setInputFiles({ name: 'bad.json', mimeType: 'application/json', buffer: Buffer.from('{"app":"other"}') });
  await page.waitForFunction(() => /not a saved issue/.test(document.getElementById('said').textContent));
  ok('a file that is not an issue is refused', await page.evaluate(() => document.body.dataset.items) === '2');

  // ---- print
  await page.emulateMedia({ media: 'print' });
  ok('on paper there is only the newsletter', !(await page.locator('#edit').isVisible()) && !(await page.locator('#top').isVisible()) && await paper.isVisible());
  await page.pdf({ path: `${shots}/newsletter.pdf`, format: 'Letter', printBackground: true });
  await page.emulateMedia({ media: 'screen' });
  await card(1).locator('button', { hasText: 'Remove' }).click();
  await card(1).locator('button', { hasText: 'Click again' }).click();
  ok('an item is removed on the second click', await page.evaluate(() => document.body.dataset.items) === '1');

  ok('the page fetched itself and the PDF reader, and nothing else', wire.every(w => w.startsWith('GET ' + SITE + '/?d=' + door)) && wire.filter(w => !/&j=pdf(worker)?$/.test(w) && !/&news$/.test(w)).length === 0, wire);
  ok('no page errors', errors.length === 0, errors.slice(0, 4));
  await browser.close();
  console.log(fails === 0 ? '\nall passed' : `\n${fails} failed`);
  process.exit(fails === 0 ? 0 : 1);
})().catch(e => { console.error(e); process.exit(1); });
