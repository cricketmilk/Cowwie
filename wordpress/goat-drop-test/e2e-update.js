// Updates that wait for the phone, against the local site.
//
// Serves a stand-in release list and zip, then checks that the site holds the
// release without offering it, that only the paired phone can approve it and
// only by naming the exact file, and that a changed file or a lapsed approval
// installs nothing. The upgrade itself is never run.
//
// The test site needs, in an mu-plugin: GOAT_DROP_RELEASES_URL = http://127.0.0.1:8089/releases.json,
// GOAT_DROP_DOWNLOAD_BASE = http://127.0.0.1:8089/dl/, and 127.0.0.1:8089 allowed for safe requests.
//
// usage: node e2e-update.js <dir containing wordpress/> <file written by DropLiveTest> <plugin dir>
const http = require('http');
const fs = require('fs');
const os = require('os');
const path = require('path');
const crypto = require('crypto');
const { execSync, execFileSync } = require('child_process');

const SITE = 'http://127.0.0.1:8088';
const [wp, phoneFile, pluginDir] = process.argv.slice(2);
const [, , channel, , take] = fs.readFileSync(phoneFile, 'utf8').trim().split('\n');
let fails = 0; const ok = (name, cond, extra) => { console.log((cond ? '  ok   ' : '  FAIL ') + name + (cond ? '' : '  ' + JSON.stringify(extra))); if (!cond) fails++; };
const php = (code) => execSync(`php -r 'define("WP_USE_THEMES",false); require "${wp}/wordpress/wp-load.php"; ${code}'`).toString();
const api = async (route, body) => { const r = await fetch(`${SITE}/?rest_route=/goat-drop/v1/c/${route}`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }); return [r.status, await r.json().catch(() => ({}))]; };
const offered = () => JSON.parse(php(`require_once ABSPATH . "wp-admin/includes/plugin.php"; $d = get_plugin_data(WP_PLUGIN_DIR . "/goat-drop/goat-drop.php", false, false); echo json_encode(array("uri" => $d["UpdateURI"], "u" => apply_filters("update_plugins_github.com", false, $d, "goat-drop/goat-drop.php", array())));`));
const pre = (pkg) => JSON.parse(php(`$r = apply_filters("upgrader_pre_download", false, "${pkg}", null); echo json_encode(is_wp_error($r) ? array("error" => $r->get_error_code()) : array("sha" => is_string($r) ? hash_file("sha256", $r) : null));`));
const clear = () => php(`goat_drop_update_forget(); delete_option("goat_drop_update_skip"); delete_transient("goat_drop_looked"); global $wpdb; foreach ($wpdb->get_col("SELECT option_name FROM $wpdb->options WHERE option_name LIKE \\"_transient_goat_drop_r_%\\"") as $n) { delete_transient(substr($n, 11)); }`);

/** This plugin, zipped as a release would be, claiming to be [version]. */
function release(version, mutate) {
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'gd-rel-')), dir = path.join(tmp, 'goat-drop');
  fs.cpSync(fs.realpathSync(pluginDir), dir, { recursive: true });
  const main = path.join(dir, 'goat-drop.php');
  fs.writeFileSync(main, fs.readFileSync(main, 'utf8').replace(/^( \* Version: ).*$/m, '$1' + version));
  if (mutate) mutate(tmp);
  execFileSync('zip', ['-qr', 'out.zip', '.', '-x', 'out.zip'], { cwd: tmp });
  return fs.readFileSync(path.join(tmp, 'out.zip'));
}

(async () => {
  const zips = { '9.9.9': release('9.9.9'), '9.9.8': release('9.9.8'), '9.9.7': release('9.9.7', (t) => fs.writeFileSync(path.join(t, 'extra.php'), '<?php // not ours')) };
  const sha = (v) => crypto.createHash('sha256').update(zips[v]).digest('hex');
  let list = [];
  const rel = (v, url) => ({ tag_name: 'goat-drop-v' + v, draft: false, prerelease: false, published_at: '2026-12-09T12:00:00Z', assets: [{ name: 'goat-drop.zip', browser_download_url: url || `http://127.0.0.1:8089/dl/goat-drop-v${v}/goat-drop.zip` }] });
  const server = http.createServer((req, res) => {
    const m = /^\/(?:dl|elsewhere)\/goat-drop-v([\d.]+)\/goat-drop\.zip$/.exec(req.url);
    if (req.url.startsWith('/releases.json')) { res.setHeader('Content-Type', 'application/json'); res.end(JSON.stringify(list)); }
    else if (m && zips[m[1]]) { res.setHeader('Content-Type', 'application/zip'); res.end(zips[m[1]]); }
    else { res.statusCode = 404; res.end(); }
  }).listen(8089, '127.0.0.1');
  const look = async () => { php('delete_transient("goat_drop_looked");'); return api(`${channel}/update`, { take, look: true }); };
  clear();

  ok('the plugin names where its updates come from', offered().uri === 'https://github.com/cricketmilk/Cowwie', offered());
  let [s, j] = await look();
  ok('with no release there is nothing waiting', s === 200 && j.waiting === null && typeof j.current === 'string', [s, j]);

  // --- releases that must not be taken
  list = [rel('9.9.9', 'http://127.0.0.1:8089/elsewhere/goat-drop-v9.9.9/goat-drop.zip'), { ...rel('9.9.9'), tag_name: 'v9.9.9' }, { ...rel('9.9.9'), prerelease: true }, rel('0.0.1')];
  [s, j] = await look();
  ok('a download from elsewhere, another tag, a prerelease or an older version is passed over', j.waiting === null, j);
  list = [rel('9.9.7')];
  [s, j] = await look();
  ok('a zip holding anything outside the plugin folder is not held', j.waiting === null, j);

  // --- held, and not offered
  list = [rel('9.9.8')];
  [s, j] = await look();
  ok('a new release is held, with its fingerprint', j.waiting && j.waiting.version === '9.9.8' && j.waiting.sha256 === sha('9.9.8') && j.waiting.published === '2026-12-09T12:00:00Z', j);
  ok('but WordPress is offered nothing', offered().u === false, offered());
  ok('and it cannot be installed', pre('goat-drop-held://9.9.8').error === 'goat_drop_not_approved', pre('goat-drop-held://9.9.8'));
  [s, j] = await api(`${channel}/take`, { take });
  ok('the phone hears of it when it collects', s === 200 && j.update && j.update.version === '9.9.8' && j.update.sha256 === sha('9.9.8'), j);
  list = [rel('9.9.9'), rel('9.9.8')];
  [s, j] = await look();
  ok('a newer release takes its place', j.waiting && j.waiting.version === '9.9.9' && j.waiting.sha256 === sha('9.9.9'), j);

  // --- only the phone, and only this file
  [s] = await api(`${channel}/update`, { take: take.slice(0, -1) + (take.endsWith('x') ? 'y' : 'x') });
  ok('nobody but the phone is told', s === 403, s);
  [s] = await api(`${channel}/update/decide`, { take: 'nope', version: '9.9.9', sha256: sha('9.9.9'), approve: true });
  ok('nobody but the phone can approve', s === 403 && offered().u === false, s);
  [s] = await api(`${channel}/update/decide`, { take, version: '9.9.9', sha256: sha('9.9.8'), approve: true });
  ok('an approval naming another file is refused', s === 409 && offered().u === false, s);
  [s] = await api(`${channel}/update/decide`, { take, version: '9.9.8', sha256: sha('9.9.9'), approve: true });
  ok('as is one naming another version', s === 409 && offered().u === false, s);

  // --- approved
  [s, j] = await api(`${channel}/update/decide`, { take, version: '9.9.9', sha256: sha('9.9.9'), approve: true });
  const u = offered().u;
  ok('the phone approves, and WordPress is offered exactly that', s === 200 && j.approved === true && u && u.version === '9.9.9' && u.package === 'goat-drop-held://9.9.9' && u.slug === 'goat-drop', [s, j, u]);
  ok('what would be installed is the approved file', pre('goat-drop-held://9.9.9').sha === sha('9.9.9'), pre('goat-drop-held://9.9.9'));
  ok('other packages are left to WordPress', pre('https://downloads.wordpress.org/plugin/x.zip').sha === null);
  [s, j] = await api(`${channel}/take`, { take });
  ok('once approved the phone is not asked again', j.update === undefined, j);

  // --- a changed file, a lapsed approval
  php('$h = get_option("goat_drop_update"); file_put_contents($h["file"], "x", FILE_APPEND);');
  ok('a held file that has changed since is not installed', pre('goat-drop-held://9.9.9').error === 'goat_drop_changed', pre('goat-drop-held://9.9.9'));
  clear(); await look(); await api(`${channel}/update/decide`, { take, version: '9.9.9', sha256: sha('9.9.9'), approve: true });
  php('$h = get_option("goat_drop_update"); $h["approved"] = time() - 90000; update_option("goat_drop_update", $h, false);');
  ok('an approval lapses after a day', offered().u === false && pre('goat-drop-held://9.9.9').error === 'goat_drop_not_approved', offered());
  [s, j] = await api(`${channel}/take`, { take });
  ok('and the phone is asked again', j.update && j.update.version === '9.9.9', j);

  // --- dismissed
  [s, j] = await api(`${channel}/update/decide`, { take, version: '9.9.9', sha256: sha('9.9.9'), approve: false });
  const gone = php('echo json_encode(array(get_option("goat_drop_update"), glob(wp_upload_dir()["basedir"] . "/goat-drop-held/*.zip")));');
  ok('dismissed, the file is let go', s === 200 && j.approved === false && gone === '[false,[]]', gone);
  [s, j] = await look();
  ok('and that version is not fetched again', j.waiting === null, j);

  clear(); server.close();
  console.log(fails ? `\n${fails} FAILED` : '\nall passed');
  process.exit(fails ? 1 : 0);
})();
