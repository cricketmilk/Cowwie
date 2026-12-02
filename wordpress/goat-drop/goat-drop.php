<?php
/**
 * Plugin Name: Goat Drop
 * Description: A hidden page for pasting a list on one computer and collecting it on a paired phone. The list is encrypted in the browser; this site only ever holds unreadable text, for at most fifteen minutes.
 * Version: 1.6.0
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
    if (isset($_GET['v'])) {
        goat_drop_film();
    }
    $nonce = base64_encode(random_bytes(18));
    nocache_headers();
    header('Content-Type: text/html; charset=utf-8');
    header('Cache-Control: no-store, max-age=0');
    header('X-Robots-Tag: noindex, nofollow, noarchive');
    header('Referrer-Policy: no-referrer');
    header('X-Content-Type-Options: nosniff');
    header('X-Frame-Options: DENY');
    if (isset($_GET['labels']) || isset($_GET['names'])) {
        // The label maker and the name filler handle what must never travel, so this page is forbidden to
        // connect to anything at all, this site included. The browser enforces it.
        header("Content-Security-Policy: default-src 'none'; script-src 'nonce-$nonce'; style-src 'nonce-$nonce'; connect-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'");
        echo strtr(file_get_contents(plugin_dir_path(__FILE__) . (isset($_GET['names']) ? 'names.html' : 'labels.html')), array('{{NONCE}}' => esc_attr($nonce)));
        exit;
    }
    header("Content-Security-Policy: default-src 'none'; script-src 'nonce-$nonce'; style-src 'nonce-$nonce'; img-src data:; media-src 'self'; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'");
    echo goat_drop_page($nonce, esc_url_raw(rest_url(GOAT_DROP_NS . '/c/')), goat_drop_door());
    exit;
}, 0);

/**
 * The film behind the page, sent through the same secret address rather than
 * from the plugin's folder, so nothing about the page can be found by its
 * files. Answers byte ranges, which some browsers insist on for video.
 */
function goat_drop_film() {
    $file = plugin_dir_path(__FILE__) . 'void.mp4';
    $size = @filesize($file);
    if (!$size) {
        status_header(404);
        exit;
    }
    $from = 0;
    $to = $size - 1;
    $range = isset($_SERVER['HTTP_RANGE']) ? $_SERVER['HTTP_RANGE'] : '';
    if (preg_match('/^bytes=(\d*)-(\d*)$/', trim($range), $m) && ($m[1] !== '' || $m[2] !== '')) {
        if ($m[1] === '') {
            $from = max(0, $size - (int) $m[2]);
        } else {
            $from = (int) $m[1];
            $to = $m[2] === '' ? $to : min($to, (int) $m[2]);
        }
        if ($from > $to || $from >= $size) {
            status_header(416);
            header("Content-Range: bytes */$size");
            exit;
        }
        status_header(206);
        header("Content-Range: bytes $from-$to/$size");
    }
    while (ob_get_level()) {
        ob_end_clean();
    }
    header('Content-Type: video/mp4');
    header('Accept-Ranges: bytes');
    header('Content-Length: ' . ($to - $from + 1));
    header('Cache-Control: private, max-age=604800');
    header('X-Robots-Tag: noindex, nofollow, noarchive');
    header('X-Content-Type-Options: nosniff');
    $h = fopen($file, 'rb');
    fseek($h, $from);
    echo fread($h, $to - $from + 1);
    fclose($h);
    exit;
}

/**
 * The page is `page.html` beside this file, with five things filled in. It
 * shows no words at all: a goat before a turning void, a line to type the
 * passphrase on, and stars for buttons. What it is doing is carried in
 * `data-state` on its body. The logo is sent inside the page (a data: address)
 * so the page still loads nothing from anywhere.
 */
function goat_drop_page($nonce, $api, $door) {
    $dir = plugin_dir_path(__FILE__);
    $page = file_get_contents($dir . 'page.html');
    $logo = @file_get_contents($dir . 'logo.webp');
    return strtr($page, array(
        '{{NONCE}}' => esc_attr($nonce),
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
    echo '<p>In Shachiku: Check-ins &rarr; Add &rarr; <em>Set up paste from computer</em>. Enter this site&rsquo;s address and this setup code:</p>';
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
