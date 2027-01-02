<?php
/**
 * Plugin Name: Speqi Freqi
 * Description: Curio comms for the curious. An anonymous chat room at one short address on this site, visible only while it is launched. Messages expire and nothing is kept.
 * Version: 0.8.1
 * Requires PHP: 7.2
 * License: MIT
 */

if (!defined('ABSPATH')) {
    exit;
}

require_once __DIR__ . '/echo-core.php';

function echo_room_slug() {
    $s = strtolower((string) get_option('echo_room_slug', '04'));
    return preg_match('/^[a-z0-9][a-z0-9-]{0,31}$/', $s) ? $s : '04';
}

function echo_room_cfg() {
    $min = (int) get_option('echo_room_ttl', 45);
    return array(
        'open' => get_option('echo_room_open', '1') === '1',
        'ttl'  => max(5, min(1440, $min)) * 60,
        'tag'  => (string) get_option('echo_room_tag', 'SPEQI FREQI'),
        'note' => (string) get_option('echo_room_note', ''),
    );
}

/** One file in uploads, made on first use. The folder gets an empty index so it cannot be listed. */
function echo_room_state_file() {
    $up = wp_upload_dir(null, false);
    $dir = trailingslashit($up['basedir']) . 'echo-room';
    if (!is_dir($dir)) {
        wp_mkdir_p($dir);
        @file_put_contents($dir . '/index.html', '');
    }
    return $dir . '/state.php';
}

/**
 * api.php answers polls without starting WordPress, so it cannot read the settings. This writes
 * what it needs beside the state file whenever something changes, and removes it when the room goes.
 */
function echo_room_sync() {
    $f = dirname(echo_room_state_file()) . '/config.php';
    if (get_option('echo_room_live', '0') !== '1') {
        if (is_file($f)) {
            @unlink($f);
        }
        return;
    }
    $c = array(
        'live' => true, 'until' => (int) get_option('echo_room_until', 0), 'cfg' => echo_room_cfg(),
        // Behind a proxy or CDN, name the header that carries the visitor's own address, e.g. HTTP_CF_CONNECTING_IP.
        'ip_header' => (string) apply_filters('echo_room_ip_header', ''),
    );
    @file_put_contents($f, ECHO_ROOM_GUARD . wp_json_encode($c, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES), LOCK_EX);
}

function echo_room_wipe() {
    $f = echo_room_state_file();
    if (is_file($f)) {
        @unlink($f);
    }
}

// ------------------------------------------------------------------ there, or not there

/**
 * The room exists only between a launch and a vanish. The rest of the time its
 * addresses are answered by WordPress exactly as they would be without this plugin.
 */
function echo_room_live() {
    if (get_option('echo_room_live', '0') !== '1') {
        return false;
    }
    $until = (int) get_option('echo_room_until', 0);
    if ($until > 0 && time() >= $until) {
        echo_room_vanish();
        return false;
    }
    return true;
}

/** $hours > 0: take itself down after that long, in case you forget. */
function echo_room_launch($hours) {
    if (get_option('echo_room_live', '0') !== '1') {
        echo_room_wipe();
    }
    update_option('echo_room_live', '1', false);
    update_option('echo_room_until', $hours > 0 ? (string) (time() + (int) round($hours * 3600)) : '0', false);
    echo_room_sync();
}

/** Gone: the page, the API, every message, every name. Pages still open blank themselves on their next poll. */
function echo_room_vanish() {
    update_option('echo_room_live', '0', false);
    update_option('echo_room_until', '0', false);
    echo_room_wipe();
    echo_room_sync();
}

/** Takes the details from the settings screen or the phone. Returns what was wrong, or ''. */
function echo_room_apply($in) {
    $bad = '';
    if (isset($in['slug'])) {
        $slug = strtolower(trim((string) $in['slug'], " \t\n/"));
        if (preg_match('/^[a-z0-9][a-z0-9-]{0,31}$/', $slug) && $slug !== 'api') {
            update_option('echo_room_slug', $slug, false);
        } else {
            $bad = 'The address was not changed: use letters, digits and hyphens only.';
        }
    }
    if (isset($in['tag'])) {
        $tag = strtoupper(echo_room_clean((string) $in['tag'], 24));
        update_option('echo_room_tag', $tag !== '' ? $tag : 'SPEQI FREQI', false);
    }
    if (isset($in['note'])) {
        update_option('echo_room_note', echo_room_clean((string) $in['note'], 120), false);
    }
    if (isset($in['ttl'])) {
        update_option('echo_room_ttl', (string) max(5, min(1440, (int) $in['ttl'])), false);
    }
    if (isset($in['open'])) {
        update_option('echo_room_open', $in['open'] ? '1' : '0', false);
    }
    echo_room_sync();
    return $bad;
}

// ------------------------------------------------------------------ the phone

/** The key the phone app holds. Whoever has it can launch, change and remove the room, and nothing else. */
function echo_room_key() {
    $k = (string) get_option('echo_room_key', '');
    if (strlen($k) !== 48) {
        $k = bin2hex(random_bytes(24));
        update_option('echo_room_key', $k, false);
    }
    return $k;
}

function echo_room_pair_link() {
    return 'echoroom://pair?u=' . rawurlencode(home_url('/')) . '&k=' . echo_room_key();
}

function echo_room_status($note = '') {
    $live = echo_room_live();
    $cfg = echo_room_cfg();
    list($here, $said) = $live ? echo_room_peek(echo_room_state_file(), $cfg) : array(0, 0);
    return array(
        'ok' => true, 'live' => $live, 'slug' => echo_room_slug(), 'tag' => $cfg['tag'], 'note' => $cfg['note'],
        'ttl' => (int) ($cfg['ttl'] / 60), 'open' => $cfg['open'],
        'until' => (int) get_option('echo_room_until', 0), 'now' => time(),
        'here' => $here, 'said' => $said, 'url' => home_url('/' . echo_room_slug()), 'problem' => $note,
    );
}

/**
 * POST {"key":"...","do":"status|save|launch|vanish|wipe", ...details}. Without the right
 * key this returns and the request falls through to the site's ordinary "not found".
 */
function echo_room_serve_control() {
    if (!isset($_SERVER['REQUEST_METHOD']) || $_SERVER['REQUEST_METHOD'] !== 'POST') {
        return;
    }
    $raw = (string) file_get_contents('php://input');
    $in = strlen($raw) <= 4096 ? json_decode($raw, true) : null;
    if (!is_array($in) || !isset($in['key']) || !is_string($in['key']) || !hash_equals(echo_room_key(), $in['key'])) {
        return;
    }
    $do = isset($in['do']) ? (string) $in['do'] : 'status';
    $bad = '';
    if ($do === 'save' || $do === 'launch') {
        $bad = echo_room_apply($in);
    }
    if ($do === 'launch' && $bad === '') {
        echo_room_launch(isset($in['hours']) ? max(0, min(72, (float) $in['hours'])) : 0);
    } elseif ($do === 'vanish') {
        echo_room_vanish();
    } elseif ($do === 'wipe') {
        echo_room_wipe();
    }
    echo_room_quiet_headers();
    header('Content-Type: application/json; charset=utf-8');
    echo wp_json_encode(echo_room_status($bad), JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
    exit;
}

/** The address WordPress is installed under, "" for the top of the domain. */
function echo_room_base() {
    return rtrim((string) parse_url(home_url('/'), PHP_URL_PATH), '/');
}

function echo_room_quiet_headers() {
    if (!defined('DONOTCACHEPAGE')) {
        define('DONOTCACHEPAGE', true);
    }
    nocache_headers();
    header('Cache-Control: no-store, max-age=0');
    header('X-Robots-Tag: noindex, nofollow, noarchive');
    header('Referrer-Policy: no-referrer');
    header('X-Content-Type-Options: nosniff');
}

function echo_room_serve_api() {
    $h = (string) apply_filters('echo_room_ip_header', '');
    $ip = (string) ($h !== '' && !empty($_SERVER[$h]) ? $_SERVER[$h] : (isset($_SERVER['REMOTE_ADDR']) ? $_SERVER['REMOTE_ADDR'] : ''));
    list($status, $body) = echo_room_request(
        echo_room_state_file(),
        echo_room_cfg(),
        isset($_SERVER['REQUEST_METHOD']) ? $_SERVER['REQUEST_METHOD'] : 'GET',
        wp_unslash($_GET),
        (string) file_get_contents('php://input'),
        isset($_SERVER['CONTENT_TYPE']) ? $_SERVER['CONTENT_TYPE'] : '',
        $ip
    );
    echo_room_quiet_headers();
    status_header($status);
    header('Content-Type: application/json; charset=utf-8');
    echo wp_json_encode($body, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
    exit;
}

function echo_room_serve_page($api) {
    $nonce = base64_encode(random_bytes(18));
    // The page on disk is the one that goes on the pocket device. Here it loses its guard line and gains a
    // nonce for the strict policy below, the quick door's address and, where this site needs it, a different API address.
    $html = (string) preg_replace('/^<\?php[^\n]*\n/', '', (string) file_get_contents(__DIR__ . '/room.php'));
    $fast = (string) parse_url(plugins_url('api.php', __FILE__), PHP_URL_PATH);
    if ($fast !== '' && is_file(dirname(echo_room_state_file()) . '/config.php')) {
        $html = str_replace('FAST=""', 'FAST=' . wp_json_encode($fast, JSON_UNESCAPED_SLASHES), $html);
    }
    $html = str_replace(array('<style>', '<script>'), array('<style nonce="' . $nonce . '">', '<script nonce="' . $nonce . '">'), $html);
    if ($api !== '/api/echo') {
        $html = str_replace('"/api/echo"', wp_json_encode($api, JSON_UNESCAPED_SLASHES), $html);
    }
    echo_room_quiet_headers();
    header('Content-Type: text/html; charset=utf-8');
    header('X-Frame-Options: DENY');
    header("Content-Security-Policy: default-src 'none'; script-src 'nonce-$nonce'; style-src 'nonce-$nonce'; img-src data:; font-src data:; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'");
    echo $html;
    exit;
}

/**
 * While the room is live, /04 is the room and /api/echo is its API. On a site without pretty
 * permalinks the same are ?echo-room=04 and ?echo-room=api. /api/echo/control (?echo-room=control)
 * is the phone's. Every other address, and all of these while the room is not live, is left to WordPress.
 */
add_action('init', function () {
    $base = echo_room_base();
    if (isset($_GET['echo-room']) && is_string($_GET['echo-room'])) {
        $want = $_GET['echo-room'] === 'api' ? 'api' : ($_GET['echo-room'] === 'control' ? 'control' : ($_GET['echo-room'] === echo_room_slug() ? 'page' : ''));
        $api = $base . '/?echo-room=api';
    } else {
        $path = (string) parse_url(isset($_SERVER['REQUEST_URI']) ? $_SERVER['REQUEST_URI'] : '/', PHP_URL_PATH);
        if ($base !== '' && strpos($path, $base . '/') === 0) {
            $path = substr($path, strlen($base));
        }
        $path = '/' . trim($path, '/');
        $want = $path === '/api/echo' ? 'api' : ($path === '/api/echo/control' ? 'control' : ($path === '/' . echo_room_slug() ? 'page' : ''));
        $api = $base . '/api/echo';
    }
    if ($want === 'control') {
        echo_room_serve_control();
    } elseif ($want !== '' && echo_room_live()) {
        if ($want === 'api') {
            echo_room_serve_api();
        }
        echo_room_serve_page($api);
    }
}, 0);

// ------------------------------------------------------------------ Settings > Speqi Freqi

add_action('admin_menu', function () {
    add_options_page('Speqi Freqi', 'Speqi Freqi', 'manage_options', 'echo-room', 'echo_room_admin');
});

function echo_room_admin() {
    if (!current_user_can('manage_options')) {
        return;
    }
    $note = '';
    if (isset($_POST['echo_room_do']) && check_admin_referer('echo_room')) {
        $do = (string) $_POST['echo_room_do'];
        if ($do === 'vanish') {
            echo_room_vanish();
            $note = 'Gone. The address now shows this site\'s ordinary "not found" page.';
        } elseif ($do === 'wipe') {
            echo_room_wipe();
            $note = 'The room is empty. Everyone in it has a new name.';
        } elseif ($do === 'newkey') {
            delete_option('echo_room_key');
            $note = 'New key made. The phone must be paired again.';
        } else {
            $in = wp_unslash($_POST);
            $in['open'] = isset($_POST['open']);
            $note = echo_room_apply($in);
            if ($do === 'launch' && $note === '') {
                echo_room_launch(max(0, min(72, (float) (isset($_POST['hours']) ? $_POST['hours'] : 0))));
                $note = 'The room is live.';
            } else {
                $note = trim($note . ' Saved.');
            }
        }
    }
    $live = echo_room_live();
    $cfg = echo_room_cfg();
    $url = home_url('/' . echo_room_slug());
    $until = (int) get_option('echo_room_until', 0);
    $pair = echo_room_pair_link();
    ?>
    <div class="wrap">
        <h1>Speqi Freqi</h1>
        <?php if ($note !== '') : ?><div class="notice notice-success"><p><?php echo esc_html($note); ?></p></div><?php endif; ?>
        <?php if ($live) : ?>
            <p><strong>Live</strong> at <a href="<?php echo esc_url($url); ?>" target="_blank" rel="noopener"><code><?php echo esc_html($url); ?></code></a><?php
                if ($until > 0) { echo ', until ' . esc_html(wp_date('H:i', $until)) . ' and then gone by itself'; } ?>.
               If that address shows "not found", use <code><?php echo esc_html(home_url('/?echo-room=' . echo_room_slug())); ?></code> or turn on pretty permalinks.</p>
        <?php else : ?>
            <p><strong>Not there.</strong> <code><?php echo esc_html($url); ?></code> shows this site's ordinary "not found" page until you launch the room, from here or from the phone.</p>
        <?php endif; ?>
        <form method="post">
            <?php wp_nonce_field('echo_room'); ?>
            <table class="form-table" role="presentation">
                <tr><th scope="row"><label for="er-slug">Address</label></th>
                    <td><code><?php echo esc_html(home_url('/')); ?></code><input id="er-slug" name="slug" type="text" style="width:10em" value="<?php echo esc_attr(echo_room_slug()); ?>"></td></tr>
                <tr><th scope="row"><label for="er-tag">Name</label></th>
                    <td><input id="er-tag" name="tag" type="text" maxlength="24" style="width:16em" value="<?php echo esc_attr($cfg['tag']); ?>"></td></tr>
                <tr><th scope="row"><label for="er-note">Opening line</label></th>
                    <td><input id="er-note" name="note" type="text" maxlength="120" class="regular-text" value="<?php echo esc_attr($cfg['note']); ?>">
                        <p class="description">Shown once to everyone who arrives. Leave empty for none.</p></td></tr>
                <tr><th scope="row"><label for="er-ttl">Messages last</label></th>
                    <td><input id="er-ttl" name="ttl" type="number" min="5" max="1440" value="<?php echo esc_attr((string) ($cfg['ttl'] / 60)); ?>"> minutes</td></tr>
                <tr><th scope="row">Open</th>
                    <td><label><input name="open" type="checkbox" <?php checked($cfg['open']); ?>> Accept new messages</label></td></tr>
                <tr><th scope="row"><label for="er-hours">Vanish by itself after</label></th>
                    <td><input id="er-hours" name="hours" type="number" min="0" max="72" step="0.5" value="3"> hours from launch (0 = only when you say)</td></tr>
            </table>
            <p class="submit">
                <button class="button button-primary" name="echo_room_do" value="save">Save</button>
                <button class="button" name="echo_room_do" value="launch"><?php echo $live ? 'Save and restart the timer' : 'Launch'; ?></button>
                <?php if ($live) : ?>
                    <button class="button" name="echo_room_do" value="wipe">Wipe the messages</button>
                    <button class="button button-link-delete" name="echo_room_do" value="vanish">Vanish now</button>
                <?php endif; ?>
            </p>
        </form>
        <h2>The phone</h2>
        <p>Open this screen on the phone and tap <a href="<?php echo esc_attr($pair); ?>">pair this phone</a>, or point the phone's camera at the code, or paste the line below into the app.
           Whoever holds it can launch, change and remove the room, so treat it as a password.</p>
        <div id="er-qr" style="background:#fff;display:inline-block;padding:8px"></div>
        <p><input type="text" readonly class="large-text code" value="<?php echo esc_attr($pair); ?>" onfocus="this.select()"></p>
        <form method="post">
            <?php wp_nonce_field('echo_room'); ?>
            <button class="button" name="echo_room_do" value="newkey">Make a new key (unpairs the phone)</button>
        </form>
        <script src="<?php echo esc_url(plugins_url('qrcode.js', __FILE__)); ?>"></script>
        <script>
        (function () { var q = qrcode(0, 'M'); q.addData(<?php echo wp_json_encode($pair); ?>); q.make();
          document.getElementById('er-qr').innerHTML = q.createSvgTag({ cellSize: 4, margin: 8, scalable: false }); })();
        </script>
    </div>
    <?php
}

register_deactivation_hook(__FILE__, 'echo_room_vanish');
register_uninstall_hook(__FILE__, 'echo_room_uninstall');
function echo_room_uninstall() {
    echo_room_wipe();
    $up = wp_upload_dir(null, false);
    $dir = trailingslashit($up['basedir']) . 'echo-room';
    @unlink($dir . '/index.html');
    @rmdir($dir);
    foreach (array('slug', 'ttl', 'open', 'tag', 'note', 'live', 'until', 'key') as $o) {
        delete_option('echo_room_' . $o);
    }
}
