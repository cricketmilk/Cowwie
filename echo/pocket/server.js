#!/usr/bin/env node
// The same room as echo-room/echo-core.php, held in memory, for a Raspberry Pi
// (or for trying the page on your own computer). Node built-ins only.
//
//   node pocket/server.js            http://localhost:8040, and this computer's address on the network
//   PORT=80 node pocket/server.js    on the device
//
// Every address that is not the API answers with the page, so once the device
// is its own Wi-Fi network and its DNS points every name here, whatever a phone
// asks for first is the room. A request that arrives under some other site's
// name (a phone checking whether it is online) is sent to the room's own
// address first, so the phone's "sign in to network" sheet opens on it.
//
// Started in a terminal, it prints the addresses to hand out, a code to scan,
// and takes a few words typed at it: wipe, close, open, name ..., note ..., who, quit.
'use strict';
const http = require('http');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const cfg = {
  open: process.env.ECHO_OPEN !== '0',
  max: 40,
  ttl: Math.max(1, Number(process.env.ECHO_TTL_MIN) || 45) * 60,
  len: 200,
  gap: Number(process.env.ECHO_GAP_MS) || 3000,
  burst: 8,
  burstWindow: 20000,
  presence: 30000,
  tag: process.env.ECHO_TAG || 'SPEQI FREQI',
  note: process.env.ECHO_NOTE || '',
};
// The creatures on the page's avatar sheet, in its order.
const WORDS = ['CAT', 'GHOST', 'RAVEN', 'GOAT', 'FROG', 'BUNNY', 'SKULL', 'MOTH', 'SNAKE', 'DRAGON', 'OWL', 'SPIDER'];

const st = { k: crypto.randomBytes(16).toString('hex'), last: 0, m: [], p: new Map(), q: new Map(), r: new Map() };
const mac = (s) => crypto.createHmac('sha256', st.k).update(s).digest();

function handle(who, pick = -1) {
  const h = mac('handle:' + who);
  // The creature is the visitor's own choice where they made one; the number is always drawn for them.
  return (pick >= 0 && pick < WORDS.length ? WORDS[pick] : WORDS[h[0] % WORDS.length]) + '_' + String(h[1] % 100).padStart(2, '0');
}

function clean(s) {
  if (typeof s !== 'string' || s.length > 4096) return '';
  s = s.replace(/<\/?[a-z!][^>]*>?/giu, '')
    .replace(/[\p{Cc}‪-‮⁦-⁩]+/gu, ' ')
    .replace(/(\p{M}{3})\p{M}+/gu, '$1')
    .replace(/\s+/gu, ' ').trim();
  return Array.from(s).slice(0, cfg.len).join('').trim();
}

// Returns [status, body]. Line for line the same decisions as echo_room_request() in PHP.
function room(method, query, raw, ctype, ip) {
  const post = method === 'POST';
  if (!post && method !== 'GET') return [405, { error: 'method' }];
  let tok = '', text = '', pick = -1;
  if (post) {
    if (!/^application\/json/i.test(ctype || '')) return [415, { error: 'type' }];
    if (raw.length > 4096) return [413, { error: 'size' }];
    let body;
    try { body = JSON.parse(raw); } catch { body = null; }
    if (!body || typeof body !== 'object') return [400, { error: 'json' }];
    tok = body.s;
    pick = body.a;
    text = clean(body.m);
    if (text === '') return [400, { error: 'empty' }];
    if (!cfg.open) return [403, { error: 'closed' }];
  } else {
    tok = query.get('s');
    pick = query.get('a');
  }
  if (typeof tok !== 'string' || !/^[a-f0-9]{32}$/.test(tok)) tok = '';
  const sinceRaw = query.get('since') || '';
  const since = !post && /^[0-9]{1,15}$/.test(sinceRaw) ? Number(sinceRaw) : 0;

  const now = Date.now();
  const iph = 'i' + mac('ip:' + ip).toString('hex').slice(0, 16);
  const who = tok ? 's' + mac('tok:' + tok).toString('hex').slice(0, 16) : iph;
  // Which of the twelve creatures they chose, counted from 0; failing that, who they chose to be before.
  pick = (Number.isInteger(pick) || (typeof pick === 'string' && /^[0-9]{1,2}$/.test(pick))) && Number(pick) >= 0 && Number(pick) < 12 ? Number(pick) : -1;
  if (pick < 0 && st.p.has(who) && st.p.get(who)[2] >= 0) pick = st.p.get(who)[2];
  const you = handle(who, pick);

  st.m = st.m.filter((m) => m.t > now - cfg.ttl * 1000);
  let fromIp = 0;
  for (const [k, p] of st.p) {
    if (p[0] < now - cfg.presence) st.p.delete(k);
    else if (p[1] === iph) fromIp++;
  }
  for (const [k, t] of st.q) if (t < now - cfg.gap) st.q.delete(k);
  for (const [k, stamps] of st.r) {
    const live = stamps.filter((t) => t > now - cfg.burstWindow);
    if (live.length) st.r.set(k, live); else st.r.delete(k);
  }
  if (st.p.has(who) || (st.p.size < 500 && fromIp < 60)) st.p.set(who, [now, iph, pick]);

  if (post) {
    let wait = st.q.has(who) ? st.q.get(who) + cfg.gap - now : 0;
    const stamps = st.r.get(iph) || [];
    if (stamps.length >= cfg.burst) wait = Math.max(wait, stamps[0] + cfg.burstWindow - now);
    if (wait > 0) return [429, { error: 'slow', wait }];
    const id = Math.max(now, st.last + 1);
    st.last = id;
    st.m.push({ id, t: now, h: you, m: text });
    st.m = st.m.slice(-cfg.max);
    st.q.set(who, now);
    stamps.push(now);
    st.r.set(iph, stamps);
    return [200, { ok: true, id }];
  }
  return [200, { now, ttl: cfg.ttl * 1000, open: cfg.open, here: st.p.size, you, tag: cfg.tag, note: cfg.note,
    who: [...st.p].slice(0, 24).map(([k, p]) => handle(k, p[2])), messages: st.m.filter((m) => m.id > since) }];
}

// The page is the plugin's own file: beside this script on the device, or in the repo's echo-room/.
const pagePath = [path.join(__dirname, 'room.php'), path.join(__dirname, '..', 'echo-room', 'room.php')].find((p) => fs.existsSync(p));
if (!pagePath) { console.error('room.php not found beside server.js'); process.exit(1); }
// Its first line is only there to hide the file on a PHP site; the page starts after it.
const page = () => fs.readFileSync(pagePath, 'utf8').replace(/^<\?php[^\n]*\n/, '');

const quiet = { 'Cache-Control': 'no-store, max-age=0', 'X-Robots-Tag': 'noindex, nofollow, noarchive', 'Referrer-Policy': 'no-referrer', 'X-Content-Type-Options': 'nosniff' };

const port = Number(process.env.PORT) || 8040;
// Names this computer may rightly be asked for by. Anything else is a phone looking for another site.
const ours = (host) => /^(localhost|\[[0-9a-f:.]+\]|[0-9.]+|[a-z0-9-]+\.local)$/i.test(host) || host === (process.env.ECHO_HOST || '').toLowerCase();

// Phones whose owner answered "no" at the door: nothing here answers them for ten minutes.
// Not for this computer's own address, which is many people when a proxy or a test stands in front.
const away = new Map();
const AWAY_MS = 10 * 60 * 1000;

const server = http.createServer((req, res) => {
  const url = new URL(req.url, 'http://x');
  const from = String(req.socket.remoteAddress || '').replace(/^::ffff:/, '');
  const local = from === '127.0.0.1' || from === '::1';
  if (!local && away.get(from) > Date.now()) { res.writeHead(404, quiet); return res.end(); }
  if (url.pathname === '/api/echo/bye') {
    if (req.method === 'POST' && !local) {
      if (away.size > 2000) away.clear();
      away.set(from, Date.now() + AWAY_MS);
    }
    req.resume();
    res.writeHead(req.method === 'POST' ? 200 : 404, { ...quiet, 'Content-Type': 'application/json; charset=utf-8' });
    return res.end(req.method === 'POST' ? '{}' : '');
  }
  const host = String(req.headers.host || '').replace(/:\d+$/, '').toLowerCase();
  const here = String(req.socket.localAddress || '').replace(/^::ffff:/, '');
  if (host && !ours(host) && /^[0-9.]+$/.test(here)) {
    res.writeHead(302, { ...quiet, Location: `http://${here}${port === 80 ? '' : ':' + port}/` });
    return res.end();
  }
  if (url.pathname === '/api/echo') {
    let raw = '', over = false;
    req.setEncoding('utf8');
    req.on('data', (c) => { if (raw.length + c.length > 8192) over = true; else raw += c; });
    req.on('end', () => {
      const [status, body] = over ? [413, { error: 'size' }]
        : room(req.method, url.searchParams, raw, req.headers['content-type'], req.socket.remoteAddress || '');
      res.writeHead(status, { ...quiet, 'Content-Type': 'application/json; charset=utf-8' });
      res.end(JSON.stringify(body));
    });
    return;
  }
  const nonce = crypto.randomBytes(18).toString('base64');
  const html = page().replace('<style>', `<style nonce="${nonce}">`).replace('<script>', `<script nonce="${nonce}">`);
  res.writeHead(200, {
    ...quiet, 'Content-Type': 'text/html; charset=utf-8', 'X-Frame-Options': 'DENY',
    'Content-Security-Policy': `default-src 'none'; script-src 'nonce-${nonce}'; style-src 'nonce-${nonce}'; img-src data:; font-src data:; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'`,
  });
  res.end(req.method === 'HEAD' ? undefined : html);
});

// This computer's addresses on the networks it is joined to: what a phone beside it can reach.
function addresses() {
  const out = [];
  for (const list of Object.values(require('os').networkInterfaces())) {
    for (const a of list || []) if (a.family === 'IPv4' && !a.internal) out.push(`http://${a.address}${port === 80 ? '' : ':' + port}`);
  }
  return out;
}

// The address as a code to scan, drawn with blocks: light on dark, as a terminal usually is.
function code(text) {
  const lib = [path.join(__dirname, 'qrcode.js'), path.join(__dirname, '..', 'echo-room', 'qrcode.js')].find((p) => fs.existsSync(p));
  if (!lib) return '';
  const qr = require(lib)(0, 'M');
  qr.addData(text);
  qr.make();
  const n = qr.getModuleCount(), dark = (r, c) => r >= 0 && c >= 0 && r < n && c < n && qr.isDark(r, c);
  let out = '';
  for (let r = -2; r < n + 2; r += 2) {
    out += '  ';
    for (let c = -2; c < n + 2; c++) out += dark(r, c) ? (dark(r + 1, c) ? ' ' : '\u2584') : (dark(r + 1, c) ? '\u2580' : '\u2588');
    out += '\n';
  }
  return out;
}

server.listen(port, () => {
  const near = addresses();
  console.log(`${cfg.tag} is up. Messages last ${cfg.ttl / 60} min. On this computer: http://localhost:${port}`);
  if (!near.length) console.log('This computer is on no network, so only it can reach the room.');
  else console.log('For phones on the same network:\n  ' + near.join('\n  '));
  const show = process.stdout.isTTY || process.env.ECHO_CODE === '1';
  // Where the Wi-Fi is this computer's own and has a password, the code to hand out is the one
  // that joins it: a phone's camera reads it, joins, and the sign-in sheet opens the room.
  const wifi = process.env.ECHO_WIFI_NAME, esc = (s) => String(s).replace(/([\\;,:"])/g, '\\$1');
  if (wifi && show) {
    console.log(`\nScan to join the Wi-Fi "${wifi}" (password: ${process.env.ECHO_WIFI_PASS || 'none'}). The room should then open by itself:\n`);
    console.log(code(`WIFI:T:${process.env.ECHO_WIFI_PASS ? 'WPA' : 'nopass'};S:${esc(wifi)};P:${esc(process.env.ECHO_WIFI_PASS || '')};;`));
    console.log('Already on the Wi-Fi? Scan this, or type the address above:\n');
  }
  if (near.length && show) console.log('\n' + code(near.find((a) => a.includes('//192.168.137.')) || near[0]));
});
server.on('error', (e) => {
  console.error(e.code === 'EADDRINUSE' ? `Something else on this computer is already using port ${port}. Close it, or start with another PORT.`
    : e.code === 'EACCES' ? `Port ${port} needs administrator rights.` : String(e));
  process.exit(1);
});

// Where this device is the network (a rooted phone's hotspot), it can also be the network's
// name service: every name a guest's phone asks for is answered with this device's own address,
// which is what makes the room open by itself. ECHO_DNS_PORT=5353 ECHO_DNS_ADDR=192.168.43.1
function answer(q, addr) {
  if (q.length < 17 || (q[2] & 0x80)) return null;                 // too short, or itself an answer
  let end = 12;
  while (end < q.length && q[end] !== 0) end += q[end] + 1;        // walk the name's labels
  end += 5;                                                        // its closing zero, type and class
  if (end > q.length || q.readUInt16BE(4) !== 1) return null;
  const isA = q.readUInt16BE(end - 4) === 1 && q.readUInt16BE(end - 2) === 1;
  const head = Buffer.from(q.subarray(0, 12));
  head[2] = 0x84 | (q[2] & 0x01); head[3] = 0;                     // an answer, from the authority, no error
  head.writeUInt16BE(isA ? 1 : 0, 6); head.writeUInt16BE(0, 8); head.writeUInt16BE(0, 10);
  const parts = [head, q.subarray(12, end)];
  // The asked name again (by pointer), an address, kept for no time at all.
  if (isA) parts.push(Buffer.from([0xc0, 0x0c, 0, 1, 0, 1, 0, 0, 0, 0, 0, 4, ...addr.split('.').map(Number)]));
  return Buffer.concat(parts);
}
if (process.env.ECHO_DNS_PORT) {
  const addr = process.env.ECHO_DNS_ADDR || '';
  if (!/^(\d{1,3}\.){3}\d{1,3}$/.test(addr)) { console.error('ECHO_DNS_ADDR must be this device\'s address on its own network'); process.exit(1); }
  const dns = require('dgram').createSocket('udp4');
  dns.on('message', (q, from) => { let a = null; try { a = answer(q, addr); } catch {} if (a) dns.send(a, from.port, from.address); });
  dns.on('error', (e) => { console.error('name service: ' + e.message); process.exit(1); });
  dns.bind(Number(process.env.ECHO_DNS_PORT), () => console.log(`Answering every name with ${addr}`));
}

// The host's hand on the room, from the terminal it was started in.
if (process.stdin.isTTY || process.env.ECHO_CONSOLE === '1') {
  const rl = require('readline').createInterface({ input: process.stdin });
  console.log('Type: wipe | close | open | name NEW NAME | note OPENING LINE | who | quit');
  rl.on('line', (line) => {
    const [word, ...rest] = line.trim().split(/\s+/);
    const text = rest.join(' ');
    if (word === 'wipe') { st.m = []; console.log('every message is gone'); }
    else if (word === 'close' || word === 'open') { cfg.open = word === 'open'; console.log(cfg.open ? 'taking messages' : 'closed to new messages'); }
    else if (word === 'name' && text) { cfg.tag = text.toUpperCase().slice(0, 24); console.log('now called ' + cfg.tag); }
    else if (word === 'note') { cfg.note = text.slice(0, 120); console.log(cfg.note ? 'opening line set' : 'opening line removed'); }
    else if (word === 'who') console.log(`${st.p.size} here, ${st.m.length} messages`);
    else if (word === 'quit') { console.log('gone'); process.exit(0); }
    else if (word) console.log('wipe | close | open | name NEW NAME | note OPENING LINE | who | quit');
  });
}
