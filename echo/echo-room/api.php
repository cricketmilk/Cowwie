<?php
/**
 * The quick door. The page polls every few seconds; answering through WordPress means starting
 * all of WordPress each time. This file answers the same two verbs with nothing loaded but the
 * room's own rules, from the small config the plugin writes at launch.
 *
 * If it cannot find that config (the room is not live, the time is up, or this site keeps its
 * uploads somewhere unusual) it says "not found", and the page falls back to /api/echo.
 */
require __DIR__ . '/echo-core.php';

function echo_room_not_here() {
    http_response_code(404);
    header('Cache-Control: no-store, max-age=0');
    exit;
}

$dir = dirname(__DIR__, 2) . '/uploads/echo-room';
$c = is_file($dir . '/config.php') ? json_decode((string) substr((string) @file_get_contents($dir . '/config.php'), strlen(ECHO_ROOM_GUARD)), true) : null;
if (!is_array($c) || empty($c['live']) || !isset($c['cfg']) || !is_array($c['cfg'])) {
    echo_room_not_here();
}
if (!empty($c['until']) && time() >= (int) $c['until']) {
    // Time is up. Remove what was said now; WordPress tidies its own settings when it is next asked.
    @unlink($dir . '/state.php');
    @unlink($dir . '/config.php');
    echo_room_not_here();
}

$h = isset($c['ip_header']) ? (string) $c['ip_header'] : '';
$ip = (string) ($h !== '' && !empty($_SERVER[$h]) ? $_SERVER[$h] : (isset($_SERVER['REMOTE_ADDR']) ? $_SERVER['REMOTE_ADDR'] : ''));
list($status, $body) = echo_room_request(
    $dir . '/state.php', $c['cfg'],
    isset($_SERVER['REQUEST_METHOD']) ? $_SERVER['REQUEST_METHOD'] : 'GET', $_GET,
    (string) file_get_contents('php://input'), isset($_SERVER['CONTENT_TYPE']) ? $_SERVER['CONTENT_TYPE'] : '', $ip
);
http_response_code($status);
header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store, max-age=0');
header('X-Robots-Tag: noindex, nofollow, noarchive');
header('X-Content-Type-Options: nosniff');
echo json_encode($body, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
