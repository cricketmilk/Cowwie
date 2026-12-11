// Serves one stand-in release of the plugin on 127.0.0.1:8089, for the app's
// DropLiveTest to approve (GOAT_DROP_EXPECT_UPDATE=<version>). The test site
// must be pointed at it: see the note at the top of e2e-update.js.
//
// usage: node stand-in-release.js <plugin dir> <version>
const http = require('http');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { execFileSync } = require('child_process');
const [pluginDir, version] = process.argv.slice(2);
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'gd-rel-')), dir = path.join(tmp, 'goat-drop');
fs.cpSync(fs.realpathSync(pluginDir), dir, { recursive: true });
const main = path.join(dir, 'goat-drop.php');
fs.writeFileSync(main, fs.readFileSync(main, 'utf8').replace(/^( \* Version: ).*$/m, '$1' + version));
execFileSync('zip', ['-qr', 'out.zip', '.', '-x', 'out.zip'], { cwd: tmp });
const zip = fs.readFileSync(path.join(tmp, 'out.zip'));
const list = [{ tag_name: 'goat-drop-v' + version, draft: false, prerelease: false, published_at: new Date().toISOString(), assets: [{ name: 'goat-drop.zip', browser_download_url: `http://127.0.0.1:8089/dl/goat-drop-v${version}/goat-drop.zip` }] }];
http.createServer((req, res) => {
  if (req.url.startsWith('/releases.json')) { res.setHeader('Content-Type', 'application/json'); res.end(JSON.stringify(list)); }
  else if (req.url.startsWith('/dl/')) { res.setHeader('Content-Type', 'application/zip'); res.end(zip); }
  else { res.statusCode = 404; res.end(); }
}).listen(8089, '127.0.0.1', () => console.log('serving ' + version));
