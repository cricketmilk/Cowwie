// The check-in tracker, in Chromium, against the local site.
//
// Pastes rows (name, hire date, adjusted hire date, supervisor), marks a form
// received, saves the workbook, opens it again (as this page wrote it, and as
// Excel would have re-saved it), copies the emails, and checks that the only
// file the page ever hands over is the workbook and that nothing left the
// browser.
//
// usage: node e2e-checkins.js <door> <dir for output> [a workbook saved by plugin 1.8 or 1.9]   (site at http://127.0.0.1:8088)
const { chromium } = require('playwright');
const fs = require('fs');
const zlib = require('zlib');
const { execFileSync } = require('child_process');

const SITE = 'http://127.0.0.1:8088';
const [door, out, oldBook] = process.argv.slice(2);
let fails = 0; const ok = (name, cond, extra) => { console.log((cond ? '  ok   ' : '  FAIL ') + name + (cond ? '' : '  ' + JSON.stringify(extra))); if (!cond) fails++; };

function unzip(buf, raw) {
  const files = {}; let end = buf.length - 22; while (buf.readUInt32LE(end) !== 0x06054b50) end--;
  let at = buf.readUInt32LE(end + 16);
  for (let n = buf.readUInt16LE(end + 10); n > 0; n--) {
    const method = buf.readUInt16LE(at + 10), size = buf.readUInt32LE(at + 20), nl = buf.readUInt16LE(at + 28), local = buf.readUInt32LE(at + 42);
    const name = buf.subarray(at + 46, at + 46 + nl).toString();
    const start = local + 30 + buf.readUInt16LE(local + 26) + buf.readUInt16LE(local + 28);
    const data = buf.subarray(start, start + size);
    files[name] = method === 8 ? zlib.inflateRawSync(data) : data; if (!raw) files[name] = files[name].toString();
    at += 46 + nl + buf.readUInt16LE(at + 30) + buf.readUInt16LE(at + 32);
  }
  return files;
}

// Made-up people. As of December 2, 2026.
const LIST = [
  'NAME\tHIRE DATE\tADJUSTED HIRE DATE\tSUPERVISOR',
  'Okafor, Dana\t10/19/2026\t\tLee, Sam',
  'Shah, Priya\t11/9/2026\t11/9/2026\tLee, Sam',
  'Nguyen, Tom\t5/18/2026\t\tBrandt, Ana',
  'Wells, Jordan\t10/26/2026\t\tBrandt, Ana',
  'De La Cruz, Maria\t1/5/2024\t11/23/2026\tOrtiz, Lena',
  'Park, Kim\t10/5/2026\t\tLEE,  SAM',
  'Quinn, Rory\t11/16/2026\t\t',
  'somebody with no date at all',
].join('\n');

(async () => {
  const browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 860 }, acceptDownloads: true });
  await ctx.grantPermissions(['clipboard-read', 'clipboard-write'], { origin: SITE });
  const page = await ctx.newPage();
  const errors = []; page.on('pageerror', e => errors.push(String(e)));
  const wire = []; page.on('request', r => wire.push(r.method() + ' ' + r.url()));
  const files = []; page.on('download', d => files.push(d.suggestedFilename()));
  page.on('dialog', d => d.accept());
  const clip = () => page.evaluate(async () => {
    const items = await navigator.clipboard.read(), o = {};
    for (const t of items[0].types) o[t] = await (await items[0].getType(t)).text();
    return o;
  });

  // --- in through the hub
  await page.goto(`${SITE}/?d=${door}`);
  await page.waitForTimeout(2600);
  await page.click('#glass', { force: true });
  await page.waitForSelector('#merge');
  ok('the hourglass relic leads here', /[?&]checkins\b/.test(page.url()));
  const res = await page.request.get(`${SITE}/?d=${door}&checkins`);
  const csp = res.headers()['content-security-policy'] || '';
  ok('the page is forbidden to connect to anything', /connect-src 'none'/.test(csp) && /default-src 'none'/.test(csp), csp);
  ok('and is not to be stored or indexed', /no-store/.test(res.headers()['cache-control']) && /noindex/.test(res.headers()['x-robots-tag']));
  const version = /^ \* Version: (.+)$/m.exec(fs.readFileSync(__dirname + '/../goat-drop/goat-drop.php', 'utf8'))[1];
  ok('the page says which version it is', (await page.textContent('#ver')) === 'check-ins · ' + version, await page.textContent('#ver'));
  await page.fill('#t', 'Name - Last\tName - First\tDepartment Desc\tHire Date\tNew Hire Date\tTermination Date\nOkafor\tDana\tICU\t10/19/2026\t\t'); await page.click('#merge');
  ok('the older list, with its department column, is named for what it is and adds nobody', /older list, with a department column/.test(await page.textContent('#said')) && (await page.$$eval('.team', l => l.length)) === 0, await page.textContent('#said'));
  wire.length = 0;

  // --- a list goes in
  await page.fill('#asof', '2026-12-02');
  await page.fill('#me', 'Alex Rivera'); await page.fill('#org', 'Mercy General Hospital');
  await page.fill('#t', LIST); await page.click('#merge');
  const names = () => page.$$eval('#roster tbody th', l => l.map(x => x.firstChild.textContent));
  const heads = () => page.$$eval('.team h2', l => l.map(x => x.textContent));
  ok('seven people, grouped by supervisor however the name was typed, nobody-yet last', (await names()).length === 7 && (await heads()).join(' | ') === 'Brandt, Ana | Lee, Sam | Ortiz, Lena | No supervisor', [await names(), await heads()]);
  ok('the header row is passed over and an unreadable row is said', /7 rows read: 7 new/.test(await page.textContent('#said')) && /somebody with no date at all \(no hire date found\)/.test(await page.textContent('#said')) && !/NAME/.test(await page.textContent('#said')), await page.textContent('#said'));
  ok('names stay last, first', (await names()).includes('De La Cruz, Maria') && (await names()).includes('Okafor, Dana'), await names());
  ok('an adjusted date that differs is a rehire and is what counts', (await page.locator('tr:has-text("De La Cruz, Maria") .tag').textContent()) === 'Rehire' && (await page.locator('tr:has-text("De La Cruz, Maria") td').first().textContent()) === 'Nov 23, 2026' && (await page.locator('tr:has-text("De La Cruz, Maria") .tag').getAttribute('title')) === 'First hired Jan 5, 2024');
  ok('an adjusted date equal to the hire date, or none, is not', (await page.locator('.tag').count()) === 1 && (await page.locator('tr:has-text("Shah, Priya") td').first().textContent()) === 'Nov 9, 2026');
  ok('what is past due and due soon is counted', (await page.locator('.box.over').count()) === 8 && (await page.locator('.box.soon').count()) === 3, [await page.locator('.box.over').count(), await page.locator('.box.soon').count()]);
  await page.fill('#t', 'Okafor, Dana, 10/19/2026, , Brandt, Ana\nshah,priya 11/9/2026 11/9/2026 Lee, Sam\nQuinn, Rory; 11/16/2026; ; Ortiz, Lena'); await page.click('#merge');
  ok('typed with commas, the same people are found: nobody twice, a new supervisor picked up', (await names()).length === 7 && /3 rows read: 0 new, 3 already here, 2 with a new supervisor/.test(await page.textContent('#said')) && (await heads()).join(' | ') === 'Brandt, Ana | Lee, Sam | Ortiz, Lena', [await page.textContent('#said'), await heads()]);
  await page.fill('#t', 'Okafor, Dana\t10/19/2026\t\tLee, Sam'); await page.click('#merge');
  await page.locator('tr:has-text("Wells, Jordan") .mini').first().click({ force: true });
  ok('someone can be marked as having left, and then owes nothing', (await page.locator('tr:has-text("Wells, Jordan") .box.closed').count()) === 6 && (await page.locator('tr:has-text("Wells, Jordan") .tag.gone').count()) === 1);

  // --- a form comes in
  await page.locator('tr:has-text("Okafor, Dana") .box').first().click();
  ok('a click marks it received today', (await page.locator('tr:has-text("Okafor, Dana") .box').first().getAttribute('class')).includes('done') && (await page.locator('.box.over').count()) === 6, await page.locator('.box.over').count());

  // --- supervisor addresses, pasted once
  await page.locator('.team:has(h2:text-is("Lee, Sam")) .copy.address').click();
  ok('with no address yet, nothing is copied and it says so', /no address for Lee, Sam/.test(await page.textContent('#said')));
  await page.click('#assign summary');
  await page.fill('#w', 'Supervisor\tEmail\nLee, Sam\tsam.lee@example.org\nBrandt, Anna\tana.brandt@example.org\nOrtiz, Lena <lena.ortiz@example.org>');
  await page.click('#set');
  ok('addresses land on their supervisors', (await page.inputValue('.team:has(h2:text-is("Lee, Sam")) input[type=email]')) === 'sam.lee@example.org' && (await page.inputValue('.team:has(h2:text-is("Ortiz, Lena")) input[type=email]')) === 'lena.ortiz@example.org');
  ok('a name that is nobody on the roster is said, and who still has none', /Not a supervisor on the roster[^\n]*Brandt, Anna/.test(await page.textContent('#said')) && /Still without an address: Brandt, Ana/.test(await page.textContent('#said')), await page.textContent('#said'));
  await page.fill('.team:has(h2:text-is("Brandt, Ana")) input[type=email]', 'ana.brandt@example.org');
  await page.screenshot({ path: out + '/checkins.png' });

  // --- the emails, by copy and paste
  const sam = page.locator('.team:has(h2:text-is("Lee, Sam"))');
  await sam.locator('.copy.address').click();
  ok('Copy address puts the address on the clipboard', (await clip())['text/plain'] === 'sam.lee@example.org');
  await sam.locator('.copy.subject').click();
  ok('Copy subject, the subject that fits', (await clip())['text/plain'] === 'Action needed: 1 new hire check-in past due', await clip());
  await sam.locator('.copy.message').click();
  let c = await clip();
  ok('Copy message, the words as plain text', c['text/plain'].startsWith('Hi Sam,') && c['text/plain'].includes('Park, Kim: 30-day check-in, Nov 4, 28 days') && c['text/plain'].includes('Shah, Priya: 30-day check-in, Dec 9, 7 days') && c['text/plain'].includes('Alex Rivera\nMercy General Hospital') && !/attach/i.test(c['text/plain']), c['text/plain']);
  ok('and as a formatted table for Outlook, with only their own people', /<table/.test(c['text/html']) && /Park, Kim/.test(c['text/html']) && /color:#b42318/.test(c['text/html']) && !/Nguyen|De La Cruz|Quinn/.test(c['text/html']), c['text/html']);
  ok('what has been copied is marked', (await sam.locator('.copy.did').count()) === 3 && (await sam.locator('.copy.message').textContent()).startsWith('✓'));
  await page.locator('.team:has(h2:text-is("Brandt, Ana")) .copy.message').click();
  c = await clip();
  ok('someone who left is mentioned and not chased', c['text/plain'].includes('Nguyen, Tom: 30-day check-in, Jun 17, 168 days') && c['text/plain'].includes('Wells, Jordan (left Dec 2)') && !/Wells, Jordan:/.test(c['text/plain']), c['text/plain']);
  await page.click('#lead');
  c = await clip();
  ok('the leadership report is copied the same way', c['text/plain'].startsWith('New hire check-in report: Dec 2, 2026') && /By supervisor/.test(c['text/html']) && /Brandt, Ana/.test(c['text/html']) && /has the most outstanding/.test(c['text/plain']), c['text/plain']);
  ok('none of that downloaded anything', files.length === 0, files);

  // --- one supervisor's own file, the forms, the 90-day link
  const save = async (p, who) => { const [d] = await Promise.all([p.waitForEvent('download'), p.locator(`.team:has(h2:text-is("${who}")) .copy.file`).click()]); const to = out + '/' + d.suggestedFilename(); await d.saveAs(to); const pack = unzip(fs.readFileSync(to), true), sheet = Object.keys(pack).find(n => /\.xlsx$/.test(n)); fs.writeFileSync(out + '/' + sheet, pack[sheet]); return { name: d.suggestedFilename(), sheet, pack, words: Object.keys(pack).filter(n => /\.docx$/.test(n)), files: unzip(pack[sheet]) }; };
  let own = await save(page, 'Lee, Sam'), all = Object.values(own.files).join('\n');
  ok('Save their file gives that supervisor their people, the forms and nobody else', own.name === 'Check-ins - Lee, Sam.zip' && own.sheet === 'Check-ins - Lee, Sam.xlsx' && Object.keys(own.pack).length === 6 && (own.files['xl/workbook.xml'].match(/<sheet /g) || []).length === 6 && all.includes('Park, Kim') && all.includes('Okafor, Dana') && !/Nguyen|De La Cruz|Quinn|Wells|sam\.lee@/.test(all), own.name);
  ok('their tab has no Status column, and says how a rehire and a leaver are shown', !/>Status</.test(all) && />Name in blue</.test(all) && />Name in grey</.test(all) && /use the employee’s job description as the evaluation form/.test(all));
  const word = (o, n) => unzip(o.pack[n])['word/document.xml'];
  ok('beside the sheet, every form is a Word document written from the wording', own.words.join() === '30-Day Check-in.docx,60-Day Check-in.docx,90-Day Check-in.docx,6-Month Check-in.docx,1-Year Check-in.docx' && word(own, '30-Day Check-in.docx').includes('30-Day Check-In') && word(own, '90-Day Check-in.docx').includes('PUBLIC DRIVE &gt; HUMAN RESOURCES &gt; JOB DESCRIPTIONS') && !/Park, Kim|Okafor/.test(own.words.map(n => word(own, n)).join('')), own.words);
  let formsFile = null;
  try {
    formsFile = out + '/made-up forms.xlsx';
    execFileSync('python3', ['-I', '-c', `
import sys, openpyxl
wb = openpyxl.Workbook(); ws = wb.active; ws.title = 'Form text'
ws.append(['Form text']); ws.append(['made up for the test']); ws.append([]); ws.append(['Form', 'Line', 'Text'])
for r in [('30-day', 'title', 'THIRTY DAY CHAT'), ('30-day', 'field', 'NAME:'), ('30-day', 'heading', 'Questions'), ('30-day', 'question', '1. How is the coffee?'), ('30-day', 'question', 'Is the chair comfortable?'), ('30-day', 'signature', 'Please sign'), ('30 day', 'box', 'Anything to follow up'),
          ('90-day', 'title', 'NINETY DAY CHAT'), ('90-day', 'wobble', 'An unknown kind of line is plain text'), ('weekly', 'title', 'Not a form this page knows')]:
    ws.append(list(r))
wb.save(sys.argv[1])`, formsFile]);
  } catch (e) { formsFile = null; console.log('  skip  (no python3 with openpyxl to make a forms file)'); }
  if (formsFile) {
    await page.setInputFiles('#file', formsFile); await page.waitForFunction(() => /check-in forms are in: 30-day, 90-day/.test(document.getElementById('said').textContent));
    ok('a forms file is added to what is open, not opened in its place', (await names()).length === 7 && (await page.inputValue('.team:has(h2:text-is("Lee, Sam")) input[type=email]')) === 'sam.lee@example.org');
  }
  const jd = page.locator('.team:has(h2:text-is("Lee, Sam")) input.jd');
  await jd.fill('javascript:alert(1)'); await jd.blur();
  ok('a link that is not a web address is not kept', /has to start with http/.test(await page.textContent('#said')));
  await jd.fill('https://drive.example.org/jd/lee?x=1&y=2'); await jd.blur();
  await page.evaluate(() => { document.getElementById('assign').open = true; });
  await page.fill('#w', 'Brandt, Ana\tana.brandt@example.org\thttps://drive.example.org/jd/brandt'); await page.click('#set');
  ok('a link can come with the pasted list', /1 supervisor set, with 1 job description link/.test(await page.textContent('#said')) && (await page.inputValue('.team:has(h2:text-is("Brandt, Ana")) input.jd')) === 'https://drive.example.org/jd/brandt', await page.textContent('#said'));
  own = await save(page, 'Lee, Sam'); all = Object.values(own.files).join('\n');
  const rels = Object.keys(own.files).filter(n => /_rels\/sheet\d+\.xml\.rels$/.test(n)).map(n => own.files[n]).join('\n');
  ok('their link is a real hyperlink on their tab', /<hyperlink ref="A4"/.test(own.files['xl/worksheets/sheet1.xml']) && rels.includes('Target="https://drive.example.org/jd/lee?x=1&amp;y=2" TargetMode="External"'), rels);
  if (formsFile) {
    const wbx = own.files['xl/workbook.xml'];
    ok('and the forms follow as tabs, numbered and with room to write', ['Lee, Sam', '30-day form', '90-day form'].every(n => wbx.includes(`name="${n}"`)) && (wbx.match(/<sheet /g) || []).length === 3 && all.includes('THIRTY DAY CHAT') && all.includes('1.  How is the coffee?') && all.includes('2.  Is the chair comfortable?') && all.includes('Anything to follow up') && all.includes('An unknown kind of line is plain text') && !all.includes('Not a form this page knows') && !/>Form text</.test(wbx), wbx);
    ok('the 90-day form carries the instruction and their link', /sheet3\.xml\.rels/.test(Object.keys(own.files).join()) && own.files['xl/worksheets/sheet3.xml'].includes('job description as the evaluation form'));
  }
  // --- the user's own Word forms, dropped on the page
  const docx = (text) => { const f = out + '/src.txt'; fs.writeFileSync(f, text); execFileSync('soffice', ['--headless', '--convert-to', 'docx:MS Word 2007 XML', '--outdir', out, f], { stdio: 'ignore' }); return fs.readFileSync(out + '/src.docx'); };
  let mine = null; try { mine = docx('EMPLOYEE 30 DAY CHECK-IN\nNAME:\nHow is your experience going thus far?\n'); } catch (e) { console.log('  skip  (no soffice to make a Word form)'); }
  if (mine) {
    const drop = (list) => page.setInputFiles('#file', list.map(([name, buffer]) => ({ name, mimeType: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document', buffer })));
    await drop([['Our onboarding form.docx', mine], ['60-day.docx', Buffer.from('not a word file at all')]]);
    await page.waitForFunction(() => /Not used/.test(document.getElementById('said').textContent));
    ok('a Word file that does not say which form it is, or is not one, is refused and says why', /Our onboarding form\.docx: the file name has to begin/.test(await page.textContent('#said')) && /60-day\.docx: not a Word document/.test(await page.textContent('#said')) && (await names()).length === 7, await page.textContent('#said'));
    await drop([['30-Day Check-in 1.docx', mine]]);
    await page.waitForFunction(() => /Word form in: 30-day/.test(document.getElementById('said').textContent));
    ok('a blank Word form is added to what is open, with a warning about filled-in copies', /not a filled-in copy/.test(await page.textContent('#said')) && (await names()).length === 7);
    own = await save(page, 'Lee, Sam');
    ok('and goes out with a supervisor\u2019s sheet byte for byte, in place of the written one', own.words.includes('30-Day Check-in 1.docx') && !own.words.includes('30-Day Check-in.docx') && own.pack['30-Day Check-in 1.docx'].equals(mine) && own.words.includes('90-Day Check-in.docx'), own.words);
    const [fz] = await Promise.all([page.waitForEvent('download'), page.click('#words')]); await fz.saveAs(out + '/forms.zip');
    ok('Save the Word forms gives the forms alone', fz.suggestedFilename() === 'Check-in forms.zip' && Object.keys(unzip(fs.readFileSync(out + '/forms.zip'), true)).every(n => /\.docx$/.test(n)));
  }
  await page.locator('.team:has(h2:text-is("Brandt, Ana")) .copy.message').click();
  c = await clip();
  ok('a message about a 90-day evaluation says to use the job description, with the path and the link', c['text/plain'].includes("use the employee's job description as the evaluation form, found on the shared drive at PUBLIC DRIVE > HUMAN RESOURCES > JOB DESCRIPTIONS > [CHOOSE DEPT] > [CHOOSE JOB]. Job descriptions: https://drive.example.org/jd/brandt") && c['text/html'].includes('<a href="https://drive.example.org/jd/brandt">'), c['text/plain']);
  await sam.locator('.copy.message').click();
  ok('and one with no evaluation due does not', !/job description/.test((await clip())['text/plain']));
  files.length = 0;
  await page.evaluate(() => { window.print = () => { window.__printed = document.getElementById('report').innerHTML; }; });
  await page.click('#print');
  const printed = await page.evaluate(() => window.__printed);
  ok('the report can be printed', /New Hire Check-in &amp; Evaluation Report/.test(printed) && /By supervisor/.test(printed) && /Nguyen, Tom/.test(printed));

  // --- the workbook is the memory, and the only file
  let [dl] = await Promise.all([page.waitForEvent('download'), page.click('#save')]);
  const saved = out + '/' + dl.suggestedFilename(); await dl.saveAs(saved);
  const book = unzip(fs.readFileSync(saved)), wb = book['xl/workbook.xml'];
  ok('the workbook has a summary, the record, and a tab per supervisor', ['Summary', 'Roster', 'Setup', 'Brandt, Ana', 'Lee, Sam', 'Ortiz, Lena'].every(n => wb.includes(`name="${n}"`)), wb);
  ok('the record keeps hire date, adjusted hire date and supervisor, with no Rehire column', ['Hire date', 'Adjusted hire date', 'Supervisor', 'Left'].every(n => book['xl/worksheets/sheet2.xml'].includes('>' + n + '<')) && !/>Rehire</.test(book['xl/worksheets/sheet2.xml']) && !/>Status</.test(Object.values(book).join('')));
  ok('the check-in forms and their wording are kept in the workbook', ['30-day form', '90-day form', 'Form text'].every(n => wb.includes(`name="${n}"`)), wb);
  ok('the workbook is the only file the page handed over', files.join() === 'New hire check-ins.xlsx', files);
  ok('nothing was asked of the network', wire.length === 0, wire);

  const again = await ctx.newPage(); again.on('pageerror', e => errors.push(String(e))); again.on('dialog', d => d.accept());
  await again.goto(`${SITE}/?d=${door}&checkins`); await again.fill('#asof', '2026-12-02');
  await again.setInputFiles('#file', saved); await again.waitForSelector('.team');
  const snap = (p) => p.$$eval('#roster tbody tr', l => l.map(x => x.textContent).join('|'));
  ok('opened again, the roster is exactly as it was left', (await snap(again)) === (await snap(page)), [await snap(again), await snap(page)]);
  ok('with the addresses, the rehire and who you are', (await again.inputValue('.team:has(h2:text-is("Lee, Sam")) input[type=email]')) === 'sam.lee@example.org' && (await again.locator('tr:has-text("De La Cruz, Maria") .tag').getAttribute('title')) === 'First hired Jan 5, 2024' && (await again.inputValue('#me')) === 'Alex Rivera' && (await again.inputValue('#org')) === 'Mercy General Hospital');
  ok('with the job description links', (await again.inputValue('.team:has(h2:text-is("Lee, Sam")) input.jd')) === 'https://drive.example.org/jd/lee?x=1&y=2');
  if (mine) { const o3 = await save(again, 'Ortiz, Lena'); ok('and with the Word form, kept in the workbook\u2019s Form files tab', wb.includes('name="Form files"') && !!o3.pack['30-Day Check-in 1.docx'] && o3.pack['30-Day Check-in 1.docx'].equals(mine) && !Object.values(o3.files).join('').includes('Form files')); }
  if (formsFile) { const o2 = await save(again, 'Ortiz, Lena'); ok('and with the forms, which go on into a supervisor\u2019s file', Object.values(o2.files).join('\n').includes('2.  Is the chair comfortable?') && !/Okafor|Nguyen/.test(Object.values(o2.files).join('\n'))); }

  // --- as Excel would hand it back: re-saved by another program, with a date typed into the record
  let resaved = null;
  try {
    resaved = out + '/resaved.xlsx';
    execFileSync('python3', ['-I', '-c', `
import sys, datetime, openpyxl
wb = openpyxl.load_workbook(sys.argv[1]); ws = wb['Roster']
head = [c.value for c in ws[4]]
for row in ws.iter_rows(min_row=5):
    if row[0].value == 'Nguyen, Tom': row[head.index('60-day check-in')].value = datetime.datetime(2026, 7, 20)
wb.save(sys.argv[2])`, saved, resaved]);
  } catch (e) { resaved = null; console.log('  skip  (no python3 with openpyxl to re-save the workbook)'); }
  if (resaved) {
    await again.setInputFiles('#file', resaved); await again.waitForFunction(() => /resaved/.test(document.getElementById('fname').textContent));
    ok('a workbook re-saved by another program opens the same', (await again.$$eval('#roster tbody th', l => l.length)) === 7 && (await again.locator('tr:has-text("Okafor, Dana") .box.done').count()) === 1);
    if (mine) { const o4 = await save(again, 'Ortiz, Lena'); ok('and still carries the Word form', !!o4.pack['30-Day Check-in 1.docx'] && o4.pack['30-Day Check-in 1.docx'].equals(mine)); }
    ok('a date typed under a check-in in the Roster tab counts as received', (await again.locator('tr:has-text("Nguyen, Tom") .box.done').count()) === 1 && (await again.locator('tr:has-text("Nguyen, Tom") .box.done').textContent()).includes('Jul 20'));
  }

  // --- a workbook from before supervisors
  if (oldBook) {
    await again.setInputFiles('#file', oldBook); await again.waitForFunction((n) => document.getElementById('fname').textContent.indexOf(n) === 0, oldBook.split('/').pop());
    const hs = await again.$$eval('.team h2', l => l.map(x => x.textContent));
    ok('a workbook saved by an earlier version opens, whoever a department went to now the supervisor', hs.includes('Sam Lee') && hs.includes('Pharmacy') && (await again.$$eval('#roster tbody th', l => l.length)) === 6 && (await again.locator('.box.done').count()) >= 1 && (await again.inputValue('.team:has(h2:text-is("Sam Lee")) input[type=email]')) === 'sam.lee@example.org', hs);
  }
  await again.setInputFiles('#file', { name: 'x.xlsx', mimeType: 'application/octet-stream', buffer: Buffer.from('not a workbook at all, not at all, no') });
  await again.waitForFunction(() => document.getElementById('said').className === 'bad');
  ok('something that is not a workbook is refused and changes nothing', (await again.$$eval('.team', l => l.length)) > 0);

  // --- nothing leaves, nothing stays
  const blocked = await page.evaluate(async () => { try { await fetch(location.href); return 'sent'; } catch (e) { return 'blocked'; } });
  ok('the browser refuses this page any request', blocked === 'blocked');
  ok('no request was made at any point', wire.length === 0, wire);
  ok('nothing is kept in the browser', await page.evaluate(() => localStorage.length === 0 && sessionStorage.length === 0));
  ok('no page errors', errors.length === 0, errors);

  await browser.close();
  console.log(fails ? `\n${fails} FAILED` : '\nall passed');
  process.exit(fails ? 1 : 0);
})();
