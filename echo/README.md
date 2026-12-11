# Echo Room

An anonymous terminal chat at one short address. Strangers nearby are pulled in
by a Wi-Fi name, a shared image or a sticker; nobody installs anything; what is
said expires. It runs on your website today and is built so the same page moves
onto a pocket device (Raspberry Pi Zero 2 W, later an ESP32-S3) unchanged.

This folder is its own project. It shares no code, settings or data with the
rest of the repository and can be lifted out into a repository of its own as is.

```
echo-room/          the WordPress plugin (this is what goes on the site)
  index.html        the whole room: one file, 6 KB, no fonts, no CDN, no images
  echo-core.php     the rules of the room; no WordPress in it
  echo-room.php     serves /04 and /api/echo, and the settings screen
pocket/server.js    the same room for a Pi, in memory, Node built-ins only
lure/card.html      makes the share card, the sticker and the Wi-Fi name
test/               one test that every implementation must pass, and a two-phone browser test
```

## Put it on the site

1. `./build-zip.sh ~/echo-room.zip`, then in WordPress: Plugins > Add New >
   Upload Plugin, and activate.
2. Open `yourdomain.com/04`. That is the room.
3. Settings > Echo Room has the three controls: the address (`04` by default),
   how long messages last (45 minutes by default), and **Open**. Untick Open to
   close the frequency; **Wipe the room now** empties it at once.

If `/04` shows the site's "not found" page, the site is not using pretty
permalinks; `yourdomain.com/?echo-room=04` works everywhere.

Nothing goes in the database but those three settings. The room's state is one
small file in `wp-content/uploads/echo-room/`, rewritten on every request and
deleted when the plugin is deactivated.

## The API

Plain HTTP polling, so it survives the cut-down browsers that captive portals
open. Two verbs on one address:

| | |
|---|---|
| `GET /api/echo?s=<session>&since=<id>` | `{now, ttl, open, here, you, messages:[{id, t, h, m}]}`. `here` is the number of sessions that polled in the last 30 seconds; `you` is the caller's handle; `since` limits the answer to newer messages. |
| `POST /api/echo` with JSON `{"s":"<session>","m":"<text>"}` | `{ok, id}`, or `429 {error:"slow", wait:<ms>}`, `400` for nothing to say, `403` when closed, `415` if not JSON. |

- `<session>` is 32 hex characters the page makes up and keeps in the browser.
  The handle (`WITNESS_09`) is derived from it, so it survives a reload and
  nobody else can speak under it.
- Kept: the last 40 messages, each for the time set. Text only: tags and
  control characters are removed, 200 characters, one line. The page writes
  messages as text, never as markup.
- Limits: one message every 3 seconds per session, and 8 messages per 20
  seconds per IP address whatever sessions it invents. (A plain 1-per-3-seconds
  per address would make a whole cafe on one Wi-Fi share a single turn.)
- Addresses and sessions are stored only as keyed hashes, for at most 30
  seconds after the last request.
- If the site sits behind a proxy or CDN, every visitor may appear to come from
  the proxy's address. Return the real one from the `echo_room_ip` filter.

## The lures

Open `lure/card.html` in a browser on your own computer (it is a file, not part
of the site) and type the room's address.

| Lure | What the tool gives you | Use |
|---|---|---|
| Wi-Fi name | The address, checked against the 32-byte limit | Rename the phone's hotspot to it and keep the password on. The name is the sign; nobody joins. |
| Share card | A 1080 × 1350 PNG with the code and the address | Quick Share / AirDrop to nearby devices that are accepting. One send per place; people can decline. |
| Sticker | A one-inch PNG at 600 dpi, and a printable sheet of 48 | Laptop lid, phone case. |
| NFC tag | The full URL | Write it to a blank NTAG213 as a URL record with any NFC writer app. |

The shorter the address, the coarser and easier the QR code. `yourdomain.com/04`
is good; a short domain is better.

## You are the host

This is an open room on your domain. Whatever strangers type is, for 45
minutes, served from your site. The controls for that are the Open switch and
the Wipe button, and they are the whole of the moderation: there is no word
filter and no banning. Look in on it while a lure is out, and close it when
you are not around.

## Onto the pocket device

Try it on your computer first: `node pocket/server.js`, then
<http://localhost:8040>.

**Raspberry Pi Zero 2 W**

1. Copy `pocket/server.js` and `echo-room/index.html` into one folder on the Pi.
2. `sudo PORT=80 node server.js` (as a systemd service once it works).
3. `hostapd` makes the Pi an open Wi-Fi network; `dnsmasq` hands out addresses
   and answers every DNS name with the Pi's own (`address=/#/192.168.4.1`).
   The server already answers every path with the page, so the phone's
   "sign in to network" check opens the room by itself.

Messages live in memory there, so pulling the power empties the room.

**ESP32-S3**: serve `index.html` from flash and port the one function
`room()` in `pocket/server.js` (about 60 lines; `echo-core.php` is the same
logic) to the device's web server. The page does not change.

## Tests

```bash
# the rules, against any implementation (start it with ECHO_GAP_MS=600; takes about 3 minutes)
ECHO_GAP_MS=600 node pocket/server.js &
node test/api-test.js http://127.0.0.1:8040

# the PHP core without WordPress
ECHO_GAP_MS=600 ECHO_STATE=/tmp/echo-state.php php -S 127.0.0.1:8041 test/php-router.php &
node test/api-test.js http://127.0.0.1:8041

# the plugin on a local WordPress, and two phones in a real browser
node test/api-test.js http://127.0.0.1:8088
node test/browser-test.js http://127.0.0.1:8088/04 <dir for the screenshot>
```

`lure/qrcode.js` is Kazuhiko Arase's QR Code Generator (MIT), unmodified.
