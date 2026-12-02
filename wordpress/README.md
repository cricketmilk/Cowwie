# Goat Drop

A WordPress plugin that puts a hidden paste page on your own site, so a list
copied out of Excel on one computer reaches Shachiku on the phone
without the site (or anyone else) being able to read it.

## How it works

1. The phone pairs once, using the setup code on the plugin's settings screen.
   It makes a random channel id, a random AES-256 key and a random take-secret,
   and tells the site only the channel and a hash of the take-secret.
2. The app shows a link: `https://your.site/?goat-drop=<slug>#<channel>.<key>`.
   Everything after `#` stays in the browser; browsers never send it.
3. On the other computer the page encrypts what is pasted (AES-256-GCM, in the
   browser) and posts the ciphertext. The site keeps it in a transient for at
   most 15 minutes.
4. The phone proves it holds the take-secret, receives the ciphertext, decrypts
   it and shows the usual "Add new hires" preview. The site deletes it as it is
   handed over.

## What the page looks like

No words. A film of a turning field of stars fills the page, with the mark in
the middle of it; under it is a line to type the passphrase on. Press Enter, or
click the mark. The centre darkens and what you paste shows inside it; a gold
star at its foot counts the rows, and clicking it (or Ctrl+Enter) sends them,
which pulls them into the middle. The film turns faster while something goes
in, goes red when a passphrase is wrong or a send fails, and flares when one
lands. The small star beside the passphrase line is "remember on this
computer".

Ringed stars sit at six points around the mark. Each does one thing, and shows
its sign when the pointer finds it:

- top left: the music, off and on (the choice is remembered);
- top right: the label maker;
- right: fill in names (see *Fill in names* below);
- bottom right: full screen;
- bottom left: forget this computer (there only when it is remembered);
- left: the pencil, which sends what you type as a note about a case instead
  of a hire list (see *A note about a case* below).

**The music** is not a recording. The page makes it as it plays: a low drone,
slow chords in one bright scale that melt into each other, and an occasional
bell, through a long echo. It never repeats exactly and adds nothing to
download. Browsers allow sound only after a first click or key press, so it
fades in then. A bell rings when the void opens and three when a paste lands.

**The film** is `void.mp4` (five seconds, cut to loop without a seam). It is
sent through the page's own secret address (`&v`), not from the plugin's
folder, and the page may load media from nowhere else.

For tools that cannot see: every control has a label for screen readers, and
`<body data-state>` is one of `locked`, `checking`, `denied`, `open`,
`sending`, `sent`, `failed`, `gone`. The page is `page.html`, filled in by
`goat-drop.php`; the logo is sent inside it, so apart from the film it loads nothing at all.

## The passphrase door

The link is long because it carries the key. If you would rather type than
carry a link to the other computer, the plugin also answers at a short address,
`https://your.site/?d=<six characters>`, which asks for a passphrase.

- The app draws six words from a 2,048-word list (66 bits) and shows them with
  the short address.
- Key and channel are *derived* from the passphrase: PBKDF2-HMAC-SHA256,
  600,000 rounds, salted with the door, 48 bytes out (32 key, 16 channel). The
  phone does this when it pairs; the page does the same in the browser when the
  passphrase is typed. The passphrase itself is never sent.
- Before showing the paste box the page asks the site whether that channel is
  paired, so a mistyped passphrase is caught at once (a few tries per ten
  minutes).
- *Remember on this computer* keeps the derived channel and key in that
  browser's local storage so the next visit needs no typing; *Forget this
  computer* removes it. Leave it unticked on a shared machine.
- The link and the passphrase open the same pairing. *New passphrase* in the
  app replaces both.

A typed passphrase is weaker than a random 256-bit key, which is why it is six
words and why the derivation is slow: someone who took over the site and kept
the channel id would still need on the order of 2^66 slow guesses.

What the site ever holds: a random slug, the current setup code, per-channel
hashes, and ciphertext that expires. No key, no plaintext, no content in logs.

## Install

1. Zip the `goat-drop` folder (or use the `goat-drop.zip` you were given).
2. wp-admin → Plugins → Add New → Upload Plugin → choose the zip → Activate.
3. Settings → Goat Drop shows the setup code.
4. In the app: Check-ins → Add → *Set up paste from computer*; enter the site's
   address and the code. Send yourself the link it shows and bookmark it on the
   other computer.

The page lives at `/?goat-drop=<slug>` and the API at `/?rest_route=/goat-drop/v1/…`,
so neither depends on the site's permalink settings. If a security plugin or
the host blocks the REST API for visitors who are not logged in, the routes
under `goat-drop/v1` need to be allowed.

*Unpair everything* on the settings screen retires every link and moves the
page to a new address. Deleting the plugin removes everything it stored.

## The label maker

The small outlined tag at the bottom left of the paste page opens a second page
(the same address with `&labels` on the end) that turns rows copied from Excel
into a Word file for Avery 5216 file-folder labels: 4 x 6 in sheets of seven,
each label 3-7/16 x 2/3 in. (5202 and 5215 are the same sheet.)

Paste columns in this order, with or without the header row:

    EMPLOYEE #   LAST   FIRST   SSN   HIRE DATE
    EMPLOYEE #   LAST   FIRST   HIRE DATE          (SSN left open, to type or paste in Word)

Each label reads `LAST, FIRST` over the SSN on the left, and the employee
number over the hire date on the right. The star makes `labels.docx`.

- **Nothing is sent.** The file is built by the page's own script and handed to
  the browser's download folder. The page is served with
  `Content-Security-Policy: connect-src 'none'`, so the browser refuses any
  request the page could make, to this site or any other. The site never
  receives, holds or logs a row. Leaving the page clears the box.
- **Why it lines up.** The file is one table with fixed column widths, rows of
  exactly 2/3 in that cannot grow, split or wrap, zero cell padding and zero
  paragraph spacing, on a 4 x 6 in page whose margins put the first row where
  the first label is. Nothing in it depends on Word's defaults.
- **Print at 100 %** ("Actual size", never "Fit"), paper size 4 x 6.
- **Nudge once.** Printers feed small sheets a little differently. Tick the
  outline box, print on plain paper, hold it against a label sheet to the
  light, and move it with the two arrows (inches; + is down / right). The two
  numbers are remembered on that computer; they are the only thing that is.
- The sheet is assumed centred: 2/3 in above the first label, 9/32 in each
  side. That is derived from the label and sheet sizes, not read from an Avery
  specification, which is what the plain-paper test is for.

### Nameplates (Avery 5871)

The `5871` button at the top of the label maker switches to nameplate cards:
a letter sheet of ten, each 3.5 x 2 in (5371 and 8371 are the same sheet).
Paste three columns, with or without the header row:

    NAME   POSITION   DEPARTMENT

Each card is centred both ways: the name large and bold, the position in
italics under it, the department in small spaced capitals at the foot. Every
line is measured in the browser with the real typeface (Georgia) and brought
down only as far as it must to fit on one line with room either side, so short
names are set large and long ones still fit.

The star box scatters faint, thinly drawn gold four-pointed stars across the
whole sheet, each turned its own way; the scatter is new each visit. They sit
in the page header behind the text, so they never move the cards. Untick it
for plain cards. The outline box, the two nudges (kept separately for each
sheet) and the no-sending rule work exactly as for the labels. The file is
`nameplates.docx`.

## A note about a case

The phone app keeps leave and injury cases under made-up placeholders, never
names (see *Cases* in the main README). To add to one from this computer, open
the page, click the pencil star on the left (the send star turns pale while it
is on), type a line such as

    maple lantern cleared full duty 12/20

and send it. It is encrypted and collected exactly like a pasted hire list;
the only difference is a mark on its first line, inside the encryption, that
tells the phone to hold it under Cases for you to look over and file. Click
the pencil again to go back to pasting hire lists. Start the line with the
placeholder, and do not type a real name.

## Fill in names

The workbook the phone makes from Cases lists people under their placeholders.
The star on the right opens a page that writes the names in, on this computer:

1. Drop in the workbook (or click to choose it).
2. Paste your key, one person to a line: the placeholder, a tab, the name.
   Two columns copied from Excel are exactly that. A header row is ignored.
3. Click the star. A copy called `<workbook> (names).xlsx` is downloaded with
   every placeholder replaced, wherever it appears, in any letter case. The
   page then says how many people it named and lists anyone still under a
   placeholder because they were not in your key.

Like the label maker, this page is served forbidden to connect to anything
(`connect-src 'none'`): the workbook, the key and the names are read and
written inside the tab and cannot be sent. Nothing is kept; the key is gone
when you leave the page. The key itself lives wherever you keep it. The site
and the phone never see it. The file is `names.html`.

## Limits

One drop is at most about 200 KB of text; five may wait on a channel; five
phones may be paired; sends, takes and pairing attempts are rate-limited per
address.

## Test

`goat-drop-test/e2e.js` drives the plugin and the page (in Chromium) against a
real local WordPress and checks, among other things, that neither a name nor
the key appears in any request or anywhere in the site's database.
`goat-drop-test/e2e-passphrase.js` is the door: it types the passphrase a
really-paired phone holds (written out by the app's `DropLiveTest`) and checks
that what arrives decrypts with that phone's key.
`goat-drop-test/e2e-labels.js <door> <dir>` is the label maker: it pastes rows,
downloads the Word file, and has the page try to send data out by every route
to confirm the browser refuses each one.
`goat-drop-test/e2e-names.js <door> <cases.xlsx> <dir>` is fill in names: it
drops in a workbook the app really wrote (the app's `CasesTest` writes one to
`CASES_OUT`), pastes a key, and checks that only the placeholders changed and
that no request was made.

```bash
# a throwaway WordPress on SQLite, served at 127.0.0.1:8088, with this folder's
# goat-drop linked into wp-content/plugins and activated; then:
node goat-drop-test/e2e.js <dir containing wordpress/> <dir for screenshots>
```

The phone's side of the same exchange is `DropLiveTest` in the app's unit
tests; it runs when `GOAT_DROP_SITE` and `GOAT_DROP_CODE` are set, and writes
what the phone holds to `GOAT_DROP_OUT` for the passphrase test.
