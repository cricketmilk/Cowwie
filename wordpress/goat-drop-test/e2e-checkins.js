// The check-in tracker, in Chromium, against the local site.
//
// Pastes a payroll export, marks a form received, saves the workbook, opens it
// again (as this page wrote it, and as Excel would have re-saved it), drafts
// the emails, and checks that a manager's draft carries only their own
// department and that nothing left the browser.
//
// usage: node e2e-checkins.js <door> <dir for output> [a tracker workbook the app wrote]   (site at http://127.0.0.1:8088)
const { chromium } = require('playwright');
const fs = require('fs');
const zlib = require('zlib');
const { execFileSync } = require('child_process');

const SITE = 'http://127.0.0.1:8088';
const [door, out, phoneBook] = process.argv.slice(2);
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
/** An .eml as its headers, its text and its one attachment. */
function mail(buf) {
  const s = buf.toString('latin1'), bound = /boundary="([^"]+)"/.exec(s)[1], bits = s.split('--' + bound);
  const part = (p) => Buffer.from(p.slice(p.indexOf('\r\n\r\n') + 4).replace(/\s+/g, ''), 'base64');
  return { head: bits[0], text: part(bits[1]).toString('utf8'), name: /filename="([^"]+)"/.exec(bits[2])[1], file: part(bits[2]) };
}

// Made-up people, the way the payroll export gives them. As of December 2, 2026.
const LIST = [
  'Name - Last\tName - First\tDepartment Desc\tHire Date\tNew Hire Date\tTermination Date',
  'Okafor\tDana\tICU\t10/19/2026\t\t',
  'Shah\tPriya\tICU\t11/9/2026\t\t',
  'Nguyen\tTom\tPharmacy\t5/18/2026\t\t',
  'Wells\tJordan\tPharmacy\t10/26/2026\t\t11/18/2026',
  'De La Cruz\tMaria\tEmergency\t1/5/2024\t11/23/2026\t',
  'Park\tKim\tStep-Down 1 & 2\t10/5/2026\t\t',
].join('\n');

(async () => {
  const browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 860 }, acceptDownloads: true });
  const page = await ctx.newPage();
  const errors = []; page.on('pageerror', e => errors.push(String(e)));
  const wire = []; page.on('request', r => wire.push(r.method() + ' ' + r.url()));
  page.on('dialog', d => d.accept());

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
  ok('the art route knows the hourglass', (await page.request.get(`${SITE}/?d=${door}&a=glass`)).headers()['content-type'] === 'image/webp');
  wire.length = 0;

  // --- a list goes in
  await page.fill('#asof', '2026-12-02');
  await page.fill('#me', 'Alex Rivera'); await page.fill('#org', 'Mercy General Hospital');
  await page.fill('#t', LIST); await page.click('#merge');
  const names = () => page.$$eval('#roster tbody th', l => l.map(x => x.firstChild.textContent));
  ok('six people, grouped by department', (await names()).length === 6 && (await page.$$eval('.team h2', l => l.map(x => x.textContent))).join() === 'Emergency,ICU,Pharmacy,Step-Down 1 & 2', await names());
  ok('payroll names are put the right way round', (await names()).includes('Maria De La Cruz') && (await names()).includes('Dana Okafor'), await names());
  ok('what is past due and due soon is counted', (await page.locator('.box.over').count()) === 7 && (await page.locator('.box.soon').count()) === 2, [await page.locator('.box.over').count(), await page.locator('.box.soon').count()]);
  ok('a rehire is marked and counts from the new date', (await page.locator('tr:has-text("Maria De La Cruz") .tag').textContent()) === 'Rehire' && (await page.locator('tr:has-text("Maria De La Cruz") td').first().textContent()) === 'Nov 23, 2026');
  ok('someone who has left owes nothing', (await page.locator('tr:has-text("Jordan Wells") .box.closed').count()) === 6);
  await page.fill('#t', LIST.replace('11/9/2026\t\t', '11/9/2026\t\t12/1/2026')); await page.click('#merge');
  ok('the same list again adds nobody, and picks up a termination', (await names()).length === 6 && (await page.locator('tr:has-text("Priya Shah") .tag.gone').count()) === 1, await page.textContent('#said'));
  await page.locator('tr:has-text("Priya Shah") .mini').first().click({ force: true });
  ok('a termination can be undone by hand', (await page.locator('tr:has-text("Priya Shah") .tag.gone').count()) === 0);

  // --- a form comes in
  await page.locator('tr:has-text("Dana Okafor") .box').first().click();
  ok('a click marks it received today', (await page.locator('tr:has-text("Dana Okafor") .box').first().getAttribute('class')).includes('done') && (await page.locator('.box.over').count()) === 6);

  // --- one manager, several departments
  await page.click('#assign summary');
  await page.fill('#w', 'Manager\tEmail\tDepartment\nLee, Sam\tsam.lee@example.org\tICU\n\t\tstep-down 1& 2\n\t\tNICU');
  await page.click('#set');
  const heads = () => page.$$eval('.team', l => l.map(t => t.querySelector('h2').textContent + ': ' + Array.from(t.querySelectorAll('h3')).map(x => x.textContent).join('+')));
  ok('a pasted list gives one manager several departments', (await heads()).join(' | ') === 'Sam Lee: ICU+Step-Down 1 & 2 | Emergency:  | Pharmacy: ', await heads());
  ok('a department that is not on the roster is said, and who has nobody', /Not on the roster[^\n]*NICU/.test(await page.textContent('#said')) && /Still with nobody: Emergency, Pharmacy/.test(await page.textContent('#said')), await page.textContent('#said'));
  await page.screenshot({ path: out + '/checkins.png' });

  // --- the workbook is the memory
  let [dl] = await Promise.all([page.waitForEvent('download'), page.click('#save')]);
  const saved = out + '/' + dl.suggestedFilename(); await dl.saveAs(saved);
  const book = unzip(fs.readFileSync(saved)), wb = book['xl/workbook.xml'];
  ok('the workbook has a summary, the record, and a tab per department', ['Summary', 'Roster', 'Setup', 'Emergency', 'ICU', 'Pharmacy', 'Step-Down 1 &amp; 2'].every(n => wb.includes(`name="${n}"`)), wb);
  ok('nothing was asked of the network to make it', wire.length === 0, wire);

  const again = await ctx.newPage(); again.on('pageerror', e => errors.push(String(e))); again.on('dialog', d => d.accept());
  await again.goto(`${SITE}/?d=${door}&checkins`); await again.fill('#asof', '2026-12-02');
  await again.setInputFiles('#file', saved); await again.waitForSelector('.team');
  const snap = (p) => p.$$eval('#roster tbody tr', l => l.map(x => x.textContent).join('|'));
  ok('opened again, the roster is exactly as it was left', (await snap(again)) === (await snap(page)), [await snap(again), await snap(page)]);
  ok('with who it goes to and who you are', (await again.inputValue('.team:has(h3:text-is("ICU")) input[type=email]')) === 'sam.lee@example.org' && (await again.$$eval('.team:has(h3:text-is("ICU")) h3', l => l.length)) === 2 && (await again.inputValue('#me')) === 'Alex Rivera' && (await again.inputValue('#org')) === 'Mercy General Hospital');

  // --- as Excel would hand it back: re-saved by another program, with a date typed into the record
  let resaved = null;
  try {
    resaved = out + '/resaved.xlsx';
    execFileSync('python3', ['-I', '-c', `
import sys, datetime, openpyxl
wb = openpyxl.load_workbook(sys.argv[1]); ws = wb['Roster']
head = [c.value for c in ws[4]]
for row in ws.iter_rows(min_row=5):
    if row[0].value == 'Tom Nguyen': row[head.index('60-day check-in')].value = datetime.datetime(2026, 7, 20)
wb.save(sys.argv[2])`, saved, resaved]);
  } catch (e) { resaved = null; console.log('  skip  (no python3 with openpyxl to re-save the workbook)'); }
  if (resaved) {
    await again.setInputFiles('#file', resaved); await again.waitForFunction(() => /resaved/.test(document.getElementById('fname').textContent));
    ok('a workbook re-saved by another program opens the same', (await again.$$eval('#roster tbody th', l => l.length)) === 6 && (await again.locator('tr:has-text("Dana Okafor") .box.done').count()) === 1);
    ok('a date typed under a check-in in the Roster tab counts as received', (await again.locator('tr:has-text("Tom Nguyen") .box.done').count()) === 1 && (await again.locator('tr:has-text("Tom Nguyen") .box.done').textContent()).includes('Jul 20'));
  }

  // --- drafts for Outlook
  [dl] = await Promise.all([page.waitForEvent('download'), page.locator('.team:has(h3:text-is("ICU")) .draft').click()]);
  const icuPath = out + '/' + dl.suggestedFilename(); await dl.saveAs(icuPath);
  const icu = mail(fs.readFileSync(icuPath));
  ok('a manager gets one unsent message for all their departments', dl.suggestedFilename() === 'Check-ins - Sam Lee.eml' && /^X-Unsent: 1\r\n/.test(icu.head) && icu.head.includes('To: "Sam Lee" <sam.lee@example.org>'), icu.head);
  ok('with the subject and words that fit where the team stands', /Subject: Action needed: 1 new hire check-in past due/.test(icu.head) && icu.text.startsWith('Hi Sam,') && icu.text.includes('Kim Park (Step-Down 1 & 2): 30-day check-in, was due Nov 4') && icu.text.includes('Priya Shah (ICU): 30-day check-in, due Dec 9') && icu.text.includes('Alex Rivera\r\nMercy General Hospital'), [icu.head, icu.text]);
  const att = unzip(icu.file), attAll = Object.values(att).join('\n');
  ok('the attachment is their departments alone, a tab each', icu.name === 'New hire check-ins - Sam Lee.xlsx' && (att['xl/workbook.xml'].match(/<sheet /g) || []).length === 2 && attAll.includes('Dana Okafor') && attAll.includes('Kim Park') && !attAll.includes('Tom Nguyen') && !attAll.includes('Maria De La Cruz') && !attAll.includes('sam.lee@'), icu.name);
  const got = []; const seen = (d) => got.push(d); page.on('download', seen);
  await page.click('#all'); await page.waitForTimeout(2200); page.off('download', seen);
  ok('every manager can be drafted at once', got.map(d => d.suggestedFilename()).sort().join() === 'Check-ins - Emergency.eml,Check-ins - Pharmacy.eml,Check-ins - Sam Lee.eml', got.map(d => d.suggestedFilename()));
  const pharmPath = out + '/pharm.eml'; await got.find(d => /Pharmacy/.test(d.suggestedFilename())).saveAs(pharmPath);
  const pharm = mail(fs.readFileSync(pharmPath));
  ok('a team behind gets the nudge, with no address when none is known', /Subject: Action needed: 5 new hire check-ins past due/.test(pharm.head) && !/\r\nTo:/.test(pharm.head) && pharm.text.includes('Tom Nguyen: 30-day check-in, was due Jun 17 (168 days ago)') && pharm.text.includes('Jordan Wells: terminated Nov 18'), [pharm.head, pharm.text]);
  [dl] = await Promise.all([page.waitForEvent('download'), page.click('#lead')]);
  const leadPath = out + '/' + dl.suggestedFilename(); await dl.saveAs(leadPath);
  const lead = mail(fs.readFileSync(leadPath)), leadAll = Object.values(unzip(lead.file)).join('\n');
  ok('the leadership draft carries the report', /Subject: New hire check-in report: Dec 2, 2026/.test(lead.head) && lead.text.includes('items due to date have been received; 6 items are past due. Pharmacy has the most outstanding (5).') && leadAll.includes('By department') && leadAll.includes('By manager') && leadAll.includes('Tom Nguyen'), lead.text);
  await page.evaluate(() => { window.print = () => { window.__printed = document.getElementById('report').innerHTML; }; });
  await page.click('#print');
  const printed = await page.evaluate(() => window.__printed);
  ok('the report can be printed', /New Hire Check-in &amp; Evaluation Report/.test(printed) && /Past due/.test(printed) && /Tom Nguyen/.test(printed));

  // --- the phone's own workbook, to move over from it
  if (phoneBook) {
    await again.setInputFiles('#file', phoneBook); await again.waitForFunction((n) => document.getElementById('fname').textContent.indexOf(n) === 0, phoneBook.split('/').pop());
    const depts = await again.$$eval('.team h3', l => l.map(x => x.textContent));
    ok('a tracker workbook the phone wrote opens too', depts.includes('ICU') && depts.includes('Pharmacy') && (await again.locator('.box.done').count()) > 5 && (await again.locator('.tag.gone').count()) > 0, depts);
    ok('with who each department goes to', (await again.inputValue('.team:has(h3:text-is("ICU")) input[type=email]')) === 'sam.lee@mercygeneral.org' && (await again.inputValue('#me')) === 'Alex Rivera');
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
