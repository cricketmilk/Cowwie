<?php
/**
 * The room itself: two verbs on one address, a short list of messages that
 * expire, and a head count. Nothing in this file knows about WordPress, so the
 * same rules can be read straight across to pocket/server.js (the Pi) or to a
 * C++ handler on an ESP32.
 *
 *   GET  /api/echo?s=<session>&since=<id>   the messages, who is here, who you are
 *   POST /api/echo  {"s":"<session>","m":"<text>"}
 *
 * State is one small file under a lock. No database, no accounts, no history.
 */

if (!defined('ECHO_ROOM_GUARD')) {
    // The state file is a .php that exits, so asking the web server for it gives nothing.
    define('ECHO_ROOM_GUARD', "<?php exit; ?>\n");
}

function echo_room_defaults() {
    return array(
        'open'         => true,   // false: readable, but nothing new is accepted
        'max'          => 40,     // messages kept
        'ttl'          => 2700,   // seconds a message lives
        'len'          => 200,    // characters per message
        'gap'          => 3000,   // ms between messages from one session
        'burst'        => 8,      // messages from one IP address...
        'burst_window' => 20000,  // ...within this many ms (a whole cafe can share an address)
        'presence'     => 30000,  // ms since last poll that still counts as here
        'tag'          => 'SPEQI FREQI', // the name at the top of the page
        'note'         => '',     // one line of your own in the opening lines
    );
}

function echo_room_now() {
    return (int) floor(microtime(true) * 1000);
}

function echo_room_words() {
    // The creatures on the page's avatar sheet, in its order.
    return array('CAT', 'GHOST', 'RAVEN', 'GOAT', 'FROG', 'BUNNY', 'SKULL', 'MOTH', 'SNAKE', 'DRAGON', 'OWL', 'SPIDER');
}

/** MOTH_07: the same for a session for as long as the room's secret lasts. */
function echo_room_handle($secret, $who, $pick = -1) {
    $h = hash_hmac('sha256', 'handle:' . $who, $secret, true);
    $words = echo_room_words();
    // The creature is the visitor's own choice where they made one; the number is always drawn for them.
    $word = $pick >= 0 && $pick < count($words) ? $words[$pick] : $words[ord($h[0]) % count($words)];
    return sprintf('%s_%02d', $word, ord($h[1]) % 100);
}

/** Plain text only: no tags, no control or direction-flipping characters, one line, capped. */
function echo_room_clean($s, $max) {
    if (!is_string($s) || strlen($s) > 4096 || preg_match('//u', $s) !== 1) {
        return '';
    }
    $s = preg_replace('/<\/?[a-z!][^>]*>?/iu', '', $s);
    $s = preg_replace('/[\p{Cc}\x{202A}-\x{202E}\x{2066}-\x{2069}]+/u', ' ', $s);
    $s = preg_replace('/(\p{M}{3})\p{M}+/u', '$1', $s);
    $s = trim(preg_replace('/\s+/u', ' ', $s));
    if (preg_match('/^.{0,' . (int) $max . '}/us', $s, $m)) {
        $s = trim($m[0]);
    }
    return $s;
}

function echo_room_fresh_state() {
    return array('k' => bin2hex(random_bytes(16)), 'last' => 0, 'm' => array(), 'p' => array(), 'q' => array(), 'r' => array());
}

/**
 * Answers one request. Returns array(http status, body to send as JSON).
 *
 * @param string $file   where the state lives
 * @param array  $cfg    overrides for echo_room_defaults()
 * @param string $method GET or POST
 * @param array  $query  the query string, parsed
 * @param string $raw    the request body
 * @param string $ctype  the request's Content-Type
 * @param string $ip     the caller's address
 */
function echo_room_request($file, $cfg, $method, $query, $raw, $ctype, $ip) {
    $cfg = array_merge(echo_room_defaults(), $cfg);
    $post = $method === 'POST';
    if (!$post && $method !== 'GET') {
        return array(405, array('error' => 'method'));
    }
    $tok = '';
    $text = '';
    if ($post) {
        // Insisting on JSON means another website cannot make a visitor's browser post here.
        if (stripos((string) $ctype, 'application/json') !== 0) {
            return array(415, array('error' => 'type'));
        }
        if (strlen((string) $raw) > 4096) {
            return array(413, array('error' => 'size'));
        }
        $in = json_decode((string) $raw, true);
        if (!is_array($in)) {
            return array(400, array('error' => 'json'));
        }
        $tok = isset($in['s']) ? $in['s'] : '';
        $text = echo_room_clean(isset($in['m']) ? $in['m'] : '', $cfg['len']);
        if ($text === '') {
            return array(400, array('error' => 'empty'));
        }
        if (!$cfg['open']) {
            return array(403, array('error' => 'closed'));
        }
    } else {
        $tok = isset($query['s']) ? $query['s'] : '';
    }
    if (!is_string($tok) || !preg_match('/^[a-f0-9]{32}$/', $tok)) {
        $tok = '';
    }
    // Which of the twelve creatures the visitor chose, counted from 0. Anything else means no choice.
    $pick = $post ? (isset($in['a']) ? $in['a'] : -1) : (isset($query['a']) ? $query['a'] : -1);
    $pick = (is_int($pick) || (is_string($pick) && preg_match('/^[0-9]{1,2}$/', $pick))) && (int) $pick >= 0 && (int) $pick < 12 ? (int) $pick : -1;
    $since = 0;
    if (!$post && isset($query['since']) && is_string($query['since']) && preg_match('/^[0-9]{1,15}$/', $query['since'])) {
        $since = (int) $query['since'];
    }

    $fp = @fopen($file, 'c+');
    if (!$fp) {
        return array(500, array('error' => 'state'));
    }
    flock($fp, LOCK_EX);
    $st = json_decode((string) substr((string) stream_get_contents($fp), strlen(ECHO_ROOM_GUARD)), true);
    if (!is_array($st) || empty($st['k']) || !isset($st['m'], $st['p'], $st['q'], $st['r'])) {
        $st = echo_room_fresh_state();
    }
    $now = echo_room_now();

    // Addresses and sessions are only ever stored as keyed hashes.
    $iph = 'i' . substr(hash_hmac('sha256', 'ip:' . $ip, $st['k']), 0, 16);
    $who = $tok !== '' ? 's' . substr(hash_hmac('sha256', 'tok:' . $tok, $st['k']), 0, 16) : $iph;
    if ($pick < 0 && isset($st['p'][$who][2])) {
        $pick = (int) $st['p'][$who][2];   // said nothing this time: who they chose to be before
    }
    $you = echo_room_handle($st['k'], $who, $pick);

    // Everything old falls away on every request; there is no other clean-up.
    $keep = array();
    foreach ($st['m'] as $m) {
        if ($m['t'] > $now - $cfg['ttl'] * 1000) {
            $keep[] = $m;
        }
    }
    $st['m'] = $keep;
    $from_ip = 0;
    foreach ($st['p'] as $k => $p) {
        if ($p[0] < $now - $cfg['presence']) {
            unset($st['p'][$k]);
        } elseif ($p[1] === $iph) {
            $from_ip++;
        }
    }
    foreach ($st['q'] as $k => $t) {
        if ($t < $now - $cfg['gap']) {
            unset($st['q'][$k]);
        }
    }
    foreach ($st['r'] as $k => $stamps) {
        $live = array();
        foreach ($stamps as $t) {
            if ($t > $now - $cfg['burst_window']) {
                $live[] = $t;
            }
        }
        if ($live) {
            $st['r'][$k] = $live;
        } else {
            unset($st['r'][$k]);
        }
    }

    // Here = sessions heard from lately. Capped so nobody can inflate the count much or grow the file.
    if (isset($st['p'][$who]) || (count($st['p']) < 500 && $from_ip < 60)) {
        $st['p'][$who] = array($now, $iph, $pick);
    }

    if ($post) {
        $wait = isset($st['q'][$who]) ? $st['q'][$who] + $cfg['gap'] - $now : 0;
        $stamps = isset($st['r'][$iph]) ? $st['r'][$iph] : array();
        if (count($stamps) >= $cfg['burst']) {
            $wait = max($wait, $stamps[0] + $cfg['burst_window'] - $now);
        }
        if ($wait > 0) {
            $out = array(429, array('error' => 'slow', 'wait' => $wait));
        } else {
            $id = max($now, $st['last'] + 1);
            $st['last'] = $id;
            $st['m'][] = array('id' => $id, 't' => $now, 'h' => $you, 'm' => $text);
            $st['m'] = array_slice($st['m'], -$cfg['max']);
            $st['q'][$who] = $now;
            $stamps[] = $now;
            $st['r'][$iph] = $stamps;
            // The creatures present, for the faces down the side of the page. Names only, and no more than two dozen.
        $who = array();
        foreach (array_slice($st['p'], 0, 24, true) as $k => $p) {
            $who[] = echo_room_handle($st['k'], (string) $k, isset($p[2]) ? (int) $p[2] : -1);
        }
        $out = array(200, array('ok' => true, 'id' => $id));
        }
    } else {
        $new = array();
        foreach ($st['m'] as $m) {
            if ($m['id'] > $since) {
                $new[] = $m;
            }
        }
        // The creatures present, for the faces down the side of the page. Names only, and no more than two dozen.
        $who = array();
        foreach (array_slice($st['p'], 0, 24, true) as $k => $p) {
            $who[] = echo_room_handle($st['k'], (string) $k, isset($p[2]) ? (int) $p[2] : -1);
        }
        $out = array(200, array(
            'now' => $now, 'ttl' => $cfg['ttl'] * 1000, 'open' => (bool) $cfg['open'],
            'here' => count($st['p']), 'you' => $you, 'tag' => (string) $cfg['tag'], 'note' => (string) $cfg['note'],
            'who' => $who, 'messages' => $new,
        ));
    }

    rewind($fp);
    ftruncate($fp, 0);
    fwrite($fp, ECHO_ROOM_GUARD . json_encode($st, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES));
    fflush($fp);
    flock($fp, LOCK_UN);
    fclose($fp);
    return $out;
}

/** How many are here and how much has been said, without counting the caller or changing anything. */
function echo_room_peek($file, $cfg) {
    $cfg = array_merge(echo_room_defaults(), $cfg);
    $raw = is_file($file) ? (string) @file_get_contents($file) : '';
    $st = json_decode((string) substr($raw, strlen(ECHO_ROOM_GUARD)), true);
    $here = 0;
    $said = 0;
    if (is_array($st) && isset($st['m'], $st['p'])) {
        $now = echo_room_now();
        foreach ($st['p'] as $p) {
            if ($p[0] >= $now - $cfg['presence']) {
                $here++;
            }
        }
        foreach ($st['m'] as $m) {
            if ($m['t'] > $now - $cfg['ttl'] * 1000) {
                $said++;
            }
        }
    }
    return array($here, $said);
}
