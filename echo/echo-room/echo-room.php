<?php
/**
 * Plugin Name: Echo Room
 * Description: A small anonymous terminal chat at one short address on this site (default /04). Messages expire; nothing is stored in the database but three settings.
 * Version: 0.1.0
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

function echo_room_wipe() {
    $f = echo_room_state_file();
    if (is_file($f)) {
        @unlink($f);
    }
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
    $ip = (string) apply_filters('echo_room_ip', isset($_SERVER['REMOTE_ADDR']) ? $_SERVER['REMOTE_ADDR'] : '');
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
    $html = (string) file_get_contents(__DIR__ . '/index.html');
    // The page on disk is the one that goes on the pocket device, untouched. Here it only gains a
    // nonce for the strict policy below and, where this site needs it, a different API address.
    $html = str_replace(array('<style>', '<script>'), array('<style nonce="' . $nonce . '">', '<script nonce="' . $nonce . '">'), $html);
    if ($api !== '/api/echo') {
        $html = str_replace('"/api/echo"', wp_json_encode($api, JSON_UNESCAPED_SLASHES), $html);
    }
    echo_room_quiet_headers();
    header('Content-Type: text/html; charset=utf-8');
    header('X-Frame-Options: DENY');
    header("Content-Security-Policy: default-src 'none'; script-src 'nonce-$nonce'; style-src 'nonce-$nonce'; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'");
    echo $html;
    exit;
}

/**
 * /04 is the room and /api/echo is its API. On a site without pretty permalinks the same two
 * are ?echo-room=04 and ?echo-room=api. Every other address is left to WordPress.
 */
add_action('init', function () {
    $base = echo_room_base();
    if (isset($_GET['echo-room']) && is_string($_GET['echo-room'])) {
        if ($_GET['echo-room'] === 'api') {
            echo_room_serve_api();
        }
        if ($_GET['echo-room'] === echo_room_slug()) {
            echo_room_serve_page($base . '/?echo-room=api');
        }
        return;
    }
    $path = (string) parse_url(isset($_SERVER['REQUEST_URI']) ? $_SERVER['REQUEST_URI'] : '/', PHP_URL_PATH);
    if ($base !== '' && strpos($path, $base . '/') === 0) {
        $path = substr($path, strlen($base));
    }
    $path = '/' . trim($path, '/');
    if ($path === '/api/echo') {
        echo_room_serve_api();
    }
    if ($path === '/' . echo_room_slug()) {
        echo_room_serve_page($base . '/api/echo');
    }
}, 0);

// ------------------------------------------------------------------ Settings > Echo Room

add_action('admin_menu', function () {
    add_options_page('Echo Room', 'Echo Room', 'manage_options', 'echo-room', 'echo_room_admin');
});

function echo_room_admin() {
    if (!current_user_can('manage_options')) {
        return;
    }
    $note = '';
    if (isset($_POST['echo_room_do']) && check_admin_referer('echo_room')) {
        if ($_POST['echo_room_do'] === 'wipe') {
            echo_room_wipe();
            $note = 'The room is empty. Everyone in it has a new name.';
        } else {
            $slug = strtolower(trim((string) wp_unslash(isset($_POST['slug']) ? $_POST['slug'] : '')));
            if (preg_match('/^[a-z0-9][a-z0-9-]{0,31}$/', $slug)) {
                update_option('echo_room_slug', $slug, false);
            } else {
                $note = 'The address was not changed: use letters, digits and hyphens only. ';
            }
            update_option('echo_room_ttl', (string) max(5, min(1440, (int) (isset($_POST['ttl']) ? $_POST['ttl'] : 45))), false);
            update_option('echo_room_open', isset($_POST['open']) ? '1' : '0', false);
            $note .= 'Saved.';
        }
    }
    $cfg = echo_room_cfg();
    $url = home_url('/' . echo_room_slug());
    ?>
    <div class="wrap">
        <h1>Echo Room</h1>
        <?php if ($note !== '') : ?><div class="notice notice-success"><p><?php echo esc_html($note); ?></p></div><?php endif; ?>
        <p>The room is at <a href="<?php echo esc_url($url); ?>" target="_blank" rel="noopener"><code><?php echo esc_html($url); ?></code></a>.
           If that address shows your site's "not found" page, use
           <code><?php echo esc_html(home_url('/?echo-room=' . echo_room_slug())); ?></code> or turn on pretty permalinks.</p>
        <form method="post">
            <?php wp_nonce_field('echo_room'); ?>
            <input type="hidden" name="echo_room_do" value="save">
            <table class="form-table" role="presentation">
                <tr><th scope="row"><label for="er-slug">Address</label></th>
                    <td><code><?php echo esc_html(home_url('/')); ?></code><input id="er-slug" name="slug" type="text" class="regular-text" style="width:10em" value="<?php echo esc_attr(echo_room_slug()); ?>"></td></tr>
                <tr><th scope="row"><label for="er-ttl">Messages last</label></th>
                    <td><input id="er-ttl" name="ttl" type="number" min="5" max="1440" value="<?php echo esc_attr((string) ($cfg['ttl'] / 60)); ?>"> minutes</td></tr>
                <tr><th scope="row">Open</th>
                    <td><label><input name="open" type="checkbox" <?php checked($cfg['open']); ?>> Accept new messages</label>
                        <p class="description">Untick to close the frequency: the page still loads, nothing new can be sent.</p></td></tr>
            </table>
            <?php submit_button('Save'); ?>
        </form>
        <form method="post">
            <?php wp_nonce_field('echo_room'); ?>
            <input type="hidden" name="echo_room_do" value="wipe">
            <?php submit_button('Wipe the room now', 'delete'); ?>
        </form>
    </div>
    <?php
}

register_deactivation_hook(__FILE__, 'echo_room_wipe');
register_uninstall_hook(__FILE__, 'echo_room_uninstall');
function echo_room_uninstall() {
    echo_room_wipe();
    $up = wp_upload_dir(null, false);
    $dir = trailingslashit($up['basedir']) . 'echo-room';
    @unlink($dir . '/index.html');
    @rmdir($dir);
    delete_option('echo_room_slug');
    delete_option('echo_room_ttl');
    delete_option('echo_room_open');
}
