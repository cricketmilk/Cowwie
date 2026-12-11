<?php
/**
 * Plugin Name: Goat Drop
 * Description: A hidden page for pasting a list on one computer and collecting it on a paired phone. The list is encrypted in the browser; this site only ever holds unreadable text, for at most fifteen minutes.
 * Version: 1.17.3
 * Update URI: https://github.com/cricketmilk/Cowwie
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
 *
 * Updates (see the last section): a new release of this plugin is fetched from
 * its own repository and held. It can be installed only after a paired phone
 * has approved that exact file, by its SHA-256.
 */

if (!defined('ABSPATH')) {
    exit;
}

const GOAT_DROP_NS = 'goat-drop/v1';
const GOAT_DROP_TTL = 900;            // seconds a ciphertext may wait
const GOAT_DROP_MAX_BYTES = 300000;   // one drop, base64 included
const GOAT_DROP_MAX_WAITING = 5;      // drops waiting on one channel
const GOAT_DROP_MAX_CHANNELS = 5;     // paired phones
const GOAT_DROP_APPROVAL_TTL = 86400; // seconds a phone's approval of an update stands
const GOAT_DROP_MAX_ZIP = 8000000;    // an update larger than this is not one of ours
const GOAT_DROP_TALK_TTL = 86400;     // seconds something said may wait for the other side
const GOAT_DROP_TALK_PIECES = 64;     // pieces in one file: 64 x 180 KB is a little over 10 MB
const GOAT_DROP_TALK_WAITING = 240;   // pieces waiting on one channel, both directions together (about 40 MB)
// Where releases are listed, and what every download address must begin with. wp-config.php may point
// these elsewhere (a test site does); nothing a visitor or a release can say changes them.
if (!defined('GOAT_DROP_RELEASES_URL')) {
    define('GOAT_DROP_RELEASES_URL', 'https://api.github.com/repos/cricketmilk/Cowwie/releases?per_page=30');
}
if (!defined('GOAT_DROP_DOWNLOAD_BASE')) {
    define('GOAT_DROP_DOWNLOAD_BASE', 'https://github.com/cricketmilk/Cowwie/releases/download/');
}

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
    goat_drop_talk_wipe(null);
    delete_option('goat_drop_slug');
    delete_option('goat_drop_door');
    delete_option('goat_drop_code');
    delete_option('goat_drop_channels');
    goat_drop_update_forget();
    delete_option('goat_drop_update_skip');
    delete_option('goat_drop_update_seen');
    wp_clear_scheduled_hook('goat_drop_release_cron');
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
    register_rest_route(GOAT_DROP_NS, '/c/(?P<channel>[A-Za-z0-9_-]{16,64})/update', array(
        'methods' => 'POST',
        'permission_callback' => '__return_true',
        'callback' => 'goat_drop_update_status',
    ));
    register_rest_route(GOAT_DROP_NS, '/c/(?P<channel>[A-Za-z0-9_-]{16,64})/update/decide', array(
        'methods' => 'POST',
        'permission_callback' => '__return_true',
        'callback' => 'goat_drop_update_decide',
    ));
    foreach (array('' => 'goat_drop_talk', '/put' => 'goat_drop_talk_put', '/get' => 'goat_drop_talk_get') as $tail => $callback) {
        register_rest_route(GOAT_DROP_NS, '/c/(?P<channel>[A-Za-z0-9_-]{16,64})/talk' . $tail, array(
            'methods' => 'POST',
            'permission_callback' => '__return_true',
            'callback' => $callback,
        ));
    }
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
        goat_drop_talk_wipe($old);
    }
    $channels[$channel] = $take_hash;
    while (count($channels) > GOAT_DROP_MAX_CHANNELS) {
        $oldest = array_key_first($channels);
        delete_transient('goat_drop_q_' . $oldest);
        goat_drop_talk_wipe($oldest);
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
    if (!goat_drop_is_phone($request)) {
        return goat_drop_no_store(goat_drop_error('not_allowed', 403));
    }
    $now = time();
    $queue = get_transient('goat_drop_q_' . $channel);
    $queue = is_array($queue) ? $queue : array();
    delete_transient('goat_drop_q_' . $channel);
    $fresh = array_values(array_filter($queue, function ($d) use ($now) {
        return isset($d['t']) && $d['t'] > $now - GOAT_DROP_TTL;
    }));
    $out = array('ok' => true, 'drops' => $fresh);
    // The phone collecting is the site's cue to look for a release, in the background so collecting stays quick.
    if (!get_transient('goat_drop_looked')) {
        set_transient('goat_drop_looked', 1, 1800);
        wp_schedule_single_event(time(), 'goat_drop_release_cron');
        spawn_cron();
    }
    // The phone hears of an update that is waiting for it the next time it collects.
    $waiting = goat_drop_update_waiting();
    if ($waiting !== null) {
        $out['update'] = $waiting;
    }
    return goat_drop_no_store(new WP_REST_Response($out, 200));
}

/** True when the caller proves it holds the take-secret of the channel it names: a paired phone, and nobody else. */
function goat_drop_is_phone($request) {
    $channel = $request['channel'];
    $channels = goat_drop_channels();
    $p = $request->get_json_params();
    $take = is_array($p) && isset($p['take']) && is_string($p['take']) ? $p['take'] : '';
    // An unknown channel and a wrong secret answer alike, so neither can be probed for.
    $expected = isset($channels[$channel]) ? $channels[$channel] : str_repeat('0', 64);
    return hash_equals($expected, hash('sha256', $take)) && isset($channels[$channel]);
}

// ----------------------------------------------------------------- the chat
//
// The phone and the page pass text and files both ways. Each side encrypts
// with the key this site never sees, so what waits here is unreadable, file
// names included. There are two waiting lines per channel, one towards each
// side, kept as files: `<to>-<id>.h` is a message (or a file's label) and
// `<to>-<id>.<n>` its pieces. Something is deleted when the side it is for
// says it has it, or after a day. `seen-<side>` is touched each time a side
// asks, which is all the eye on the other side goes by.

/** The folder for one channel's waiting lines, named so that the channel cannot be read off the disk. */
function goat_drop_talk_dir($channel, $make) {
    $up = wp_upload_dir(null, false);
    $root = trailingslashit($up['basedir']) . 'goat-drop-talk';
    $dir = $root . '/' . substr(hash('sha256', $channel . '|' . wp_salt('auth')), 0, 32);
    if ($make && !is_dir($dir)) {
        if (!wp_mkdir_p($dir)) {
            return null;
        }
        @file_put_contents($root . '/index.html', '');
        @file_put_contents($root . '/.htaccess', "Require all denied\nDeny from all\n");
        @file_put_contents($dir . '/index.html', '');
    }
    return is_dir($dir) ? $dir : null;
}

/** Forgets everything waiting on [$channel], or on every channel when it is null. */
function goat_drop_talk_wipe($channel) {
    $up = wp_upload_dir(null, false);
    $root = trailingslashit($up['basedir']) . 'goat-drop-talk';
    $dirs = $channel === null ? (array) glob($root . '/*', GLOB_ONLYDIR) : array(goat_drop_talk_dir($channel, false));
    foreach ($dirs as $dir) {
        if (!is_string($dir) || !is_dir($dir)) {
            continue;
        }
        foreach ((array) glob($dir . '/*') as $f) {
            @unlink($f);
        }
        @rmdir($dir);
    }
}

/** Deletes what has waited longer than a day, everywhere. */
function goat_drop_talk_sweep() {
    $up = wp_upload_dir(null, false);
    $old = time() - GOAT_DROP_TALK_TTL;
    foreach ((array) glob(trailingslashit($up['basedir']) . 'goat-drop-talk/*/*-*') as $f) {
        if (is_file($f) && strpos(basename($f), 'seen-') !== 0 && @filemtime($f) < $old) {
            @unlink($f);
        }
    }
}

/** Which side is asking: 'phone' with the take-secret, 'page' with none, '' when the channel or the secret is wrong. */
function goat_drop_talk_side($request) {
    $p = $request->get_json_params();
    if (is_array($p) && isset($p['take'])) {
        return goat_drop_is_phone($request) ? 'phone' : '';
    }
    $channels = goat_drop_channels();
    return isset($channels[$request['channel']]) ? 'page' : '';
}

function goat_drop_talk_refuse($request) {
    $p = $request->get_json_params();
    return is_array($p) && isset($p['take']) ? goat_drop_error('not_allowed', 403) : goat_drop_error('not_found', 404);
}

/**
 * "I am here." Body: {take?, got?: [ids], quiet?}. Marks this side as seen, lets go of what it says it has,
 * and answers with how long ago the other side was here and what is waiting, whole, for this one.
 */
function goat_drop_talk($request) {
    if (!goat_drop_allowed('talk', 900)) {
        return goat_drop_no_store(goat_drop_error('slow_down', 429));
    }
    $side = goat_drop_talk_side($request);
    if ($side === '') {
        return goat_drop_no_store(goat_drop_talk_refuse($request));
    }
    $other = $side === 'phone' ? 'page' : 'phone';
    $dir = goat_drop_talk_dir($request['channel'], true);
    if ($dir === null) {
        return goat_drop_no_store(goat_drop_error('no_room', 507));
    }
    $now = time();
    $p = $request->get_json_params();
    // A phone checking in the background with its screen off is not "here": it asks quietly and the eye stays shut.
    if (!is_array($p) || empty($p['quiet'])) {
        @touch($dir . '/seen-' . $side);
    }
    clearstatcache();
    if (is_array($p) && isset($p['got']) && is_array($p['got'])) {
        foreach (array_slice($p['got'], 0, 50) as $id) {
            if (goat_drop_valid_token($id, 16, 32)) {
                foreach ((array) glob($dir . '/' . $side . '-' . $id . '.*') as $f) {
                    @unlink($f);
                }
            }
        }
    }
    $items = array();
    foreach ((array) glob($dir . '/' . $side . '-*.h') as $h) {
        $head = json_decode((string) @file_get_contents($h), true);
        if (!is_array($head) || !isset($head['iv'], $head['ct'], $head['n'], $head['t']) || $head['t'] < $now - GOAT_DROP_TALK_TTL) {
            continue;
        }
        $id = substr(basename($h, '.h'), strlen($side) + 1);
        $n = (int) $head['n'];
        for ($i = 0; $i < $n; $i++) {
            if (!is_file($dir . '/' . $side . '-' . $id . '.' . $i)) {
                continue 2; // still arriving
            }
        }
        // 'o' is when it was said, to the millisecond: things said in the same second still arrive in order.
        $items[] = array('id' => $id, 'iv' => $head['iv'], 'ct' => $head['ct'], 'n' => $n, 't' => (int) $head['t'], 'o' => isset($head['o']) ? (float) $head['o'] : (float) $head['t'] * 1000);
    }
    usort($items, function ($a, $b) {
        return $a['o'] == $b['o'] ? strcmp($a['id'], $b['id']) : ($a['o'] < $b['o'] ? -1 : 1);
    });
    $seen = @filemtime($dir . '/seen-' . $other);
    return goat_drop_no_store(new WP_REST_Response(array(
        'ok' => true, 'there' => $seen ? max(0, $now - $seen) : null, 'items' => array_slice($items, 0, 20),
    ), 200));
}

/**
 * Something for the other side. A message, or a file's label: {take?, id, iv, ct, n} with n the
 * number of pieces to follow (0 for plain text). A piece: {take?, id, i, iv, ct}.
 */
function goat_drop_talk_put($request) {
    if (!goat_drop_allowed('talk_put', 600)) {
        return goat_drop_no_store(goat_drop_error('slow_down', 429));
    }
    $side = goat_drop_talk_side($request);
    if ($side === '') {
        return goat_drop_no_store(goat_drop_talk_refuse($request));
    }
    if (strlen($request->get_body()) > GOAT_DROP_MAX_BYTES + 400) {
        return goat_drop_no_store(goat_drop_error('too_large', 413));
    }
    $to = $side === 'phone' ? 'page' : 'phone';
    $p = $request->get_json_params();
    $id = is_array($p) && isset($p['id']) ? $p['id'] : '';
    $iv = is_array($p) && isset($p['iv']) ? $p['iv'] : '';
    $ct = is_array($p) && isset($p['ct']) ? $p['ct'] : '';
    if (!goat_drop_valid_token($id, 16, 32) || !goat_drop_valid_token($iv, 16, 16) || !goat_drop_valid_token($ct, 22, GOAT_DROP_MAX_BYTES)) {
        return goat_drop_no_store(goat_drop_error('bad_request', 400));
    }
    $dir = goat_drop_talk_dir($request['channel'], true);
    if ($dir === null) {
        return goat_drop_no_store(goat_drop_error('no_room', 507));
    }
    $base = $dir . '/' . $to . '-' . $id;
    $waiting = count((array) glob($dir . '/*-*.*'));
    if (isset($p['i'])) {
        $head = json_decode((string) @file_get_contents($base . '.h'), true);
        $i = is_int($p['i']) ? $p['i'] : -1;
        if (!is_array($head) || $i < 0 || $i >= (int) $head['n']) {
            return goat_drop_no_store(goat_drop_error('bad_request', 400));
        }
        if ($waiting >= GOAT_DROP_TALK_WAITING && !is_file($base . '.' . $i)) {
            return goat_drop_no_store(goat_drop_error('queue_full', 429));
        }
        $ok = @file_put_contents($base . '.' . $i . '.part', $iv . '.' . $ct) !== false && @rename($base . '.' . $i . '.part', $base . '.' . $i);
    } else {
        $n = isset($p['n']) && is_int($p['n']) ? $p['n'] : -1;
        if ($n < 0 || $n > GOAT_DROP_TALK_PIECES || is_file($base . '.h')) {
            return goat_drop_no_store(goat_drop_error('bad_request', 400));
        }
        if ($waiting + 1 + $n > GOAT_DROP_TALK_WAITING) {
            return goat_drop_no_store(goat_drop_error('queue_full', 429));
        }
        $ok = @file_put_contents($base . '.h', wp_json_encode(array('iv' => $iv, 'ct' => $ct, 'n' => $n, 't' => time(), 'o' => (int) round(microtime(true) * 1000)))) !== false;
    }
    return goat_drop_no_store($ok ? new WP_REST_Response(array('ok' => true), 200) : goat_drop_error('no_room', 507));
}

/** One piece of a file that is waiting for the side asking: {take?, id, i} gives {iv, ct}. */
function goat_drop_talk_get($request) {
    if (!goat_drop_allowed('talk_get', 600)) {
        return goat_drop_no_store(goat_drop_error('slow_down', 429));
    }
    $side = goat_drop_talk_side($request);
    if ($side === '') {
        return goat_drop_no_store(goat_drop_talk_refuse($request));
    }
    $p = $request->get_json_params();
    $id = is_array($p) && isset($p['id']) ? $p['id'] : '';
    $i = is_array($p) && isset($p['i']) && is_int($p['i']) ? $p['i'] : -1;
    $dir = goat_drop_talk_dir($request['channel'], false);
    if ($dir === null || !goat_drop_valid_token($id, 16, 32) || $i < 0 || $i >= GOAT_DROP_TALK_PIECES) {
        return goat_drop_no_store(goat_drop_error('not_found', 404));
    }
    $piece = @file_get_contents($dir . '/' . $side . '-' . $id . '.' . $i);
    $dot = is_string($piece) ? strpos($piece, '.') : false;
    if ($dot === false) {
        return goat_drop_no_store(goat_drop_error('not_found', 404));
    }
    return goat_drop_no_store(new WP_REST_Response(array('ok' => true, 'iv' => substr($piece, 0, $dot), 'ct' => substr($piece, $dot + 1)), 200));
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
    if (isset($_GET['a'])) {
        goat_drop_art($_GET['a']);
    }
    if (isset($_GET['j'])) {
        goat_drop_lib($_GET['j']);
    }
    $nonce = base64_encode(random_bytes(18));
    nocache_headers();
    header('Content-Type: text/html; charset=utf-8');
    header('Cache-Control: no-store, max-age=0');
    header('X-Robots-Tag: noindex, nofollow, noarchive');
    header('Referrer-Policy: no-referrer');
    header('X-Content-Type-Options: nosniff');
    header('X-Frame-Options: DENY');
    if (isset($_GET['labels']) || isset($_GET['names']) || isset($_GET['checkins']) || isset($_GET['screen'])) {
        // The label maker, the name filler, the check-in tracker and the list screen handle what must never travel, so this page is forbidden to
        // connect to anything at all, this site included. The browser enforces it.
        header("Content-Security-Policy: default-src 'none'; script-src 'nonce-$nonce'; style-src 'nonce-$nonce'; connect-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'");
        echo strtr(file_get_contents(plugin_dir_path(__FILE__) . (isset($_GET['screen']) ? 'screen.html' : (isset($_GET['checkins']) ? 'checkins.html' : (isset($_GET['names']) ? 'names.html' : 'labels.html')))), array('{{NONCE}}' => esc_attr($nonce), '{{VERSION}}' => esc_html(goat_drop_version())));
        exit;
    }
    if (isset($_GET['trucks'])) {
        // The food truck directory keeps its record in a workbook on this computer and connects to nothing. It may show
        // pictures made here (blob: and data:) and run the PDF reader that is sent with the plugin, to turn a PDF menu into a picture.
        header("Content-Security-Policy: default-src 'none'; script-src 'nonce-$nonce'; style-src 'nonce-$nonce'; img-src blob: data:; connect-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'");
        $lib = '?' . ($by_slug ? 'goat-drop=' . rawurlencode(goat_drop_slug()) : 'd=' . rawurlencode(goat_drop_door())) . '&j=';
        echo strtr(file_get_contents(plugin_dir_path(__FILE__) . 'trucks.html'), array('{{NONCE}}' => esc_attr($nonce), '{{VERSION}}' => esc_html(goat_drop_version()), '{{LIB}}' => esc_attr($lib)));
        exit;
    }
    if (isset($_GET['news'])) {
        // The newsletter maker reads flyers on this computer and connects to nothing. It may show pictures made here
        // (blob: and data:) and run the PDF reader that is sent with the plugin, through this same address.
        header("Content-Security-Policy: default-src 'none'; script-src 'nonce-$nonce'; style-src 'nonce-$nonce'; style-src-attr 'unsafe-inline'; img-src blob: data:; connect-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'");
        // Inline style attributes are allowed here and only here: the newsletter is built as a table with its styles
        // written on each cell, which is the only form Outlook keeps. Everything typed is escaped before it goes in.
        $lib = '?' . ($by_slug ? 'goat-drop=' . rawurlencode(goat_drop_slug()) : 'd=' . rawurlencode(goat_drop_door())) . '&j=';
        echo strtr(file_get_contents(plugin_dir_path(__FILE__) . 'newsletter.html'), array('{{NONCE}}' => esc_attr($nonce), '{{VERSION}}' => esc_html(goat_drop_version()), '{{LIB}}' => esc_attr($lib)));
        exit;
    }
    if (isset($_GET['talk'])) {
        // The chat between the phone and this computer. It may speak to this site and to nothing else.
        header("Content-Security-Policy: default-src 'none'; script-src 'nonce-$nonce'; style-src 'nonce-$nonce'; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'");
        echo strtr(file_get_contents(plugin_dir_path(__FILE__) . 'talk.html'), array(
            '{{NONCE}}' => esc_attr($nonce), '{{VERSION}}' => esc_html(goat_drop_version()),
            '{{API}}' => wp_json_encode(esc_url_raw(rest_url(GOAT_DROP_NS . '/c/'))), '{{DOOR}}' => wp_json_encode(goat_drop_door()),
        ));
        exit;
    }
    header("Content-Security-Policy: default-src 'none'; script-src 'nonce-$nonce'; style-src 'nonce-$nonce'; img-src 'self' data:; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'");
    echo goat_drop_page($nonce, esc_url_raw(rest_url(GOAT_DROP_NS . '/c/')), goat_drop_door());
    exit;
}, 0);

/**
 * The page's drawings (the stickers, the vortex, the controls), sent through
 * the same secret address rather than from the plugin's folder, so nothing
 * about the page can be found by its files. Only the names listed are served.
 */
function goat_drop_art($name) {
    $known = array('moth', 'seal', 'tome', 'hand', 'key', 'flame', 'glass', 'vortex', 'hud');
    $file = is_string($name) && in_array($name, $known, true) ? plugin_dir_path(__FILE__) . 'art/' . $name . '.webp' : '';
    $size = $file === '' ? 0 : @filesize($file);
    if (!$size) {
        status_header(404);
        exit;
    }
    while (ob_get_level()) {
        ob_end_clean();
    }
    header('Content-Type: image/webp');
    header('Content-Length: ' . $size);
    header('Cache-Control: private, max-age=604800');
    header('X-Robots-Tag: noindex, nofollow, noarchive');
    header('X-Content-Type-Options: nosniff');
    readfile($file);
    exit;
}

/** The PDF reader (pdf.js, Mozilla, Apache-2.0) the newsletter maker runs, sent the same way as the drawings. */
function goat_drop_lib($name) {
    $known = array('pdf' => 'pdf.min.js', 'pdfworker' => 'pdf.worker.min.js');
    $file = is_string($name) && isset($known[$name]) ? plugin_dir_path(__FILE__) . 'lib/' . $known[$name] : '';
    $size = $file === '' ? 0 : @filesize($file);
    if (!$size) {
        status_header(404);
        exit;
    }
    while (ob_get_level()) {
        ob_end_clean();
    }
    header('Content-Type: text/javascript; charset=utf-8');
    header('Content-Length: ' . $size);
    header('Cache-Control: private, max-age=604800');
    header('X-Robots-Tag: noindex, nofollow, noarchive');
    header('X-Content-Type-Options: nosniff');
    readfile($file);
    exit;
}

/**
 * The page is `page.html` beside this file, with five things filled in. It
 * shows no words at all: the mark over a turning void, a line to type the
 * passphrase on, and five stickers around it that each open something. What it is doing is carried in
 * `data-state` on its body. The logo is sent inside the page (a data: address)
 * so the page still loads nothing from anywhere.
 */
function goat_drop_page($nonce, $api, $door) {
    $dir = plugin_dir_path(__FILE__);
    $page = file_get_contents($dir . 'page.html');
    $logo = @file_get_contents($dir . 'logo.webp');
    return strtr($page, array(
        '{{NONCE}}' => esc_attr($nonce),
        '{{VERSION}}' => esc_html(goat_drop_version()),
        '{{API}}' => wp_json_encode($api),
        '{{DOOR}}' => wp_json_encode($door),
        '{{MAX}}' => (string) (int) (GOAT_DROP_MAX_BYTES * 0.7), // plaintext bytes that still fit after encryption and base64
        '{{LOGO}}' => $logo === false ? '' : 'data:image/webp;base64,' . base64_encode($logo),
    ));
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
            goat_drop_talk_wipe(null);
            update_option('goat_drop_channels', array(), false);
            update_option('goat_drop_slug', goat_drop_random(28), false);
            update_option('goat_drop_door', goat_drop_random(6), false);
            update_option('goat_drop_code', goat_drop_random(12), false);
            $notice = 'Every phone was unpaired and the page moved to a new address. Old links no longer work.';
        } elseif ($_POST['goat_drop_action'] === 'new_code') {
            update_option('goat_drop_code', goat_drop_random(12), false);
            $notice = 'New setup code issued.';
        } elseif ($_POST['goat_drop_action'] === 'check') {
            goat_drop_update_look();
            $notice = 'Looked for an update just now.';
        }
    }
    $paired = count(goat_drop_channels());
    echo '<div class="wrap"><h1>Goat Drop</h1>';
    if ($notice !== '') {
        echo '<div class="notice notice-success"><p>' . esc_html($notice) . '</p></div>';
    }
    echo '<p>A hidden page for pasting a list on one computer and collecting it on a paired phone. What is pasted is encrypted in the browser; this site holds only unreadable text, for at most 15 minutes. The chat between the page and the phone is held the same way, until the other side has it or a day has passed.</p>';
    echo '<h2>Pair a phone</h2>';
    echo '<p>In Shachiku: Check-ins &rarr; Add &rarr; <em>Set up paste from computer</em>. Enter this site&rsquo;s address and this setup code:</p>';
    echo '<p><code style="font-size:22px;padding:8px 14px;letter-spacing:2px">' . esc_html(goat_drop_code()) . '</code></p>';
    echo '<p class="description">The code works once and is replaced after a phone pairs. The app then shows the private link to bookmark on the other computer.</p>';
    echo '<p>Phones paired: <strong>' . (int) $paired . '</strong></p>';
    echo '<p>Short address for typing a passphrase: <code>' . esc_html(home_url('/?d=' . goat_drop_door())) . '</code></p>';
    $held = goat_drop_update_held();
    echo '<h2>Updates</h2>';
    if ($held === null) {
        echo '<p>Version ' . esc_html(goat_drop_version()) . '. No update is waiting.</p>';
    } elseif (goat_drop_update_approved($held)) {
        echo '<p>Version ' . esc_html($held['version']) . ' was approved on the phone. Install it from the <a href="' . esc_url(admin_url('plugins.php')) . '">Plugins</a> screen within a day of the approval.</p>';
    } else {
        echo '<p>Version ' . esc_html($held['version']) . ' is waiting to be approved on a paired phone. Nothing can install it until then.</p>';
        echo '<p class="description">Fingerprint (SHA-256): <code>' . esc_html($held['sha256']) . '</code></p>';
    }
    foreach (goat_drop_update_report() as $line) {
        echo '<p class="description">' . esc_html($line) . '</p>';
    }
    echo '<form method="post">';
    wp_nonce_field('goat_drop_admin');
    echo '<p><button class="button" name="goat_drop_action" value="check">Check for an update now</button></p>';
    echo '<h2>Setup code and paired phones</h2>';
    echo '<p><button class="button" name="goat_drop_action" value="new_code">Issue a new setup code</button> ';
    echo '<button class="button button-link-delete" name="goat_drop_action" value="revoke" onclick="return confirm(\'Unpair every phone and retire every link?\')">Unpair everything</button></p>';
    echo '</form></div>';
}

// ------------------------------------------------------------------ updates
//
// A release of this plugin reaches the site in three steps, and the middle one
// is not GitHub's to take:
//
//   held      the newest release's goat-drop.zip is downloaded and kept, not
//             installed. Its version and SHA-256 are recorded.
//   approved  a paired phone, proving itself with its take-secret, names that
//             version and that SHA-256. The approval stands for a day.
//   offered   only then does WordPress show the update. At install the held
//             file's SHA-256 is checked once more.
//
// So whoever can publish a release cannot, by that alone, change this site.

function goat_drop_version() {
    static $v = null;
    if ($v === null) {
        $data = get_file_data(__FILE__, array('v' => 'Version'));
        $v = is_string($data['v']) && $data['v'] !== '' ? $data['v'] : '0';
    }
    return $v;
}

/** The update being held, or null: {version, sha256, file, published, found, approved}. */
function goat_drop_update_held() {
    $h = get_option('goat_drop_update');
    if (!is_array($h) || !isset($h['version'], $h['sha256'], $h['file']) || !is_string($h['file'])) {
        return null;
    }
    if (!version_compare($h['version'], goat_drop_version(), '>') || !is_file($h['file'])) {
        goat_drop_update_forget(); // installed already, or the file is gone
        return null;
    }
    return $h;
}

function goat_drop_update_forget() {
    $h = get_option('goat_drop_update');
    if (is_array($h) && isset($h['file']) && is_string($h['file']) && is_file($h['file'])) {
        @unlink($h['file']);
    }
    delete_option('goat_drop_update');
}

function goat_drop_update_approved($h) {
    return isset($h['approved']) && (int) $h['approved'] > time() - GOAT_DROP_APPROVAL_TTL;
}

/** What a phone is told is waiting for its say: null when nothing is, or it has already been approved. */
function goat_drop_update_waiting() {
    $h = goat_drop_update_held();
    if ($h === null || goat_drop_update_approved($h)) {
        return null;
    }
    return array('version' => $h['version'], 'sha256' => $h['sha256'], 'published' => isset($h['published']) ? (string) $h['published'] : '');
}

/** True when [$path] is a zip of this plugin, at [$version], and of nothing else. */
function goat_drop_update_is_ours($path, $version) {
    if (!class_exists('ZipArchive')) {
        return false;
    }
    $zip = new ZipArchive();
    if ($zip->open($path) !== true) {
        return false;
    }
    $ok = $zip->numFiles > 0 && $zip->numFiles < 200;
    for ($i = 0; $ok && $i < $zip->numFiles; $i++) {
        $name = $zip->getNameIndex($i);
        $ok = is_string($name) && strpos($name, 'goat-drop/') === 0 && strpos($name, '..') === false;
    }
    $main = $ok ? $zip->getFromName('goat-drop/goat-drop.php') : false;
    $zip->close();
    return is_string($main) && preg_match('/^\s*\*\s*Version:\s*([0-9.]+)\s*$/m', $main, $m) === 1 && $m[1] === $version;
}

/**
 * Looks for a newer release and holds it. Only a release tagged goat-drop-v<version>, with a
 * goat-drop.zip whose address is under this repository's downloads, is looked at.
 */
function goat_drop_update_look() {
    $skip = (string) get_option('goat_drop_update_skip');
    $res = wp_remote_get(GOAT_DROP_RELEASES_URL, array('timeout' => 12, 'headers' => array('Accept' => 'application/vnd.github+json')));
    if (is_wp_error($res)) {
        return goat_drop_update_note('unreachable', $res->get_error_message());
    }
    if (wp_remote_retrieve_response_code($res) !== 200) {
        return goat_drop_update_note('unreachable', 'it answered ' . (int) wp_remote_retrieve_response_code($res));
    }
    $list = json_decode(wp_remote_retrieve_body($res), true);
    if (!is_array($list)) {
        return goat_drop_update_note('unreachable', 'the answer was not a list of releases');
    }
    $best = null;
    foreach ($list as $r) {
        if (!is_array($r) || !empty($r['draft']) || !empty($r['prerelease']) || !isset($r['tag_name'], $r['assets']) || !is_array($r['assets'])) {
            continue;
        }
        if (preg_match('/^goat-drop-v(\d+\.\d+\.\d+)$/D', (string) $r['tag_name'], $m) !== 1) {
            continue;
        }
        foreach ($r['assets'] as $a) {
            $url = is_array($a) && isset($a['name'], $a['browser_download_url']) && $a['name'] === 'goat-drop.zip' ? (string) $a['browser_download_url'] : '';
            if ($url !== '' && strpos($url, GOAT_DROP_DOWNLOAD_BASE) === 0 && ($best === null || version_compare($m[1], $best['version'], '>'))) {
                $best = array('version' => $m[1], 'url' => $url, 'published' => isset($r['published_at']) ? (string) $r['published_at'] : '');
            }
        }
    }
    if ($best === null || !version_compare($best['version'], goat_drop_version(), '>')) {
        return goat_drop_update_note('none');
    }
    if ($best['version'] === $skip) {
        return goat_drop_update_note('dismissed', $best['version']);
    }
    $held = goat_drop_update_held();
    if ($held !== null && !version_compare($best['version'], $held['version'], '>')) {
        return goat_drop_update_note('holding', $held['version']); // already holding this one, or something newer
    }
    require_once ABSPATH . 'wp-admin/includes/file.php';
    $tmp = download_url($best['url'], 30);
    if (is_wp_error($tmp)) {
        return goat_drop_update_note('download', $best['version'] . ': ' . $tmp->get_error_message());
    }
    $size = filesize($tmp);
    if (!$size || $size > GOAT_DROP_MAX_ZIP || !goat_drop_update_is_ours($tmp, $best['version'])) {
        @unlink($tmp);
        return goat_drop_update_note('refused', $best['version']);
    }
    $up = wp_upload_dir(null, false);
    $dir = trailingslashit($up['basedir']) . 'goat-drop-held';
    if (!wp_mkdir_p($dir)) {
        @unlink($tmp);
        return goat_drop_update_note('room', $best['version']);
    }
    @file_put_contents($dir . '/index.html', '');
    $file = $dir . '/' . goat_drop_random(24) . '.zip';
    if (!@rename($tmp, $file) && !(@copy($tmp, $file) && @unlink($tmp))) {
        @unlink($tmp);
        return goat_drop_update_note('room', $best['version']);
    }
    goat_drop_update_forget();
    update_option('goat_drop_update', array(
        'version' => $best['version'], 'sha256' => hash_file('sha256', $file), 'file' => $file,
        'published' => $best['published'], 'found' => time(), 'approved' => 0,
    ), false);
    goat_drop_update_note('found', $best['version']);
}

/** What the last look came to, kept for the settings screen. */
function goat_drop_update_note($what, $detail = '') {
    update_option('goat_drop_update_seen', array('t' => time(), 'what' => (string) $what, 'detail' => substr((string) $detail, 0, 300)), false);
}

/** When the site last looked for a release and what it found, and when it will look next: lines for the settings screen. */
function goat_drop_update_report() {
    $seen = get_option('goat_drop_update_seen');
    $lines = array();
    if (!is_array($seen) || !isset($seen['t'], $seen['what'])) {
        $lines[] = 'The site has not looked for an update yet.';
    } else {
        $d = isset($seen['detail']) ? (string) $seen['detail'] : '';
        $said = array(
            'none' => 'nothing newer than this version has been released.',
            'found' => 'version ' . $d . ' was found and is being held for the phone to approve.',
            'holding' => 'version ' . $d . ' is already being held.',
            'dismissed' => 'the newest release is ' . $d . ', which was dismissed on the phone.',
            'unreachable' => 'the release list could not be read (' . $d . '). If this keeps happening, this host may not let the site reach github.com.',
            'download' => 'the release could not be downloaded (' . $d . ').',
            'refused' => 'version ' . $d . ' was downloaded but is not a clean copy of this plugin, so it was not kept.',
            'room' => 'version ' . $d . ' could not be stored in the uploads folder.',
        );
        $lines[] = 'Last looked ' . human_time_diff((int) $seen['t'], time()) . ' ago: ' . (isset($said[$seen['what']]) ? $said[$seen['what']] : 'no result recorded.');
    }
    $next = wp_next_scheduled('goat_drop_release_cron');
    $lines[] = $next ? ($next <= time() ? 'The next look is due now, and runs the next time anything visits the site.' : 'It looks again by itself in ' . human_time_diff(time(), $next) . ', and whenever a paired phone collects.')
        : 'No look is scheduled. Deactivate and activate the plugin to schedule one.';
    return $lines;
}

add_filter('cron_schedules', function ($s) {
    $s['goat_drop_6h'] = array('interval' => 21600, 'display' => 'Every six hours');
    return $s;
});
add_action('goat_drop_release_cron', 'goat_drop_update_look');
add_action('goat_drop_release_cron', 'goat_drop_talk_sweep');
add_action('init', function () {
    if (!wp_next_scheduled('goat_drop_release_cron')) {
        wp_schedule_event(time() + 300, 'goat_drop_6h', 'goat_drop_release_cron');
    }
});
register_deactivation_hook(__FILE__, function () {
    wp_clear_scheduled_hook('goat_drop_release_cron');
});

/** The phone asks what is waiting. It may ask the site to look now, a few times an hour. */
function goat_drop_update_status($request) {
    if (!goat_drop_allowed('update', 30)) {
        return goat_drop_no_store(goat_drop_error('slow_down', 429));
    }
    if (!goat_drop_is_phone($request)) {
        return goat_drop_no_store(goat_drop_error('not_allowed', 403));
    }
    $p = $request->get_json_params();
    // The paired phone asking is reason enough to look; only a look in the last minute holds it back.
    if (is_array($p) && !empty($p['look']) && !get_transient('goat_drop_looked_asked')) {
        set_transient('goat_drop_looked_asked', 1, 60);
        set_transient('goat_drop_looked', 1, 600);
        goat_drop_update_look();
    }
    $held = goat_drop_update_held();
    $report = goat_drop_update_report();
    return goat_drop_no_store(new WP_REST_Response(array(
        'ok' => true, 'current' => goat_drop_version(), 'waiting' => goat_drop_update_waiting(),
        'approved' => $held !== null && goat_drop_update_approved($held) ? $held['version'] : null,
        'looked' => $report[0],
    ), 200));
}

/**
 * The phone's say on the held update: {take, version, sha256, approve}. It must name the version
 * and the SHA-256 it was shown, so an approval can never land on a file other than the one it saw.
 */
function goat_drop_update_decide($request) {
    if (!goat_drop_allowed('update', 30)) {
        return goat_drop_no_store(goat_drop_error('slow_down', 429));
    }
    if (!goat_drop_is_phone($request)) {
        return goat_drop_no_store(goat_drop_error('not_allowed', 403));
    }
    $p = $request->get_json_params();
    $held = goat_drop_update_held();
    $version = is_array($p) && isset($p['version']) && is_string($p['version']) ? $p['version'] : '';
    $sha = is_array($p) && isset($p['sha256']) && is_string($p['sha256']) ? strtolower($p['sha256']) : '';
    if ($held === null || $version !== $held['version'] || !hash_equals($held['sha256'], $sha) || !hash_equals($held['sha256'], hash_file('sha256', $held['file']))) {
        return goat_drop_no_store(goat_drop_error('not_this_one', 409));
    }
    if (!empty($p['approve'])) {
        $held['approved'] = time();
        update_option('goat_drop_update', $held, false);
    } else {
        // Dismissed: let go of the file and do not fetch this version again.
        goat_drop_update_forget();
        update_option('goat_drop_update_skip', $version, false);
    }
    delete_site_transient('update_plugins'); // WordPress looks again, and now finds it or does not
    return goat_drop_no_store(new WP_REST_Response(array('ok' => true, 'approved' => !empty($p['approve'])), 200));
}

/** WordPress asks whether this plugin has an update. Only an approved, unaltered, held file is ever one. */
add_filter('update_plugins_github.com', function ($update, $data, $file) {
    if ($file !== plugin_basename(__FILE__)) {
        return $update;
    }
    $held = goat_drop_update_held();
    if ($held === null || !goat_drop_update_approved($held)) {
        return false;
    }
    return array(
        'id' => 'https://github.com/cricketmilk/Cowwie', 'slug' => 'goat-drop', 'version' => $held['version'],
        'url' => 'https://github.com/cricketmilk/Cowwie', 'package' => 'goat-drop-held://' . $held['version'],
    );
}, 10, 3);

/** At install, the package is the held file and nothing else, checked against what the phone approved. */
add_filter('upgrader_pre_download', function ($reply, $package) {
    if (!is_string($package) || strpos($package, 'goat-drop-held://') !== 0) {
        return $reply;
    }
    $held = goat_drop_update_held();
    if ($held === null || 'goat-drop-held://' . $held['version'] !== $package || !goat_drop_update_approved($held)) {
        return new WP_Error('goat_drop_not_approved', 'This update has not been approved on a paired phone, or the approval has lapsed.');
    }
    if (!hash_equals($held['sha256'], hash_file('sha256', $held['file']))) {
        return new WP_Error('goat_drop_changed', 'The held update is not the file that was approved. Nothing was installed.');
    }
    require_once ABSPATH . 'wp-admin/includes/file.php';
    $copy = wp_tempnam('goat-drop.zip');
    if (!$copy || !@copy($held['file'], $copy) || !hash_equals($held['sha256'], hash_file('sha256', $copy))) {
        return new WP_Error('goat_drop_copy', 'The held update could not be read.');
    }
    return $copy; // the upgrader deletes what it is handed; the held file goes once the new version is running
}, 10, 2);
