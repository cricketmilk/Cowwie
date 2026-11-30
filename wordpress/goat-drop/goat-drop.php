<?php
/**
 * Plugin Name: Goat Drop
 * Description: A hidden page for pasting a list on one computer and collecting it on a paired phone. The list is encrypted in the browser; this site only ever holds unreadable text, for at most fifteen minutes.
 * Version: 1.1.0
 * Requires PHP: 7.4
 * License: GPL-2.0-or-later
 *
 * How it fits together (the phone side is Professional Goat, checkins/Drop.kt):
 *
 *   register  the phone, holding the setup code from this plugin's settings
 *             screen, records a channel and the SHA-256 of its take-secret.
 *   send      the hidden page encrypts what was pasted (AES-256-GCM, key in the
 *             URL fragment, which browsers never transmit) and posts the
 *             ciphertext to the channel.
 *   take      the phone proves it holds the take-secret, receives whatever is
 *             waiting, and it is deleted here.
 *
 * The page has two ways in. The link carries the channel and key in its
 * fragment. The door, /?d=<six characters>, is short enough to type and asks
 * for the passphrase the phone shows; channel and key are derived from it in
 * the browser (PBKDF2-SHA256), so the same pairing answers to both.
 *
 * Nothing readable is ever stored: no key, no plaintext, no content in logs.
 */

if (!defined('ABSPATH')) {
    exit;
}

const GOAT_DROP_NS = 'goat-drop/v1';
const GOAT_DROP_TTL = 900;            // seconds a ciphertext may wait
const GOAT_DROP_MAX_BYTES = 300000;   // one drop, base64 included
const GOAT_DROP_MAX_WAITING = 5;      // drops waiting on one channel
const GOAT_DROP_MAX_CHANNELS = 5;     // paired phones

// ------------------------------------------------------------------ helpers

function goat_drop_random($length) {
    $alphabet = 'abcdefghjkmnpqrstuvwxyz23456789'; // no look-alikes: read aloud, typed once
    $out = '';
    for ($i = 0; $i < $length; $i++) {
        $out .= $alphabet[random_int(0, strlen($alphabet) - 1)];
    }
    return $out;
}

function goat_drop_slug() {
    $slug = get_option('goat_drop_slug');
    if (!is_string($slug) || strlen($slug) < 20) {
        $slug = goat_drop_random(28);
        update_option('goat_drop_slug', $slug, false);
    }
    return $slug;
}

function goat_drop_code() {
    $code = get_option('goat_drop_code');
    if (!is_string($code) || strlen($code) < 10) {
        $code = goat_drop_random(12);
        update_option('goat_drop_code', $code, false);
    }
    return $code;
}

/** The short address that asks for a passphrase: /?d=<door>. Typed by hand, so it is short. */
function goat_drop_door() {
    $door = get_option('goat_drop_door');
    if (!is_string($door) || strlen($door) < 6) {
        $door = goat_drop_random(6);
        update_option('goat_drop_door', $door, false);
    }
    return $door;
}

/** channel => sha256 hex of its take-secret. */
function goat_drop_channels() {
    $c = get_option('goat_drop_channels');
    return is_array($c) ? $c : array();
}

function goat_drop_valid_token($s, $min, $max) {
    // Length is checked apart from the pattern: a regex repeat count cannot go as high as a drop is long.
    return is_string($s) && strlen($s) >= $min && strlen($s) <= $max && preg_match('/^[A-Za-z0-9_-]+$/D', $s) === 1;
}

/** True while this caller is under [$limit] calls to [$bucket] in ten minutes. Keyed on a hash, never the address itself. */
function goat_drop_allowed($bucket, $limit) {
    $ip = isset($_SERVER['REMOTE_ADDR']) ? (string) $_SERVER['REMOTE_ADDR'] : '';
    $key = 'goat_drop_r_' . substr(hash('sha256', $bucket . '|' . $ip . '|' . wp_salt('nonce')), 0, 32);
    $n = (int) get_transient($key);
    if ($n >= $limit) {
        return false;
    }
    set_transient($key, $n + 1, 600);
    return true;
}

function goat_drop_error($code, $status) {
    return new WP_REST_Response(array('ok' => false, 'error' => $code), $status);
}

function goat_drop_no_store($response) {
    $response->header('Cache-Control', 'no-store');
    return $response;
}

// ---------------------------------------------------------------- lifecycle

register_activation_hook(__FILE__, function () {
    goat_drop_slug();
    goat_drop_code();
    goat_drop_door();
});

register_uninstall_hook(__FILE__, 'goat_drop_uninstall');
function goat_drop_uninstall() {
    foreach (array_keys(goat_drop_channels()) as $channel) {
        delete_transient('goat_drop_q_' . $channel);
    }
    delete_option('goat_drop_slug');
    delete_option('goat_drop_door');
    delete_option('goat_drop_code');
    delete_option('goat_drop_channels');
}

// --------------------------------------------------------------------- REST

add_action('rest_api_init', function () {
    register_rest_route(GOAT_DROP_NS, '/register', array(
        'methods' => 'POST',
        'permission_callback' => '__return_true',
        'callback' => 'goat_drop_register',
    ));
    register_rest_route(GOAT_DROP_NS, '/c/(?P<channel>[A-Za-z0-9_-]{16,64})', array(
        'methods' => 'POST',
        'permission_callback' => '__return_true',
        'callback' => 'goat_drop_send',
    ));
    register_rest_route(GOAT_DROP_NS, '/c/(?P<channel>[A-Za-z0-9_-]{16,64})/check', array(
        'methods' => 'POST',
        'permission_callback' => '__return_true',
        'callback' => 'goat_drop_check',
    ));
    register_rest_route(GOAT_DROP_NS, '/c/(?P<channel>[A-Za-z0-9_-]{16,64})/take', array(
        'methods' => 'POST',
        'permission_callback' => '__return_true',
        'callback' => 'goat_drop_take',
    ));
});

/**
 * Pairs a phone, or re-keys one. Body: {channel, take_hash} plus either
 * {code} (the setup code, first pairing) or {old_channel, old_take} (a phone
 * that is already paired asking for a fresh link).
 */
function goat_drop_register($request) {
    if (!goat_drop_allowed('register', 8)) {
        return goat_drop_no_store(goat_drop_error('slow_down', 429));
    }
    $p = $request->get_json_params();
    $p = is_array($p) ? $p : array();
    $channel = isset($p['channel']) ? $p['channel'] : '';
    $take_hash = isset($p['take_hash']) ? $p['take_hash'] : '';
    if (!goat_drop_valid_token($channel, 16, 64) || !is_string($take_hash) || preg_match('/^[a-f0-9]{64}$/', $take_hash) !== 1) {
        return goat_drop_no_store(goat_drop_error('bad_request', 400));
    }

    $channels = goat_drop_channels();
    $by_code = isset($p['code']) && is_string($p['code'])
        && hash_equals(goat_drop_code(), strtolower(trim($p['code'])));
    $old = isset($p['old_channel']) && is_string($p['old_channel']) ? $p['old_channel'] : '';
    $by_phone = $old !== '' && isset($channels[$old]) && isset($p['old_take']) && is_string($p['old_take'])
        && hash_equals($channels[$old], hash('sha256', $p['old_take']));
    if (!$by_code && !$by_phone) {
        return goat_drop_no_store(goat_drop_error('not_allowed', 403));
    }

    if ($by_phone) {
        unset($channels[$old]);
        delete_transient('goat_drop_q_' . $old);
    }
    $channels[$channel] = $take_hash;
    while (count($channels) > GOAT_DROP_MAX_CHANNELS) {
        $oldest = array_key_first($channels);
        delete_transient('goat_drop_q_' . $oldest);
        unset($channels[$oldest]);
    }
    update_option('goat_drop_channels', $channels, false);
    if ($by_code) {
        // A setup code pairs one phone, once.
        update_option('goat_drop_code', goat_drop_random(12), false);
    }
    return goat_drop_no_store(new WP_REST_Response(array('ok' => true, 'slug' => goat_drop_slug(), 'door' => goat_drop_door()), 200));
}

/**
 * Lets the page tell a mistyped passphrase from a right one before anything is
 * pasted: is this channel paired? Channels are 128 random bits, so the answer
 * helps nobody find one, and each guess at a passphrase costs the guesser a
 * full key derivation and one of a few tries per ten minutes.
 */
function goat_drop_check($request) {
    if (!goat_drop_allowed('check', 12)) {
        return goat_drop_no_store(goat_drop_error('slow_down', 429));
    }
    $channels = goat_drop_channels();
    if (!isset($channels[$request['channel']])) {
        return goat_drop_no_store(goat_drop_error('not_found', 404));
    }
    return goat_drop_no_store(new WP_REST_Response(array('ok' => true), 200));
}

/** The page posts {iv, ct}: both base64url, both meaningless without the key this site never sees. */
function goat_drop_send($request) {
    if (!goat_drop_allowed('send', 40)) {
        return goat_drop_no_store(goat_drop_error('slow_down', 429));
    }
    $channel = $request['channel'];
    $channels = goat_drop_channels();
    if (!isset($channels[$channel])) {
        return goat_drop_no_store(goat_drop_error('not_found', 404));
    }
    if (strlen($request->get_body()) > GOAT_DROP_MAX_BYTES) {
        return goat_drop_no_store(goat_drop_error('too_large', 413));
    }
    $p = $request->get_json_params();
    $iv = is_array($p) && isset($p['iv']) ? $p['iv'] : '';
    $ct = is_array($p) && isset($p['ct']) ? $p['ct'] : '';
    if (!goat_drop_valid_token($iv, 16, 16) || !goat_drop_valid_token($ct, 22, GOAT_DROP_MAX_BYTES)) {
        return goat_drop_no_store(goat_drop_error('bad_request', 400));
    }

    $now = time();
    $queue = get_transient('goat_drop_q_' . $channel);
    $queue = is_array($queue) ? $queue : array();
    $queue = array_values(array_filter($queue, function ($d) use ($now) {
        return isset($d['t']) && $d['t'] > $now - GOAT_DROP_TTL;
    }));
    if (count($queue) >= GOAT_DROP_MAX_WAITING) {
        return goat_drop_no_store(goat_drop_error('queue_full', 429));
    }
    $queue[] = array('iv' => $iv, 'ct' => $ct, 't' => $now);
    set_transient('goat_drop_q_' . $channel, $queue, GOAT_DROP_TTL);
    return goat_drop_no_store(new WP_REST_Response(array('ok' => true, 'waiting' => count($queue)), 200));
}

/** The phone posts {take}. What is waiting is returned once and deleted. */
function goat_drop_take($request) {
    if (!goat_drop_allowed('take', 240)) {
        return goat_drop_no_store(goat_drop_error('slow_down', 429));
    }
    $channel = $request['channel'];
    $channels = goat_drop_channels();
    $p = $request->get_json_params();
    $take = is_array($p) && isset($p['take']) && is_string($p['take']) ? $p['take'] : '';
    // An unknown channel and a wrong secret answer alike, so neither can be probed for.
    $expected = isset($channels[$channel]) ? $channels[$channel] : str_repeat('0', 64);
    if (!hash_equals($expected, hash('sha256', $take)) || !isset($channels[$channel])) {
        return goat_drop_no_store(goat_drop_error('not_allowed', 403));
    }
    $now = time();
    $queue = get_transient('goat_drop_q_' . $channel);
    $queue = is_array($queue) ? $queue : array();
    delete_transient('goat_drop_q_' . $channel);
    $fresh = array_values(array_filter($queue, function ($d) use ($now) {
        return isset($d['t']) && $d['t'] > $now - GOAT_DROP_TTL;
    }));
    return goat_drop_no_store(new WP_REST_Response(array('ok' => true, 'drops' => $fresh), 200));
}

// ----------------------------------------------------------- the paste page

/**
 * The page answers only at /?goat-drop=<slug> (the link) and /?d=<door> (the
 * short address). Those forms need no rewrite rules, so they work whatever
 * the site's permalink settings are. Anything else falls through to WordPress
 * as if this plugin were not here.
 */
add_action('init', function () {
    $by_slug = isset($_GET['goat-drop']) && is_string($_GET['goat-drop']) && hash_equals(goat_drop_slug(), $_GET['goat-drop']);
    $by_door = isset($_GET['d']) && is_string($_GET['d']) && hash_equals(goat_drop_door(), strtolower(trim($_GET['d'])));
    if (!$by_slug && !$by_door) {
        return;
    }
    $nonce = base64_encode(random_bytes(18));
    nocache_headers();
    header('Content-Type: text/html; charset=utf-8');
    header('Cache-Control: no-store, max-age=0');
    header('X-Robots-Tag: noindex, nofollow, noarchive');
    header('Referrer-Policy: no-referrer');
    header('X-Content-Type-Options: nosniff');
    header('X-Frame-Options: DENY');
    header("Content-Security-Policy: default-src 'none'; script-src 'nonce-$nonce'; style-src 'nonce-$nonce'; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'");
    echo goat_drop_page($nonce, esc_url_raw(rest_url(GOAT_DROP_NS . '/c/')), goat_drop_door());
    exit;
}, 0);

function goat_drop_page($nonce, $api, $door) {
    $api_json = wp_json_encode($api);
    $door_json = wp_json_encode($door);
    $max = (int) (GOAT_DROP_MAX_BYTES * 0.7); // plaintext bytes that still fit after encryption and base64
    return <<<HTML
<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex, nofollow, noarchive">
<title>Drop</title>
<style nonce="$nonce">
:root{--bg:#0b0c0e;--card:#15171b;--line:#2a2e35;--ink:#ecebe6;--dim:#9a9a92;--gold:#e0b458;--ok:#7fd6a8;--bad:#e2907f}
*{box-sizing:border-box}
html,body{height:100%}
body{margin:0;background:var(--bg);color:var(--ink);font:15px/1.5 -apple-system,"Segoe UI",Roboto,"Helvetica Neue",Arial,sans-serif;display:flex;align-items:center;justify-content:center;padding:24px}
main{width:100%;max-width:760px}
h1{font-size:22px;margin:0 0 4px;font-weight:650;letter-spacing:-.01em}
p{margin:0;color:var(--dim)}
textarea{display:block;width:100%;height:46vh;min-height:220px;margin:18px 0 12px;padding:14px 16px;background:var(--card);color:var(--ink);border:1px solid var(--line);border-radius:14px;font:13px/1.5 ui-monospace,SFMono-Regular,Menlo,Consolas,monospace;resize:vertical;white-space:pre;overflow:auto;tab-size:16}
textarea:focus{outline:2px solid var(--gold);outline-offset:1px;border-color:transparent}
.row{display:flex;align-items:center;gap:14px;flex-wrap:wrap}
button{appearance:none;border:0;border-radius:999px;background:var(--gold);color:#1a1200;font:600 15px/1 inherit;padding:13px 28px;cursor:pointer}
button:disabled{opacity:.4;cursor:default}
button.ghost{background:transparent;color:var(--dim);border:1px solid var(--line);font-weight:500}
#count{color:var(--dim);font-variant-numeric:tabular-nums}
#status{margin-left:auto;font-weight:600;min-height:1.5em}
#status.ok{color:var(--ok)}#status.bad{color:var(--bad)}
.fine{margin-top:22px;font-size:12px;color:var(--dim);border-top:1px solid var(--line);padding-top:14px}
#gone{text-align:center}
[hidden]{display:none!important}
input[type=text]{display:block;width:100%;margin:18px 0 12px;padding:14px 16px;background:var(--card);color:var(--ink);border:1px solid var(--line);border-radius:14px;font:16px/1.4 ui-monospace,SFMono-Regular,Menlo,Consolas,monospace}
input[type=text]:focus{outline:2px solid var(--gold);outline-offset:1px;border-color:transparent}
.check{color:var(--dim);font-size:13px;display:flex;align-items:center;gap:6px;cursor:pointer}
#ustatus{margin-left:auto;font-weight:600;min-height:1.5em}
#ustatus.ok{color:var(--ok)}#ustatus.bad{color:var(--bad)}
.fine a{color:var(--dim)}
</style></head>
<body>
<main id="unlock" hidden>
  <h1>Drop</h1>
  <p>Type the passphrase shown in the app on your phone.</p>
  <input id="pass" type="text" spellcheck="false" autocomplete="off" autocapitalize="off" autocorrect="off" placeholder="six words, with spaces">
  <div class="row">
    <button id="open" disabled>Unlock</button>
    <label class="check"><input id="keep" type="checkbox"> Remember on this computer</label>
    <span id="ustatus" role="status" aria-live="polite"></span>
  </div>
  <p class="fine">The passphrase is never sent anywhere. It is turned into the encryption key here, in this browser.</p>
</main>
<main id="app" hidden>
  <h1>Drop</h1>
  <p>Paste the rows from your spreadsheet and send. They appear on your phone, ready to review.</p>
  <textarea id="t" spellcheck="false" autocomplete="off" autocapitalize="off" placeholder="Copy the rows in Excel, click here, and press Ctrl+V"></textarea>
  <div class="row">
    <button id="send" disabled>Send to phone</button>
    <button id="clear" class="ghost" type="button">Clear</button>
    <span id="count"></span>
    <span id="status" role="status" aria-live="polite"></span>
  </div>
  <p class="fine">Encrypted on this computer before it leaves, with a key only your phone has. This site can never read it, holds it for at most 15 minutes, and deletes it the moment your phone collects it. <a id="forget" href="#" hidden>Forget this computer</a></p>
</main>
<main id="gone" hidden><h1>Not found</h1><p>There is nothing here.</p></main>
<script nonce="$nonce">
(function () {
  'use strict';
  var API = $api_json, DOOR = $door_json, MAX = $max, ROUNDS = 600000, STORE = 'goat-drop';
  var el = function (id) { return document.getElementById(id); };
  var unlock = el('unlock'), app = el('app'), gone = el('gone');
  var pass = el('pass'), open = el('open'), keep = el('keep'), ustatus = el('ustatus');
  var t = el('t'), send = el('send'), clear = el('clear'), count = el('count'), status = el('status'), forget = el('forget');
  var utf8 = new TextEncoder();

  function fromB64(s) {
    s = s.replace(/-/g, '+').replace(/_/g, '/'); while (s.length % 4) s += '=';
    var b = atob(s), a = new Uint8Array(b.length); for (var i = 0; i < b.length; i++) a[i] = b.charCodeAt(i); return a;
  }
  function toB64(a) {
    var s = ''; for (var i = 0; i < a.length; i += 0x8000) s += String.fromCharCode.apply(null, a.subarray(i, i + 0x8000));
    return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  }
  function say(node, text, cls) { node.textContent = text; node.className = cls || ''; }
  function post(path, body) {
    return fetch(API + path, {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'omit', cache: 'no-store',
      referrerPolicy: 'no-referrer', body: JSON.stringify(body)
    });
  }

  if (!window.crypto || !crypto.subtle) { gone.hidden = false; return; }

  // ------------------------------------------------------------- the paste box
  var channel = null, key = null;
  function rows() { return t.value.split(/\\r?\\n/).filter(function (l) { return l.trim() !== ''; }).length; }
  function refresh() {
    var n = rows();
    count.textContent = n ? n + (n === 1 ? ' row' : ' rows') : '';
    send.disabled = n === 0;
  }
  async function start(ch, keyBytes) {
    channel = ch;
    key = await crypto.subtle.importKey('raw', keyBytes, { name: 'AES-GCM' }, false, ['encrypt']);
    unlock.hidden = true; app.hidden = false; refresh(); t.focus();
  }
  async function go() {
    if (send.disabled) return;
    var bytes = utf8.encode(t.value);
    if (bytes.length > MAX) { say(status, 'That is too much for one send. Send it in two parts.', 'bad'); return; }
    send.disabled = true; say(status, 'Sending…');
    try {
      var iv = crypto.getRandomValues(new Uint8Array(12));
      var ct = await crypto.subtle.encrypt({ name: 'AES-GCM', iv: iv, additionalData: utf8.encode(channel), tagLength: 128 }, key, bytes);
      var res = await post(channel, { iv: toB64(iv), ct: toB64(new Uint8Array(ct)) });
      if (res.ok) {
        var n = rows();
        t.value = ''; refresh();
        say(status, 'Sent ' + n + (n === 1 ? ' row' : ' rows') + '. Open Check-ins on your phone.', 'ok');
      } else if (res.status === 404) {
        say(status, 'This is no longer paired with a phone. Get a new passphrase or link from the app.', 'bad'); refresh();
      } else if (res.status === 429) {
        say(status, 'Too many sends just now. Wait a few minutes, or collect on your phone first.', 'bad'); refresh();
      } else {
        say(status, 'The site refused it (' + res.status + '). Nothing was sent.', 'bad'); refresh();
      }
    } catch (e) {
      say(status, 'Could not reach the site. Nothing was sent.', 'bad'); refresh();
    }
  }
  t.addEventListener('input', function () { say(status, ''); refresh(); });
  t.addEventListener('keydown', function (e) { if ((e.ctrlKey || e.metaKey) && e.key === 'Enter') { e.preventDefault(); go(); } });
  send.addEventListener('click', go);
  clear.addEventListener('click', function () { t.value = ''; say(status, ''); refresh(); t.focus(); });

  // ------------------------------------------------------------ the passphrase
  // Lower case, single spaces: "Apple  River-stone" and "apple river stone" are the same passphrase.
  function tidy(s) { return s.toLowerCase().replace(/[^a-z]+/g, ' ').trim(); }
  // 48 bytes from the passphrase: the first 32 are the key, the last 16 name the channel.
  async function derive(phrase) {
    var base = await crypto.subtle.importKey('raw', utf8.encode(phrase), 'PBKDF2', false, ['deriveBits']);
    var bits = await crypto.subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt: utf8.encode('goat-drop/v1/' + DOOR), iterations: ROUNDS }, base, 384);
    var all = new Uint8Array(bits);
    return { key: all.slice(0, 32), channel: toB64(all.slice(32, 48)) };
  }
  function saved() { try { return localStorage.getItem(STORE); } catch (e) { return null; } }
  async function tryOpen() {
    var phrase = tidy(pass.value);
    if (phrase.split(' ').length < 4) { say(ustatus, 'That is too short to be the passphrase.', 'bad'); return; }
    open.disabled = true; say(ustatus, 'Checking…');
    try {
      var d = await derive(phrase);
      var res = await post(d.channel + '/check', {});
      if (res.ok) {
        if (keep.checked) { try { localStorage.setItem(STORE, d.channel + '.' + toB64(d.key)); forget.hidden = false; } catch (e) {} }
        pass.value = ''; say(ustatus, '');
        await start(d.channel, d.key);
      } else if (res.status === 404) {
        say(ustatus, 'That passphrase is not right. Check it against the app.', 'bad');
      } else if (res.status === 429) {
        say(ustatus, 'Too many tries. Wait ten minutes.', 'bad');
      } else {
        say(ustatus, 'The site answered ' + res.status + '.', 'bad');
      }
    } catch (e) {
      say(ustatus, 'Could not reach the site.', 'bad');
    }
    open.disabled = tidy(pass.value) === '';
  }
  pass.addEventListener('input', function () { say(ustatus, ''); open.disabled = tidy(pass.value) === ''; });
  pass.addEventListener('keydown', function (e) { if (e.key === 'Enter') { e.preventDefault(); if (!open.disabled) tryOpen(); } });
  open.addEventListener('click', tryOpen);
  forget.addEventListener('click', function (e) {
    e.preventDefault();
    try { localStorage.removeItem(STORE); } catch (x) {}
    history.replaceState(null, '', location.pathname + location.search);
    location.reload();
  });

  // --------------------------------------------------------------- which way in
  // A link carries "<channel>.<key>" after the #, which browsers never send. Failing that, what
  // this computer was asked to remember. Failing that, the passphrase.
  var shape = /^([A-Za-z0-9_-]{16,64})\.([A-Za-z0-9_-]{43})$/;
  var m = shape.exec(location.hash.slice(1));
  var kept = m ? null : shape.exec(saved() || '');
  if (m) { start(m[1], fromB64(m[2])); }
  else if (kept) { forget.hidden = false; start(kept[1], fromB64(kept[2])); }
  else { unlock.hidden = false; pass.focus(); }
})();
</script>
</body></html>
HTML;
}

// ----------------------------------------------------------- settings screen

add_action('admin_menu', function () {
    add_options_page('Goat Drop', 'Goat Drop', 'manage_options', 'goat-drop', 'goat_drop_settings');
});

function goat_drop_settings() {
    if (!current_user_can('manage_options')) {
        return;
    }
    $notice = '';
    if (isset($_POST['goat_drop_action']) && check_admin_referer('goat_drop_admin')) {
        if ($_POST['goat_drop_action'] === 'revoke') {
            foreach (array_keys(goat_drop_channels()) as $channel) {
                delete_transient('goat_drop_q_' . $channel);
            }
            update_option('goat_drop_channels', array(), false);
            update_option('goat_drop_slug', goat_drop_random(28), false);
            update_option('goat_drop_door', goat_drop_random(6), false);
            update_option('goat_drop_code', goat_drop_random(12), false);
            $notice = 'Every phone was unpaired and the page moved to a new address. Old links no longer work.';
        } elseif ($_POST['goat_drop_action'] === 'new_code') {
            update_option('goat_drop_code', goat_drop_random(12), false);
            $notice = 'New setup code issued.';
        }
    }
    $paired = count(goat_drop_channels());
    echo '<div class="wrap"><h1>Goat Drop</h1>';
    if ($notice !== '') {
        echo '<div class="notice notice-success"><p>' . esc_html($notice) . '</p></div>';
    }
    echo '<p>A hidden page for pasting a list on one computer and collecting it on a paired phone. What is pasted is encrypted in the browser; this site holds only unreadable text, for at most 15 minutes.</p>';
    echo '<h2>Pair a phone</h2>';
    echo '<p>In Professional Goat: Check-ins &rarr; Add &rarr; <em>Set up paste from computer</em>. Enter this site&rsquo;s address and this setup code:</p>';
    echo '<p><code style="font-size:22px;padding:8px 14px;letter-spacing:2px">' . esc_html(goat_drop_code()) . '</code></p>';
    echo '<p class="description">The code works once and is replaced after a phone pairs. The app then shows the private link to bookmark on the other computer.</p>';
    echo '<p>Phones paired: <strong>' . (int) $paired . '</strong></p>';
    echo '<p>Short address for typing a passphrase: <code>' . esc_html(home_url('/?d=' . goat_drop_door())) . '</code></p>';
    echo '<form method="post">';
    wp_nonce_field('goat_drop_admin');
    echo '<p><button class="button" name="goat_drop_action" value="new_code">Issue a new setup code</button> ';
    echo '<button class="button button-link-delete" name="goat_drop_action" value="revoke" onclick="return confirm(\'Unpair every phone and retire every link?\')">Unpair everything</button></p>';
    echo '</form></div>';
}
