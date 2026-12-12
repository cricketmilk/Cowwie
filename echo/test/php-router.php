<?php
// Test only: puts echo-core.php behind PHP's built-in server with no WordPress, so
// test/api-test.js can hold the PHP and the Node rooms to the same behaviour.
//   ECHO_STATE=/tmp/x/state.php php -S 127.0.0.1:8041 test/php-router.php
require __DIR__ . '/../echo-room/echo-core.php';
$path = parse_url($_SERVER['REQUEST_URI'], PHP_URL_PATH);
if ($path !== '/api/echo') {
    header('Content-Type: text/html; charset=utf-8');
    echo preg_replace('/^<\?php[^\n]*\n/', '', file_get_contents(__DIR__ . '/../echo-room/room.php'));
    return;
}
$cfg = array();
if (getenv('ECHO_GAP_MS')) { $cfg['gap'] = (int) getenv('ECHO_GAP_MS'); }
if (getenv('ECHO_OPEN') === '0') { $cfg['open'] = false; }
list($status, $body) = echo_room_request(getenv('ECHO_STATE'), $cfg, $_SERVER['REQUEST_METHOD'], $_GET,
    file_get_contents('php://input'), isset($_SERVER['CONTENT_TYPE']) ? $_SERVER['CONTENT_TYPE'] : '', $_SERVER['REMOTE_ADDR']);
http_response_code($status);
header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store');
echo json_encode($body, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
