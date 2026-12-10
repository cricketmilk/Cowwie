// The list screen, in Chromium, against the local site.
//
// Drops a made-up adverse action list (a workbook with a title above its header and birth dates
// as real dates) and a made-up employee list (comma separated, a different layout), and checks who
// is and is not flagged, that the columns can be chosen by hand, and that nothing left the browser.
//
// usage: node e2e-screen.js <door> <dir for output>   (site at http://127.0.0.1:8088)
const { chromium } = require('playwright');
const fs = require('fs');
const { execFileSync } = require('child_process');
const SITE = 'http://127.0.0.1:8088';
const [door, out] = process.argv.slice(2);
let fails = 0; const ok = (name, cond, extra) => { console.log((cond ? '  ok   ' : '  FAIL ') + name + (cond ? '' : '  ' + JSON.stringify(extra))); if (!cond) fails++; };

(async () => {
  const list = out + '/adverse.xlsx';
  execFileSync('python3', ['-I', '-c', `
import sys, datetime, openpyxl
wb = openpyxl.Workbook(); ws = wb.active
ws.append(['State Adverse Actions List']); ws.append(['Run 12/01/2026']); ws.append([])
ws.append(['Last Name', 'First Name', 'Middle', 'Date of Birth', 'Finding', 'Finding Date', 'Note'])
D = datetime.datetime
for r in [('OKAFOR', 'DANA', 'M', D(1990, 3, 14), 'Neglect', D(2021, 5, 1), 'ssn 123-45-6789'),
          ('SHAH', 'PRIYA', '', D(1985, 1, 2), 'Abuse', D(2019, 2, 2), ''),
          ('NGUYEN', 'THOMAS', '', D(1979, 7, 7), 'Misappropriation', D(2018, 8, 8), ''),
          ('DE LA CRUZ', 'MARIA', '', None, 'Neglect', D(2020, 1, 1), ''),
          ('WELLS-BARNES', 'JORDAN', '', None, 'Abuse', D(2022, 1, 1), ''),
          ('PARKE', 'KIM', '', None, 'Neglect', D(2022, 1, 1), ''),
          ('QUINN', 'RACHEL', '', None, 'Neglect', D(2022, 1, 1), ''),
          ('SMITH', 'JOHN', '', D(1970, 1, 1), 'Abuse', D(2015, 1, 1), ''),
          ('NOBODY', 'HERE', '', D(1960, 1, 1), 'Abuse', D(2015, 1, 1), '')]:
    ws.append(list(r))
wb.save(sys.argv[1])`, list]);
  const staff = ['Employee Name,Birthday,Dept', '"Okafor, Dana",3/14/1990,Nursing', '"Shah, Priya",6/30/1991,Dietary', '"Nguyen, Tom",07/07/1979,Maintenance', '"de la Cruz, María",,Nursing',
    '"Wells, Jordan",,Therapy', '"Park, Kim",,Nursing', '"Quinn, Rory",,Admin', '"Lee, Sam",2/2/1980,Admin', '"Smith, Jane",,Nursing'].join('\r\n');

  const browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: { width: 1320, height: 900 } });
  await ctx.grantPermissions(['clipboard-read', 'clipboard-write'], { origin: SITE });
  const page = await ctx.newPage();
  const errors = []; page.on('pageerror', e => errors.push(String(e)));
  const res = await page.request.get(`${SITE}/?d=${door}&screen`);
  const csp = res.headers()['content-security-policy'] || '';
  ok('the page is forbidden to connect to anything', /connect-src 'none'/.test(csp) && /default-src 'none'/.test(csp), csp);
  await page.goto(`${SITE}/?d=${door}&screen`);
  const wire = []; page.on('request', r => wire.push(r.method() + ' ' + r.url()));
  ok('the page says which version it is', /^screen · \d+\.\d+\.\d+$/.test(await page.textContent('#ver')));

  await page.setInputFiles('#A input', list);
  await page.waitForSelector('#A select');
  ok('the header is found under the title, and the columns with it', (await page.inputValue('#A-last')) === '0' && (await page.inputValue('#A-first')) === '1' && (await page.inputValue('#A-dob')) === '3' && /Read as: OKAFOR, DANA \(born 1990-03-14\)/.test(await page.textContent('#A .peek')), await page.textContent('#A .peek'));
  await page.setInputFiles('#B input', { name: 'active.csv', mimeType: 'text/csv', buffer: Buffer.from(staff) });
  await page.waitForSelector('#out table');
  ok('a whole name in one column is split at the comma', (await page.inputValue('#B-full')) === '0' && (await page.inputValue('#B-dob')) === '1' && /Read as: Okafor, Dana \(born 1990-03-14\)/.test(await page.textContent('#B .peek')), await page.textContent('#B .peek'));
  const rows = () => page.$$eval('#out tbody tr', l => l.map(r => Array.from(r.cells).map(c => c.textContent)));
  let r = await rows(); const why = (who) => (r.find(x => x[0] === who) || [])[2];
  ok('same name and birth date comes first', r[0][0] === 'Okafor, Dana' && r[0][2] === 'Same name and birth date', r[0]);
  ok('same name with a different birth date is shown and says so', why('Shah, Priya') === 'Same name, different birth date', why('Shah, Priya'));
  ok('a short form of a first name with the same birth date is strong', why('Nguyen, Tom') === 'Same last name and birth date', why('Nguyen, Tom'));
  ok('accents, spaces and letter case do not hide a name', why('de la Cruz, María') === 'Same name', why('de la Cruz, María'));
  ok('half of a hyphenated last name is caught', why('Wells, Jordan') === 'Same first name, shares part of the last name', why('Wells, Jordan'));
  ok('a last name one letter off is caught', why('Park, Kim') === 'Same first name, last name one letter off', why('Park, Kim'));
  ok('same last name and first initial is the weakest kind', why('Quinn, Rory') === 'Same last name and first initial', why('Quinn, Rory'));
  ok('and someone who is not on the list is not shown', why('Smith, Jane') === 'Same last name and first initial' && !r.some(x => /Lee, Sam/.test(x[0])) && /8 of 9 employees/.test(await page.textContent('#sum')), await page.textContent('#sum'));
  ok('a Social Security number in the list is masked', (await page.textContent('#out')).includes('***-**-6789') && !(await page.textContent('#out')).includes('123-45-6789'));
  await page.uncheck('#weak'); r = await rows();
  ok('the weakest kind can be left out', !r.some(x => x[0] === 'Quinn, Rory') && /6 of 9/.test(await page.textContent('#sum')));
  await page.selectOption('#B-dob', '-1'); r = await rows();
  ok('with the birth date column set aside, names alone decide', why('Shah, Priya') === 'Same name' && why('Okafor, Dana') === 'Same name', [why('Shah, Priya')]);
  await page.click('#copy');
  const clip = await page.evaluate(() => navigator.clipboard.readText());
  ok('Copy results gives rows to paste into Excel', clip.split('\n')[0].split('\t').length === 6 && clip.includes('Okafor, Dana\t') && clip.includes('OKAFOR, DANA'), clip.slice(0, 200));
  await page.setInputFiles('#B input', { name: 'old.xls', mimeType: 'application/vnd.ms-excel', buffer: Buffer.from([0xD0, 0xCF, 0x11, 0xE0, 1, 2, 3, 4]) });
  await page.waitForFunction(() => /older Excel format/.test(document.getElementById('said').textContent));
  ok('an old .xls is named for what it is', (await page.$$('#out table')).length === 0);
  await page.setInputFiles('#B input', { name: 'export.xls', mimeType: 'application/vnd.ms-excel', buffer: Buffer.from('<html><body><table><tr><th>First</th><th>Last</th></tr><tr><td>Dana</td><td>Okafor</td></tr></table></body></html>') });
  await page.waitForSelector('#out table'); r = await rows();
  ok('a web export saved as .xls is read as the table it is', r.length === 1 && r[0][0] === 'Okafor, Dana' && r[0][2] === 'Same name', r);
  // --- the letter
  await page.click('#l-make');
  ok('the letter is not made without a name', /Type your name/.test(await page.textContent('#said')));
  for (const [k, v] of Object.entries({ name: 'Alex Rivera', title: 'HR Generalist', org: 'Mercy General Hospital', phone: '318-555-0100', fax: '318-555-0101', email: 'alex.rivera@example.org' })) await page.fill('#l-' + k, v);
  await page.fill('#l-date', '2026-12-10'); await page.fill('#l-a', '2026-12-01'); await page.fill('#l-b', '2026-12-09');
  const [dl] = await Promise.all([page.waitForEvent('download'), page.click('#l-make')]); await dl.saveAs(out + '/letter.docx');
  const doc = execFileSync('unzip', ['-p', out + '/letter.docx', 'word/document.xml']).toString().replace(/<[^>]+>/g, '|');
  ok('the letter carries the date, who signs it and both lists\u2019 dates', dl.suggestedFilename() === 'DSW Check 2026-12-10.docx' && doc.includes('December 10, 2026') && doc.includes('DSW Check') && doc.includes('I, Alex Rivera, have gone through the Louisiana State Adverse Action list provided by the Louisiana Department of Health') && doc.includes('active employees at Mercy General Hospital.') &&
    doc.includes('Adverse Action list as of December 1, 2026') && doc.includes('List of active Mercy General employees as of December 9, 2026') && doc.includes('List of Mercy General employees verified via social security number') && doc.includes('Any ineligible person(s) identified from this search') && doc.includes('Alex Rivera | HR Generalist') && doc.includes('318-555-0100 | 318-555-0101 | alex.rivera@example.org'), doc.slice(0, 400));
  ok('with room at the top for letterhead', /w:pgMar w:top="3600"/.test(execFileSync('unzip', ['-p', out + '/letter.docx', 'word/document.xml']).toString()));
  await page.screenshot({ path: out + '/screen.png', fullPage: true });
  ok('nothing is kept in the browser unless asked', await page.evaluate(() => localStorage.length === 0 && sessionStorage.length === 0));
  await page.check('#l-keep');
  const kept = await page.evaluate(() => Object.values(localStorage).join(''));
  ok('asked, only who signs the letter is remembered', kept.includes('Alex Rivera') && !/Okafor|OKAFOR|1990/.test(kept) && await page.evaluate(() => localStorage.length === 1), kept);
  const asked = wire.slice();
  await page.reload(); ok('and is there on the next visit', (await page.inputValue('#l-name')) === 'Alex Rivera' && await page.isChecked('#l-keep'));
  await page.uncheck('#l-keep'); ok('until it is unticked', await page.evaluate(() => localStorage.length === 0));
  ok('no request was made at any point', asked.length === 0, asked);
  ok('no page errors', errors.length === 0, errors);
  await browser.close();
  console.log(fails ? `\n${fails} FAILED` : '\nall passed'); process.exit(fails ? 1 : 0);
})();
