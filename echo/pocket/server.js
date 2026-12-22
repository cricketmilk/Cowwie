#!/usr/bin/env node
// The same room as echo-room/echo-core.php, held in memory, for a Raspberry Pi
// (or for trying the page on your own computer). Node built-ins only.
//
//   node pocket/server.js            http://localhost:8040
//   PORT=80 node pocket/server.js    on the device
//
// Every address that is not the API answers with the page, so once the device
// is its own Wi-Fi network and its DNS points every name here, whatever a phone
// asks for first is the room.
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
  tag: process.env.ECHO_TAG || 'MIDNIGHT LINK',
  note: process.env.ECHO_NOTE || '',
};
// The creatures on the page's avatar sheet, in its order.
const WORDS = ['CAT', 'GHOST', 'RAVEN', 'GOAT', 'FROG', 'BUNNY', 'SKULL', 'MOTH', 'SNAKE', 'DRAGON', 'OWL', 'SPIDER'];

const st = { k: crypto.randomBytes(16).toString('hex'), last: 0, m: [], p: new Map(), q: new Map(), r: new Map() };
const mac = (s) => crypto.createHmac('sha256', st.k).update(s).digest();

function handle(who) {
  const h = mac('handle:' + who);
  return WORDS[h[0] % WORDS.length] + '_' + String(h[1] % 100).padStart(2, '0');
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
  let tok = '', text = '';
  if (post) {
    if (!/^application\/json/i.test(ctype || '')) return [415, { error: 'type' }];
    if (raw.length > 4096) return [413, { error: 'size' }];
    let body;
    try { body = JSON.parse(raw); } catch { body = null; }
    if (!body || typeof body !== 'object') return [400, { error: 'json' }];
    tok = body.s;
    text = clean(body.m);
    if (text === '') return [400, { error: 'empty' }];
    if (!cfg.open) return [403, { error: 'closed' }];
  } else {
    tok = query.get('s');
  }
  if (typeof tok !== 'string' || !/^[a-f0-9]{32}$/.test(tok)) tok = '';
  const sinceRaw = query.get('since') || '';
  const since = !post && /^[0-9]{1,15}$/.test(sinceRaw) ? Number(sinceRaw) : 0;

  const now = Date.now();
  const iph = 'i' + mac('ip:' + ip).toString('hex').slice(0, 16);
  const who = tok ? 's' + mac('tok:' + tok).toString('hex').slice(0, 16) : iph;
  const you = handle(who);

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
  if (st.p.has(who) || (st.p.size < 500 && fromIp < 60)) st.p.set(who, [now, iph]);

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
    who: [...st.p.keys()].slice(0, 24).map(handle), messages: st.m.filter((m) => m.id > since) }];
}

// The page is the plugin's own file: beside this script on the device, or in the repo's echo-room/.
const pagePath = [path.join(__dirname, 'room.php'), path.join(__dirname, '..', 'echo-room', 'room.php')].find((p) => fs.existsSync(p));
if (!pagePath) { console.error('room.php not found beside server.js'); process.exit(1); }
// Its first line is only there to hide the file on a PHP site; the page starts after it.
const page = () => fs.readFileSync(pagePath, 'utf8').replace(/^<\?php[^\n]*\n/, '');

const quiet = { 'Cache-Control': 'no-store, max-age=0', 'X-Robots-Tag': 'noindex, nofollow, noarchive', 'Referrer-Policy': 'no-referrer', 'X-Content-Type-Options': 'nosniff' };

const server = http.createServer((req, res) => {
  const url = new URL(req.url, 'http://x');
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

const port = Number(process.env.PORT) || 8040;
server.listen(port, () => console.log(`echo room on http://localhost:${port}  (messages last ${cfg.ttl / 60} min)`));
