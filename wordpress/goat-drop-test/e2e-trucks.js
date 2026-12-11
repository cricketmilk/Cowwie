// The food truck directory, in Chromium, against the local site.
//
// Adds made-up food trucks with a logo and a menu (a picture and a PDF), enters poll results
// by hand and by pasting responses, saves the workbook, opens it again (as this page wrote it,
// and after another program has edited and re-saved it), and checks that nothing left the browser.
//
// usage: node e2e-trucks.js <door> <dir for output>   (site at http://127.0.0.1:8088)
const { chromium } = require('playwright');
const fs = require('fs');
const zlib = require('zlib');
const { execFileSync } = require('child_process');
const SITE = 'http://127.0.0.1:8088';
const [door, out] = process.argv.slice(2);
let fails = 0; const ok = (name, cond, extra) => { console.log((cond ? '  ok   ' : '  FAIL ') + name + (cond ? '' : '  ' + JSON.stringify(extra))); if (!cond) fails++; };
function unzip(buf) {
  const files = {}; let end = buf.length - 22; while (buf.readUInt32LE(end) !== 0x06054b50) end--;
  let at = buf.readUInt32LE(end + 16);
  for (let n = buf.readUInt16LE(end + 10); n > 0; n--) {
    const method = buf.readUInt16LE(at + 10), size = buf.readUInt32LE(at + 20), nl = buf.readUInt16LE(at + 28), local = buf.readUInt32LE(at + 42);
    const name = buf.subarray(at + 46, at + 46 + nl).toString(), start = local + 30 + buf.readUInt16LE(local + 26) + buf.readUInt16LE(local + 28), data = buf.subarray(start, start + size);
    files[name] = method === 8 ? zlib.inflateRawSync(data) : data;
    at += 46 + nl + buf.readUInt16LE(at + 30) + buf.readUInt16LE(at + 32);
  }
  return files;
}

(async () => {
  const browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: { width: 1320, height: 900 }, acceptDownloads: true });
  await ctx.grantPermissions(['clipboard-read', 'clipboard-write'], { origin: SITE });
  const page = await ctx.newPage();
  const errors = []; page.on('pageerror', e => errors.push(String(e)));
  page.on('dialog', d => d.accept());
  const res = await page.request.get(`${SITE}/?d=${door}&trucks`);
  const csp = res.headers()['content-security-policy'] || '';
  ok('the page is forbidden to connect to anything', /connect-src 'none'/.test(csp) && /default-src 'none'/.test(csp), csp);
  const wire = []; page.on('request', r => { if (!/[?&]j=pdf(worker)?$/.test(r.url()) && !/^(data|blob):/.test(r.url())) wire.push(r.method() + ' ' + r.url()); });
  await page.goto(`${SITE}/?d=${door}&trucks`); wire.length = 0;
  ok('the page says which version it is', /^trucks · \d+\.\d+\.\d+$/.test(await page.textContent('#ver')));

  // made-up pictures: a logo drawn here, a menu as a PDF
  const logo = Buffer.from((await page.evaluate(() => { const c = document.createElement('canvas'); c.width = 400; c.height = 300; const g = c.getContext('2d'); g.fillStyle = '#c0392b'; g.fillRect(0, 0, 400, 300); g.fillStyle = '#fff'; g.font = 'bold 90px sans-serif'; g.fillText('TACO', 60, 180); return c.toDataURL('image/png'); })).split(',')[1], 'base64');
  fs.writeFileSync(out + '/menu.txt', 'TACO LOCO MENU\n\nStreet tacos  $4\nBurrito  $9\nElote  $5\n'); let menuPdf = null;
  try { execFileSync('soffice', ['--headless', '--convert-to', 'pdf', '--outdir', out, out + '/menu.txt'], { stdio: 'ignore' }); menuPdf = out + '/menu.pdf'; } catch (e) { console.log('  skip  (no soffice to make a PDF menu)'); }

  await page.click('#add');
  await page.fill('#e-name', 'Taco Loco'); await page.fill('#e-food', 'Tacos'); await page.fill('#e-contact', 'Rosa Diaz'); await page.fill('#e-phone', '318-555-0142'); await page.fill('#e-email', 'rosa@tacoloco.example');
  await page.fill('#e-web', 'tacoloco.example'); await page.fill('#e-next', '2027-01-15'); await page.fill('#e-from', '11:00'); await page.fill('#e-until', '13:30'); await page.fill('#e-where', 'Front parking lot'); await page.fill('#e-notes', 'Needs a 30 amp hookup. Thursdays best.');
  await page.setInputFiles('#p-logo input', { name: 'logo.png', mimeType: 'image/png', buffer: logo });
  await page.waitForFunction(() => !document.querySelector('#p-logo img').hidden);
  if (menuPdf) { await page.setInputFiles('#p-menu input', menuPdf); await page.waitForFunction(() => !document.querySelector('#p-menu img').hidden); await page.fill('#e-menudate', '2026-12-01'); }
  await page.click('#e-ok');
  await page.click('#add'); await page.fill('#e-name', 'Smokin Joes BBQ'); await page.fill('#e-phone', '318-555-0177'); await page.click('#e-ok');
  const cards = () => page.$$eval('.card', l => l.map(c => c.textContent));
  let c = await cards();
  ok('two food trucks show as cards, A to Z, with their details', c.length === 2 && /^SSmokin Joes BBQ/.test(c[0]) && /Taco LocoTacos/.test(c[1]) && /Rosa Diaz/.test(c[1]) && /318-555-0142/.test(c[1]) && /Jan 15, 2027 · 11 AM – 1:30 PM · Front parking lot/.test(c[1]) && /not rated yet/.test(c[1]), c);
  ok('the logo is on the card' + (menuPdf ? ' and the PDF menu became a picture' : ''), (await page.locator('.card:has-text("Taco Loco") img.logo').count()) === 1 && (!menuPdf || (await page.locator('.card:has-text("Taco Loco") .see').textContent()) === 'See menu (Dec 1, 2026)'));
  await page.click('#add'); await page.fill('#e-name', 'taco loco'); await page.click('#e-ok');
  ok('the same truck is not added twice', /already in the directory/.test(await page.textContent('#said')) && (await page.inputValue('#e-name')) === 'Taco Loco');
  await page.click('#e-cancel');

  // --- ratings
  await page.locator('.card:has-text("Taco Loco") .rate-it').click();
  await page.fill('#r-date', '2026-12-04'); await page.fill('#r-5', '10'); await page.fill('#r-4', '5'); await page.fill('#r-3', '1');
  ok('the average shows as the numbers are typed', (await page.textContent('#r-now')) === '16 votes, average 4.6');
  await page.click('#r-poll');
  const clip = await page.evaluate(() => navigator.clipboard.readText());
  ok('the poll wording can be copied for Outlook', clip.startsWith('How was Taco Loco on Dec 4, 2026?') && clip.split('\n').length === 6 && clip.includes('5 - Loved it'), clip);
  await page.fill('#r-note', 'Line was long but worth it'); await page.click('#r-add');
  await page.fill('#r-date', '2026-11-06');
  await page.evaluate(() => { document.querySelector('#rate details').open = true; });
  await page.fill('#r-paste', 'Name\tResponse\nDana Okafor\t5 - Loved it\nSam Lee\t4 - Good\nPriya Shah\t4\nTom Nguyen\t★★★\nKim Park\t2 - Not great\nRory Quinn\t');
  await page.click('#r-tally');
  ok('pasted responses are counted, and lines with no answer are said', (await page.inputValue('#r-5')) === '1' && (await page.inputValue('#r-4')) === '2' && (await page.inputValue('#r-3')) === '1' && (await page.inputValue('#r-2')) === '1' && (await page.inputValue('#r-1')) === '' && /5 responses counted, 2 lines had no answer/.test(await page.textContent('#said')), await page.textContent('#said'));
  await page.click('#r-add');
  ok('both visits are listed, newest first', (await page.$$eval('#r-list span', l => l.map(x => x.textContent))).join('|').startsWith('Dec 4, 2026: 4.6 from 16 votes'));
  await page.click('#r-close');
  c = await cards();
  ok('the card carries the overall rating', /4\.3 · 21 votes over 2 visits/.test(c[1]) && /Last rated/.test(c[1]), c[1]);
  await page.selectOption('#sort', 'rating');
  ok('sorted by rating, the rated truck comes first', /^Taco Loco/.test((await cards())[0]));
  await page.fill('#q', 'bbq'); ok('search narrows the cards', (await cards()).length === 1 && /Smokin/.test((await cards())[0])); await page.fill('#q', ''); await page.selectOption('#sort', 'name');

  // --- the flyer
  ok('only a booked truck offers a flyer', (await page.locator('.card:has-text("Taco Loco") .flyer').count()) === 1 && (await page.locator('.card:has-text("Smokin") .flyer').count()) === 0);
  await page.locator('.card:has-text("Taco Loco") .flyer').click();
  await page.waitForFunction(() => { const d = document.getElementById('f-canvas').getContext('2d').getImageData(1000, 100, 1, 1).data; return d[0] < 60 && d[2] > 40; });
  const px = (x, y) => page.evaluate(([x, y]) => Array.from(document.getElementById('f-canvas').getContext('2d').getImageData(x, y, 1, 1).data), [x, y]);
  const body = await px(82, 650), logoPx = await px(665, 600);
  ok('the flyer is a landscape picture with the truck in the logo\u2019s own colour', (await page.evaluate(() => { const c = document.getElementById('f-canvas'); return c.width + 'x' + c.height; })) === '1920x1080' && body[0] > body[1] + 40 && body[0] > body[2] + 40, body);
  ok('the logo is on the side of the truck', logoPx[0] > 150 && logoPx[1] < 120, logoPx);
  const msg = await page.inputValue('#f-text');
  ok('the message says who, when and where', msg.startsWith('Taco Loco will be here on Friday, January 15 from 11 AM to 1:30 PM, Front parking lot.') && msg.includes('On the truck: Tacos.') && /poll/.test(msg), msg);
  const before = await px(590, 1005); await page.fill('#f-line', ''); await page.waitForTimeout(300); const after = await px(590, 1005);
  ok('the line along the bottom can be changed or left off', before.join() !== after.join(), [before, after]);
  await page.fill('#f-line', 'Cash and card accepted'); await page.waitForTimeout(300);
  await page.click('#f-copy'); await page.waitForFunction(() => /Picture copied/.test(document.querySelector('#flyer .dsaid').textContent));
  ok('Copy picture puts a PNG on the clipboard', (await page.evaluate(async () => (await navigator.clipboard.read())[0].types.join())) === 'image/png');
  await page.click('#f-msg'); await page.waitForFunction(() => /Message copied/.test(document.querySelector('#flyer .dsaid').textContent));
  ok('Copy message puts the words there', (await page.evaluate(() => navigator.clipboard.readText())) === msg);
  const [fl] = await Promise.all([page.waitForEvent('download'), page.click('#f-save')]); await fl.saveAs(out + '/flyer.png');
  ok('Save picture gives a PNG named for the truck and the day', fl.suggestedFilename() === 'Taco Loco - 2027-01-15.png' && fs.readFileSync(out + '/flyer.png').subarray(1, 4).toString() === 'PNG');
  await page.click('#f-close');
  await page.locator('.card:has-text("Smokin") .edit').click(); await page.fill('#e-next', '2027-01-22'); await page.click('#e-ok');
  await page.locator('.card:has-text("Smokin") .flyer').click(); await page.waitForTimeout(400);
  const [f2] = await Promise.all([page.waitForEvent('download'), page.click('#f-save')]); await f2.saveAs(out + '/flyer-plain.png');
  ok('a truck with no logo, menu or time still gets a flyer', (await page.inputValue('#f-text')).startsWith('Smokin Joes BBQ will be here on Friday, January 22.') && fs.statSync(out + '/flyer-plain.png').size > 20000, await page.inputValue('#f-text'));
  await page.click('#f-close');
  await page.locator('.card:has-text("Smokin") .edit').click(); await page.fill('#e-next', ''); await page.click('#e-ok');

  // --- the workbook
  const [dl] = await Promise.all([page.waitForEvent('download'), page.click('#save')]);
  const saved = out + '/' + dl.suggestedFilename(); await dl.saveAs(saved);
  const book = unzip(fs.readFileSync(saved)), wb = book['xl/workbook.xml'].toString(), dir = book['xl/worksheets/sheet1.xml'].toString(), rat = book['xl/worksheets/sheet2.xml'].toString();
  ok('the workbook has the directory, the ratings, the menus and a hidden tab for the pictures', dl.suggestedFilename() === 'Food trucks.xlsx' && /name="Directory".*name="Ratings".*name="Menus".*name="Page data" sheetId="4" state="hidden"/.test(wb), wb);
  ok('the directory is one clean row a truck, with a filter', ['Food truck', 'Phone', 'Email', 'Rating (of 5)', 'Next visit', 'Notes'].every(h => dir.includes('>' + h + '<')) && dir.includes('>Taco Loco<') && dir.includes('>rosa@tacoloco.example<') && /<autoFilter ref="A4:R6"\/>/.test(dir) && dir.includes('<v>4.3</v>') && dir.includes('>11 AM<') && dir.includes('>1:30 PM<') && dir.includes('>Front parking lot<'), dir.slice(0, 300));
  ok('the logo is a picture on its row' + (menuPdf ? ' and the menu a picture on the Menus tab' : ''), !!book['xl/drawings/drawing1.xml'] && book['xl/media/image1.jpeg'][0] === 0xFF && book['xl/media/image1.jpeg'][1] === 0xD8 && (!menuPdf || !!book['xl/drawings/drawing3.xml']));
  ok('each rated visit is a row of the Ratings tab', rat.includes('>Line was long but worth it<') && (rat.match(/>Taco Loco</g) || []).length === 2);
  try { execFileSync('soffice', ['--headless', '--convert-to', 'pdf', '--outdir', out, saved], { stdio: 'ignore' }); ok('a spreadsheet program opens it', fs.statSync(out + '/Food trucks.pdf').size > 5000); } catch (e) { console.log('  skip  (no soffice to open the workbook)'); }
  ok('nothing was asked of the network', wire.length === 0, wire);

  const again = await ctx.newPage(); again.on('pageerror', e => errors.push(String(e))); again.on('dialog', d => d.accept());
  await again.goto(`${SITE}/?d=${door}&trucks`);
  await again.setInputFiles('#file', saved); await again.waitForSelector('.card');
  const c2 = await again.$$eval('.card', l => l.map(x => x.textContent));
  ok('opened again, the directory is exactly as it was left', c2.join('|') === (await cards()).join('|'), [c2, await cards()]);
  ok('with its pictures', (await again.locator('.card:has-text("Taco Loco") img.logo').count()) === 1 && (!menuPdf || (await again.locator('.card:has-text("Taco Loco") .see').count()) === 1));

  // --- as the council would hand it back: edited in another program
  let edited = null;
  try {
    edited = out + '/edited.xlsx';
    execFileSync('python3', ['-I', '-c', `
import sys, datetime, openpyxl
wb = openpyxl.load_workbook(sys.argv[1]); ws = wb['Directory']
head = [c.value for c in ws[4]]
for row in ws.iter_rows(min_row=5):
    if row[head.index('Food truck')].value == 'Taco Loco': row[head.index('Phone')].value = '318-555-0999'; row[head.index('Next visit')].value = datetime.datetime(2027, 2, 19); row[head.index('From')].value = datetime.time(10, 30); row[head.index('Until')].value = '2 pm'
ws.append([None, 'Sno-Ball Stop', 'Snowballs', 'Lena Ortiz', '318-555-0123'])
rs = wb['Ratings']; rs.append(['Smokin Joes BBQ', None, datetime.datetime(2026, 10, 2), 3, 2, 0, 0, 1])
wb.save(sys.argv[2])`, saved, edited]);
  } catch (e) { edited = null; console.log('  skip  (no python3 with openpyxl to edit the workbook)'); }
  if (edited) {
    await again.setInputFiles('#file', edited); await again.waitForFunction(() => /edited/.test(document.getElementById('fname').textContent));
    const c3 = await again.$$eval('.card', l => l.map(x => x.textContent));
    ok('changes typed in Excel are picked up', c3.length === 3 && /318-555-0999/.test(c3[2]) && /Feb 19, 2027 · 10:30 AM – 2 PM · Front parking lot/.test(c3[2]) && /^SSno-Ball StopSnowballs/.test(c3[1]) && /Lena Ortiz/.test(c3[1]), c3);
    ok('a rating row added in Excel counts', /4\.0 · 6 votes over 1 visit/.test(c3[0]), c3[0]);
    ok('and the pictures survive a program that drops them from the sheets', (await again.locator('.card:has-text("Taco Loco") img.logo').count()) === 1);
  }
  await again.setInputFiles('#file', { name: 'x.xlsx', mimeType: 'application/octet-stream', buffer: Buffer.from('not a workbook at all, not at all, no') });
  await again.waitForFunction(() => /not an Excel workbook/.test(document.getElementById('said').textContent));
  ok('something that is not a workbook is refused and changes nothing', (await again.$$('.card')).length === (edited ? 3 : 2));
  await page.screenshot({ path: out + '/trucks.png', fullPage: true });
  ok('nothing is kept in the browser', await page.evaluate(() => localStorage.length === 0 && sessionStorage.length === 0));
  ok('no page errors', errors.length === 0, errors);
  await browser.close();
  console.log(fails ? `\n${fails} FAILED` : '\nall passed'); process.exit(fails ? 1 : 0);
})();
