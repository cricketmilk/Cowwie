# Speqi Freqi

*Curio comms for the curious. Get close. Say hi.*

An anonymous chat at one short address. Strangers nearby are pulled in
by a Wi-Fi name, a shared image or a sticker; nobody installs anything; what is
said expires. The room does not exist until you launch it from your phone, and
it is gone the moment you say so. It runs on your website today and is built so
the same page moves onto a pocket device (Raspberry Pi Zero 2 W, later an
ESP32-S3) unchanged.

```
echo-room/          the WordPress plugin (this is what goes on the site)
  room.php          the whole room: one page, 240 KB with its pictures and lettering inside, nothing loaded from anywhere
  echo-core.php     the rules of the room; no WordPress in it
  api.php           the quick door: the same API without starting WordPress
  echo-room.php     launch and vanish, /04 and /api/echo, the phone's control address, the settings screen
art/                the artwork, the page's source, and build.py which puts them together into room.php
android/            the phone app: launch, edit, vanish, hotspot name, share card
pocket/server.js    the same room for a Pi, in memory, Node built-ins only
lure/card.html      makes the share card, the sticker and the Wi-Fi name
test/               one test that every implementation must pass, and a two-phone browser test
```

## The look

The page is built to the chat mock-up in `art/source-chat.gif`: a cream frame,
the *Speqi Freqi* title strip with the cat looking over the edge, a rail of
faces down the left, bubbles in cream and red, the pill to type in, and three
tabs.

- **Squigglevision.** The source images are four-frame animations whose lines
  wobble. Every picture cut from them keeps its four frames, and everything
  the page draws itself (the frame, the panel, the bubbles, the buttons, the
  words) is redrawn through four matching wobbles, two a second: lines sway the
  most, words only slightly, so they stay easy to read.
  It stops for anyone whose phone asks for reduced motion.
- **Creatures.** Everyone who arrives is one of twelve (cat, ghost, raven,
  goat, frog, bunny, skull, moth, snake, dragon, owl, spider) with a number:
  *Moth 07*. It is drawn from the browser's session, so it survives a reload.
- **The rail** shows who is here now, you first on red. The **+** hands the
  room's address to the phone's share sheet.
- **Chat / Friends / Profile.** Friends lists who is here by name. Profile
  shows your creature and lets you be someone else.
- **Lettering** is Patrick Hand (Open Font License), inside the page.

To change the page, edit `art/page.src.html` and run `python3 art/build.py`.
To change the pictures, replace the source images, adjust the boxes at the top
of `build.py` if things have moved, and run `python3 art/build.py --cut`. The
creature names are listed in the same order in the page, `echo-core.php` and
`pocket/server.js`. The title art carries the words "Speqi Freqi" and
"Speqi Freqi"; the name beside the star is the one set in the app.

The folders and the plugin are still called `echo-room`; only what people see
is Speqi Freqi.

## The question at the door

Before the creatures, the door asks one question: "are you curious?". Yes leads on to the
creatures. No is answered with a goodnight, the page empties itself, and the visitor was never
counted. Where the host is its own network (the phone or the laptop), that device is then left
alone for ten minutes: no page, no chat, and no sign-in prompt. The question is `#qq` in
`art/page.src.html`.

## Choosing a creature

The door shows the twelve creatures and asks "who are you tonight?". Tapping one shows a line
written for that creature alone, and the button becomes "Come in as the Moth". Nobody is counted
as present until they have chosen and come in. Inside, the room announces each arrival in that
creature's own way ("Owl 57 arrived, and is listening."), the profile tab repeats the line for
the creature chosen, and "Choose another" leads back to the door. The number after the name is
still drawn by the room. The choice travels as `a` (0 to 11) beside the session in each request;
the lines themselves live in the page (`READ` and `CAME` in `art/page.src.html`).

## Put it on the site

1. `./build-zip.sh ~/echo-room.zip`, then in WordPress: Plugins > Add New >
   Upload Plugin, and activate. Nothing appears on the site: the room is not
   there yet.
2. Install the app (`android/`, below) and pair it: open Settings > Speqi Freqi
   on the phone and tap *pair this phone*, or point the phone's camera at the
   code on that screen, or paste the `echoroom://` line into the app.
3. In the app, set the details and press **Launch**.

Everything the app does can also be done from Settings > Speqi Freqi.

## There, or not there

- **Not launched**: `/04`, `/api/echo` and the control address answer with your
  site's ordinary "not found" page, exactly as if the plugin were not installed.
  The plugin's own files say "not found" too when asked for directly.
  The room is never in a menu, a sitemap, the site's search or a search engine
  (every answer says `noindex`), launched or not.
- **Launch** makes the page and the API exist. Choose a time (1, 3 or 8 hours)
  and the room takes itself down when it is up, in case you forget or the phone
  dies; or choose *never*.
- **Vanish** removes the page, the API, every message and every name at once.
  Phones that still have the page open go blank on their next poll, within a
  few seconds, and forget their session.
- **Wipe** empties the room and leaves it running.

A short address like `/04` can be guessed by someone trying addresses while the
room is live. That is the price of an address short enough to type from a Wi-Fi
name; when it is not live there is nothing to find.

If `/04` shows "not found" while live, the site is not using pretty permalinks;
`yourdomain.com/?echo-room=04` works everywhere.

The database holds the settings and the phone's key. The room's state is one
small file in `wp-content/uploads/echo-room/`, rewritten on every request and
deleted on vanish.

## The app

`android/` is a small Android app (Kotlin, Compose). `cd android && ./gradlew
assembleDebug` builds `app/build/outputs/apk/debug/app-debug.apk`; every push
also builds it on GitHub (Actions > the run > Artifacts).

- **Details**: the address, the name at the top of the page, an opening line
  everyone sees on arrival, how long messages last, whether new messages are
  accepted, and when the room takes itself down. Changes to a live room reach
  the open pages within a few seconds.
- **Launch / Save changes / Wipe messages / Vanish**, and a line showing how
  many are here and how much has been said.
- **Hotspot**: shows the name to use (the room's address, checked against the
  32-character limit), copies it and opens the phone's hotspot screen. Android
  does not let an ordinary app rename the hotspot, so the last step is yours:
  tap the hotspot's name and paste.
- **Vanish tile**: add *Vanish room* to the phone's quick-settings panel. It is
  lit while the room is live, and one tap takes the room down without opening
  the app.
- **Share card**: draws the card with the room's QR code and hands it to the
  share sheet, for Quick Share.

The app talks only to your site, at `POST /api/echo/control`, with the key from
the pairing line. Whoever has that key can launch, change and remove the room
and nothing else; *Make a new key* on the settings screen cuts a lost phone off.

## What it costs the site

The page asks for news every few seconds, and answering through WordPress means
starting all of WordPress each time. So at launch the plugin writes a small
config beside the state file, and the page polls `echo-room/api.php` instead,
which loads nothing but the room's own rules. On the test site that took a poll
from about 17 ms to about 1 ms; on a real site with a theme and other plugins
the gap is far wider. If that file cannot be used on your host the page notices
on its first poll and uses `/api/echo` through WordPress, with no setting to
change.

The page also slows down by itself: every 2.5 seconds while people are talking,
every 5 after 45 quiet seconds, every 8 after five quiet minutes, and not at
all while the tab is in the background.

## The API

Plain HTTP polling, so it survives the cut-down browsers that captive portals
open. Two verbs on one address:

| | |
|---|---|
| `GET /api/echo?s=<session>&since=<id>` | `{now, ttl, open, here, you, tag, note, who, messages:[{id, t, h, m}]}`. `tag` is the room's name, `note` its opening line, and `who` the handles of up to 24 of those present. `here` is the number of sessions that polled in the last 30 seconds; `you` is the caller's handle; `since` limits the answer to newer messages. |
| `POST /api/echo` with JSON `{"s":"<session>","m":"<text>"}` | `{ok, id}`, or `429 {error:"slow", wait:<ms>}`, `400` for nothing to say, `403` when closed, `415` if not JSON. |

- `<session>` is 32 hex characters the page makes up and keeps in the browser.
  The handle (`MOTH_07`, shown as *Moth 07*) is derived from it, so it survives a reload and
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
  the proxy's address. Name the header that carries the visitor's own with the
  `echo_room_ip_header` filter (for Cloudflare, `HTTP_CF_CONNECTING_IP`), then
  save or launch once so the quick door learns it.

## The lures

The app makes the Wi-Fi name and the share card. For stickers, open
`lure/card.html` in a browser on your own computer (it is a file, not part of
the site) and type the room's address.

| Lure | What the tool gives you | Use |
|---|---|---|
| Wi-Fi name | The address, checked against the 32-byte limit | Rename the phone's hotspot to it and keep the password on. The name is the sign; nobody joins. |
| Share card | A 1080 × 1350 PNG with the title art, the code and the address | Quick Share / AirDrop to nearby devices that are accepting. One send per place; people can decline. |
| Sticker | A one-inch PNG at 600 dpi, and a printable sheet of 48 | Laptop lid, phone case. |
| NFC tag | The full URL | Write it to a blank NTAG213 as a URL record with any NFC writer app. |

The shorter the address, the coarser and easier the QR code. `yourdomain.com/04`
is good; a short domain is better.

## You are the host

This is an open room on your domain. Whatever strangers type is, for 45
minutes, served from your site. The controls for that are Vanish, Wipe and the
switch for new messages, and they are the whole of the moderation: there is no
word filter and no banning. Look in on it while a lure is out, and let the
timer take it down when you are not around.

## Onto the pocket device

Try it on your computer first: `node pocket/server.js`, then
<http://localhost:8040>.

**Raspberry Pi Zero 2 W**

1. Copy `pocket/server.js` and `echo-room/room.php` into one folder on the Pi.
2. `sudo PORT=80 node server.js` (as a systemd service once it works).
3. `hostapd` makes the Pi an open Wi-Fi network; `dnsmasq` hands out addresses
   and answers every DNS name with the Pi's own (`address=/#/192.168.4.1`).
   The server already answers every path with the page, so the phone's
   "sign in to network" check opens the room by itself.

Messages live in memory there, so pulling the power empties the room.

**A rooted Android phone**

This is the whole idea in one pocket: no website, no internet, no password,
and nothing to install but the app. The phone's hotspot is open, its name is
the sign, joining it opens the room by itself, and guests can reach the room
and nothing else, so there is no data of yours to use. The phone needs no SIM
and no service.

1. Root the phone (unlocking its bootloader erases it) and install the app.
2. In the app: *Make this phone the room*, then *Start the room*. Allow root
   when asked.
3. Settings > Hotspot: name it, set Security to None, turn it on.

The room is inside the app (`Pocket.kt`: the same rules as `echo-core.php`,
a small web server, and the name service that answers every name with the
phone itself). Root is used for one thing: firewall rules that send guests'
name lookups and web requests to the room and drop everything else. They are
removed when the room ends and a restart clears them in any case. Without
root the room still runs, but people have to type its address.

**Your main phone as the remote.** With the room running, the host screen
shows a code. Put the two phones on one network (the simplest: the spare
joins your main phone's hotspot, which costs no data, since guests are cut
off from it), then scan the code with the main phone, or copy the line across.
The main phone's app then runs the room exactly as it runs the site's:
launch, change, wipe, vanish. Pairing is by address, so if the spare is given
a different address later, scan again.

`pocket/phone.sh` does the same from Termux, for anyone who would sooner not
install the app. (None of this has been on a real phone yet. The room, its
servers and the remote are tested as code; root, the hotspot and running in
the background are not.)

**A laptop**

The same server makes any laptop the room, with no website involved. It needs
[Node](https://nodejs.org) and this folder: `node pocket/server.js`. It prints
the addresses phones nearby can use and a code to scan, and takes a few words
typed at it: `wipe`, `close`, `open`, `name ...`, `note ...`, `who`, `quit`.
Closing the lid or quitting ends the room and everything in it.

How people reach it depends on whose Wi-Fi it is:

- **The laptop's own network, Linux.** `sudo pocket/laptop-hotspot.sh "SPEQI FREQI"`
  makes an open network with no internet behind it and answers every name with
  the laptop, so joining the network opens the room by itself. Nobody can use
  your data because there is none to use. (Written from NetworkManager's
  documented behaviour; not yet run on a real laptop.)
- **The laptop's own network, Windows.** Double-click `pocket\laptop-windows.cmd`
  (or run it with a name and a password: `laptop-windows.cmd "SPEQI FREQI" "speqifreqi"`).
  It turns on Windows' Mobile hotspot under that name, points the addresses
  phones test their connection with at the laptop, opens the firewall for the
  room, starts it, and prints a code that joins the Wi-Fi. A phone that scans
  it joins and should be shown the room by itself. Closing it puts the laptop
  back. Three things Windows does not allow: its hotspot always has a password
  (so the password is public here: in the code, or in the name), it shares the
  laptop's internet with guests, and it only turns on while the laptop is
  connected to something. (Not yet run on a real laptop. By hand: Settings >
  Network & internet > Mobile hotspot, then `set PORT=80` and
  `node pocket\server.js` in a terminal opened as administrator; the room is
  at `http://192.168.137.1`.)
- **Someone else's network** (your phone's hotspot, a cafe): join it with the
  laptop and hand out the printed address. Everyone has to be on that same
  network, and on your phone's hotspot that means giving out its password and
  your data.

**ESP32-S3**: serve `room.php` from flash, without its first line, and port the one function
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

# the plugin on a local WordPress (launch the room first), and two phones in a real browser
node test/api-test.js http://127.0.0.1:8088
node test/browser-test.js http://127.0.0.1:8088/04 <dir for the screenshot>

# not there, launched, changed, vanished (the room must not be live when it starts)
node test/control-test.js http://127.0.0.1:8088 '<pairing line>'

# the app: its logic, its screens drawn to android/app/build/outputs/roborazzi/,
# and, with ECHO_PAIR set, its own client against that same local site
cd android && ECHO_PAIR='<pairing line>' ./gradlew testDebugUnitTest
```

`echo-room/qrcode.js` is Kazuhiko Arase's QR Code Generator (MIT), unmodified.
