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

No words. It is laid out like the title screen of a game: pure black, the mark
in the middle over a slowly turning ring of ink, and seven cut-out stickers
in a ring around it, a flame at the top. Under the mark is a line
to type the passphrase on; press Enter, or click the mark.

Each sticker opens one thing. They carry a number and nothing that says what
they are for:

| | Sticker | Opens |
|---|---|---|
| `0x01` | moth | a note about a case, sent to the phone (sealed until the passphrase is given) |
| `0x02` | eye seal | the label maker, on the 5216 label sheet |
| `0x03` | grimoire | a hire list, pasted and sent to the phone (sealed until the passphrase is given) |
| `0x04` | hand | the label maker, on the 5871 nameplate sheet |
| `0x05` | key | fill in names |
| `0x07` | hourglass | new hire check-ins, kept in a workbook on this computer |
| `0x06` | flame | lock, and forget this computer (sealed until the passphrase is given) |

Point at one and it stops still and lights crimson, a glow breathes behind it,
its number shows, and a ribbon of gold dust runs out to it from the centre. Click it and the camera falls into it until the ink closes
over; on the other side is what it keeps. Escape, or the small star in the
corner of the frame, comes back out. The two that send to the phone open on an
inked frame: paste or type into it, and the gold star at its foot counts the
rows and sends them (Ctrl+Enter also sends).

From the keyboard: `1` to `5` choose a sticker, the arrow keys walk round the
star, Enter goes in, Escape comes back, and Home (or `0`) recentres.

**The void** has no edge. Drag the dark to move through it, and it keeps
drifting after you let go; the pointer alone leans the view a little. From far
to near there are gold stars in three depths, rings of ink as soft washes,
mist streaking along one slow current that turns about the centre and drifts
inward, the turning ring behind the mark, and a little dust close to the eye,
each moving at its own speed. Now and then a star falls. All of it is drawn by
the page as it runs, so there is nothing to loop. The page comes up out of
black when it loads: the void, then the mark, then the stickers one by one.
The centre turns faster while something is going in, flares gold when it
lands, and reddens when a passphrase is wrong or a send fails.

**The stickers move like cardboard, on purpose.** Each is three drawings of
the same thing, stepped about six times a second, so its lines boil the way
hand-drawn animation does while it bobs slowly on its own clock. The mark, the
frame and the controls have their lines shifted on the same beat.

**The controls** sit at the bottom edge:

- bottom left, the compass: brings the camera back to the centre. When you
  have wandered it turns to point the way home and shows how far.
- the bell: the music, off and on (remembered).
- the corners: full screen.
- the eye: the veil. One click hides everything but the dark and hushes the
  music; click the closed eye, or press Escape, to bring it back.

To shut the page again and forget this computer, click the flame (`0x06`).

**The music** is not a recording. The page makes it as it plays: a low drone,
slow chords in one bright scale that melt into each other, and an occasional
bell, through a long echo. Each sticker rings its own note when found, paper
rustles on the way in and out, a bell rings when the door opens and three when
a send lands. Browsers allow sound only after a first click or key press, so
it fades in then.

**The drawings** are in `art/` (the seven stickers as three-frame strips, the
ring of ink, the controls). They are sent through the page's own secret
address (`&a=<name>`), not from the plugin's folder, and only those nine
names are answered. The page may load images from nowhere else.

For tools that cannot see: every control has a label for screen readers.
`<body data-state>` is one of `locked`, `checking`, `denied`, `open`,
`sending`, `sent`, `failed`, `gone`, and `<body data-view>` is `void` (the
star), `dive` (falling in) or `rite` (inside a frame). With "reduce motion"
set in the system, nothing drifts or boils. The page is `page.html`, filled in
by `goat-drop.php`; the mark is sent inside it.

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

1. Run `wordpress/build-zip.sh goat-drop.zip` (or use the `goat-drop.zip` you were given).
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

The eye seal (`0x02`) opens a second page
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

The hand (`0x04`) opens the label maker on nameplate cards (the `5871` button
at its top switches to them too):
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
the page, give the passphrase, click the moth (`0x01`), and type a line such as

    maple lantern cleared full duty 12/20

and send it. It is encrypted and collected exactly like a pasted hire list;
the only difference is a mark on its first line, inside the encryption, that
tells the phone to hold it under Cases for you to look over and file. Hire
lists go in through the grimoire instead. Start the line with the placeholder,
and do not type a real name.

## Fill in names

The workbook the phone makes from Cases lists people under their placeholders.
The key (`0x05`) opens a page that writes the names in, on this computer:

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

## New hire check-ins, without the phone

The hourglass (`0x07`) opens a page that tracks new hire check-ins on the work
computer. The roster lives in **one Excel workbook that you keep on that
computer**; the page is only the tool that reads it and writes it. Nothing is
stored in the browser and nothing touches the website: like the label maker,
the page is served forbidden to connect to anything. The workbook is the only
file the page ever writes.

- **The rows.** Paste rows copied out of Excel, four columns:
  **name** (last, first), **hire date**, **adjusted hire date**,
  **supervisor** (last, first). A header row is passed over. The adjusted
  date counts only when it differs from the hire date: then everything is
  counted from it and the person is a rehire (their name shows in blue). Typed with commas works
  too (`Okafor, Dana, 10/19/2026, , Lee, Sam`): the dates are found first,
  what is before them is the name and what is after is the supervisor. Rows
  that cannot be read are listed back.
- **First time.** Paste, press *Add to the roster*, then *Save workbook*. Keep
  the file somewhere safe on the work computer: it is the only record. If the
  list is of people already well into their first year, tick *everything due
  before today is already in* before adding.
- **Each time after.** Drop the workbook on the page (or click and choose it).
  Click a box when its form comes in (click again to undo); red is past due,
  gold is due within 14 days, green is in. Paste the current list again
  whenever you like: nobody is added twice, a changed supervisor is picked up,
  and someone back with a new adjusted date starts their check-ins over.
  Nothing already received is touched, and people missing from the new list
  stay. A name already here that arrives with a different hire date (and no
  adjusted date) is added as a new person and said so, in case it is one
  person with a corrected date.
  *has left* on a row stops anything further being owed for that person. Then
  *Save workbook*. Opened by clicking or dropping in Edge or Chrome, the file
  is written back in place (the browser asks once); if it is open in Excel at
  that moment, or in another browser, the updated workbook lands in Downloads
  to put in its place.
- **By supervisor.** One section per supervisor. Their address is typed
  beside their name, or open *Supervisor emails* and paste a list once: rows
  of supervisor and address from Excel, or `Lee, Sam <sam.lee@example.org>`.
  Names that are nobody's supervisor on the roster are listed back, so a typo
  shows. Addresses are kept in the workbook's Setup tab.
- **The 90-day evaluation.** The employee's job description is the evaluation
  form, and every instruction about it — the supervisor's tab, the 90-day form
  tab, and *Copy message* whenever a 90-day is past due or coming due — states
  where to find it: `PUBLIC DRIVE > HUMAN RESOURCES > JOB DESCRIPTIONS >
  [CHOOSE DEPT] > [CHOOSE JOB]`. A supervisor can also have a *job
  descriptions link* (their department's folder on the shared drive): the
  field beside their address, or a third column in the *Supervisor emails*
  paste. A web address (`https://...`) or a shared-drive folder
  (`\\server\share\folder`, or `P:\folder` where everyone has the same drive
  letter) is taken; when one is set it is added beside the path, clickable,
  and again under the key on their tab.
- **Links under the key.** Each supervisor's tab lists the blank forms under
  its key, each a link to that form as a Word document on the Word forms tab
  (double-click it there to open it in Word, fill it in and save a copy).
  The job descriptions link follows, with where to find the evaluation form
  stated under it.
- **A supervisor's file coming back.** A supervisor can type the date in a
  Received box in their own file and send the file back. With your workbook
  open, drop theirs on the page (several at once is fine): the dates they
  typed are marked received on your roster, matched by name and start date,
  and nothing else changes. Anything other than a date in a Received box
  counts as received today. Names not on your roster are listed. Then *Save
  workbook*. A completed form still comes back on paper or as a saved Word
  copy; the page does not read forms.
- **Their own file, on request.** *Save their file* beside the Copy buttons
  saves `Check-ins - <supervisor>.xlsx`: that supervisor's tab, the form tabs
  and the forms as Word documents, nobody else's people. Nothing is saved
  unless the button is clicked; the workbook stays the one record.
- **The forms as Word documents.** Every workbook the page saves has a
  **Word forms** tab with each check-in form embedded as a Word document:
  double-click one in Excel and it opens in Word, to print or save a copy.
  To use your own, drop your blank forms (.docx) on the page, several at once
  if you like. The file name has to begin with the form it is (`30-Day
  Check-in.docx`, `6 month Check-in 1.docx`, ...). Each is kept byte for byte
  in the workbook (a hidden **Form files** tab is the page's own copy, so the
  forms survive a re-save by a program that drops embedded objects) and is
  embedded exactly as given in the main workbook and in every supervisor's
  file, so drop the blank form, never a filled-in copy. A form you have not
  dropped is written as a Word document from the wording below. *Save the
  Word forms* gives the forms alone as `Check-in forms.zip`. Like the
  wording, your documents live only in your workbook, never in the plugin or
  on the site.
- **The forms.** The workbook carries a printable tab per check-in form
  (30-day, 60-day, 90-day, 6-month, 1-year), so the forms always travel with
  the sheet — in the main workbook and in each supervisor's own file. The
  wording starts as the built-in default and is written into the workbook's
  **Form text** tab on every save, one row per line (Form, Line, Text; Line is
  one of title, note, heading, text, bullet, field, question, box, signature).
  To use your own wording, edit that tab in Excel — the form tabs follow on
  the next save — or drop a workbook holding just a Form text tab on the page
  once, and your wording replaces the default from then on.
- **Emails, by copy and paste.** Each supervisor has *Copy address*, *Copy
  subject* and *Copy message*. Start a message in Outlook and paste each in.
  The message pastes as a formatted table (who, which check-in, when it was
  due, how late, in red) with the nudge, heads-up or thank-you that fits;
  pasted somewhere plain it is plain text. A tick shows what has been copied.
  Nothing is downloaded and nothing opens. *Copy leadership report* does the
  same for the whole picture (by supervisor, by milestone, past due, coming
  due); *Print report* lays it out for paper or PDF.
- **The workbook.** A Summary tab, a **Roster** tab (name, hire date,
  adjusted hire date, supervisor, left, then a date under each
  check-in received), a Setup tab, a tab per supervisor, then the form tabs,
  Word forms, Form text and (hidden, once a Word form has been dropped) Form
  files. The supervisor tabs have no status column: a rehire's name
  is blue, someone who has left is grey, and the key says so. The Roster tab
  is the record; every other tab is rebuilt from it on each save. A date typed
  under a check-in on the Roster tab in Excel counts as received that day.
  Workbooks saved by 1.8 to 1.10 still open: whoever a department went to
  becomes the supervisor.
- *As of* at the top sets the day everything is counted from (today unless
  changed).

The file is `checkins.html`.

The check-ins, label, names and newsletter pages show the plugin's version faintly at the top right (`check-ins ·
1.13.0`), so it is never a guess which version is on screen after an update.
If it shows an older number than Settings → Goat Drop does, reload with
Ctrl+F5.

## Screen a list

The magnifying glass beside the newsletter icon (shown once the portal is
unlocked) opens a page that checks your active employees against a list such
as the state adverse action list. Like the label maker it is forbidden to
connect to anything (`connect-src 'none'`): both files are read inside the
tab, nothing is sent and nothing is kept.

- **Two files, any layout.** Drop the list on the left and your employee list
  on the right: `.xlsx`, `.csv`, or a web export saved as `.xls`. (A true old
  `.xls` has to be saved as `.xlsx` first; a PDF cannot be read.) The page
  finds the header row and the name columns in each on its own, whether the
  name is in two columns or one (`Last, First` or `First Last`), and shows
  how it read the first few people. If it guessed wrong, choose the columns
  from the lists under each file.
- **Birth dates are optional.** With a birth date column on both sides, a
  same name with the same birth date is marked strongest and a same name
  with a different birth date says so. Nothing about a birth date leaves the
  computer either.
- **What is flagged**, strongest first: same name and birth date; same name;
  same last name and birth date; a close name (first name a short form or a
  letter off, last name a letter off, half of a hyphenated last name, first
  and last swapped); and, if the box is ticked, same last name with only the
  first initial matching. Accents, letter case, spacing, punctuation and
  suffixes such as Jr are ignored.
- **The result** lists each flagged employee beside the list entry and the
  rest of that entry's row, with anything shaped like a Social Security
  number masked to its last four digits. *Copy results* puts the rows on the
  clipboard for Excel; *Print* gives a dated record naming both files.
- **The DSW check letter.** Under the results, type your name, title,
  organization, phone, fax and email and press *Make the letter (.docx)*: a
  Word document dated as you set it, stating that the list was checked
  against the active employees and naming what is attached (the list and the
  employee list, each with its as-of date, taken from the files' own dates
  until you change them). The top 2.5 inches are left clear for letterhead.
  *Remember who I am on this computer* keeps those six fields, and nothing
  else, in the browser; it is off unless ticked.
- It is a reason to look, not a finding: confirm each one by Social Security
  number. Someone listed under a former name will not show.

The file is `screen.html`; `goat-drop-test/e2e-screen.js <door> <dir>` tests
it with made-up lists.

## The food truck directory

The truck icon in the bottom bar (shown once the portal is unlocked) opens a
directory of the food trucks that visit. Like the check-in tracker, the
record is **one Excel workbook kept on this computer** (`Food trucks.xlsx`);
the page reads it and writes it and connects to nothing.

- **A card for each truck:** logo, name, kind of food, contact person, phone,
  email, website, the next visit booked, notes, and its rating. Search, or
  sort A to Z, best rated, next visit, or longest since a visit. Phone and
  email are links.
- **Add or edit** with *+ Add a food truck* or a card's *Edit*. The logo is a
  picture dropped or chosen; the most recent menu is a picture or a PDF (its
  first page becomes the picture), with the date it is as of. Pictures are
  shrunk on the spot so the workbook stays small.
- **Ratings from the staff poll.** A card's *Ratings* takes the results of
  one visit: the date and how many people chose each number of stars. Type
  the five counts, or paste the responses (one to a line, as copied from the
  poll's results or its Excel export) and the page counts them. *Copy the
  poll wording for Outlook* gives the question and the five choices to paste
  into an Outlook poll. Outlook cannot be read from here, so the results are
  brought over by hand. Each visit is kept; the card shows the average over
  all votes.
- **Booking and the flyer.** A truck's *Next visit* takes the date, the
  hours (from and until) and where it will park. Once a date is set the card
  shows *Make the flyer*: a landscape picture (1920 x 1080) of a truck in
  the logo's own colour with the logo on its side, the most recent menu on a
  board beside it, and the day, hours and place across the top. The line at
  the bottom can be changed. *Copy picture* and *Copy message* put the
  picture and a short note for staff on the clipboard to paste into an
  email; *Save picture* keeps it as a PNG. It is drawn on this computer.
- **Save to Excel** writes the workbook: a **Directory** tab (one row a
  truck with its logo, a filter on the header, the rating coloured), a
  **Ratings** tab (one row a rated visit), a **Menus** tab (each menu as a
  picture), and a hidden **Page data** tab that holds the pictures so they
  come back when the workbook is opened here again.
- **The council can edit the workbook in Excel:** contact details, next
  visit, hours, place and notes on the Directory tab, a new truck on a new row, a new row
  of results on the Ratings tab. Opened on the page again, those changes are
  picked up. The *Ref* column ties a row to its pictures and ratings.

The file is `trucks.html`; `goat-drop-test/e2e-trucks.js <door> <dir>` tests
it with made-up trucks.

## The newsletter maker

The small page icon beside the bell (shown once the portal is unlocked) opens
a page that turns several flyers into one newsletter. Like the label maker it
is forbidden to connect to anything; the flyers never leave the computer.

- **Flyers in.** Drop pictures (PNG, JPG) or PDFs, several at once. Each
  becomes one item, with the flyer shown beside its fields (click it to read
  it large). A PDF's words are read off on the spot as a first draft: the
  largest words become the headline, a line with a date or time becomes
  *When*, a line naming a place *Where*, a line with a phone, an address or
  "contact" *Who to contact*, a web address the link, the rest the body. A
  picture's words are typed. Either way the text is yours to trim.
- **An item** is a kind (Event, Reminder, Deadline, Training, Benefits,
  Recognition, Announcement), a headline, when, where, a few lines, who to
  contact and an optional link (`http://` or `https://` only). Items move up
  and down; *Add an item without a flyer* makes one from nothing.
- **The newsletter** has a masthead (title, issue, from, an opening line, one
  of six colours), *Dates at a glance* when two or more items have a date,
  then the items in one consistent form, each with its flyer as a small
  picture if wanted. The preview on the right is exactly what goes out.
- **Out.** *Copy for Outlook* puts it on the clipboard as a formatted table
  (and as plain text): start a message and paste. Pictures travel inside the
  copy; untick *Flyer pictures in the email* to send words only. *Print or
  save as PDF* lays the same thing out on letter paper; choosing *Save as
  PDF* as the printer gives the attachment.
- **Kept.** *Save issue* writes one `.json` file holding the issue and its
  pictures. Drop it on the page to carry on or to start next month from this
  one. Nothing is stored in the browser.

The file is `newsletter.html`. PDFs are read with pdf.js (Mozilla, Apache-2.0,
version 3.11.174), which ships in `lib/` and is sent through the page's own
address; it runs in the page, with no worker and no downloads. This page
alone allows inline style attributes (`style-src-attr 'unsafe-inline'`),
because a table with its styles on each cell is the only form Outlook keeps;
everything typed is escaped before it is placed.

## Updates, approved on the phone

After 1.9.0 is installed by zip once, later versions arrive like this:

1. A change to the plugin lands in this repository and a workflow publishes a
   release `goat-drop-v<version>` with `goat-drop.zip`
   (`.github/workflows/goat-drop-release.yml`; `build-zip.sh` builds the same
   file from the same source every time).
2. The site looks for a newer release every six hours, whenever a paired
   phone collects (at most every half hour, in the background), when
   *Check for an update now* is pressed on Settings → Goat Drop, and when
   *Check for a portal update* is pressed in the app (held back only if it
   looked in the last minute; the app shows what the look came to). It
   downloads the zip and **holds it without installing it**, noting its
   version and SHA-256 fingerprint. The settings screen says when it last
   looked and what came of it (nothing newer, found and held, or that the
   release list could not be reached and why), and when it will look next.
3. The app looks in on the site about every fifteen minutes while it is
   closed and posts a notification, "Portal update … is waiting for your
   approval", once for each version. Opening the app (or tapping the
   notification) opens the approval by itself: the version, when it was published and the fingerprint, with
   *Approve*, *Dismiss update* and *Later*. The fingerprint can be compared
   with the one in the release's notes.
4. *Approve* is a request only a paired phone can make (it proves itself with
   the same secret that lets it collect what is sent), naming that version and
   fingerprint.
5. Only then does wp-admin → Plugins show the update. *Update now* installs
   the held file after checking its fingerprint again.

Nothing installs without both the phone's approval and your click in
WordPress. An approval is for one exact file and lapses after 24 hours. The
site only ever looks at this repository's `goat-drop-v*` releases and only
downloads from its release assets; a zip whose files are not all under
`goat-drop/`, or whose Version is not the release's, is not held at all.
*Dismiss update* throws the held file away and that version is not offered
again. Settings → Goat Drop shows what is waiting or approved. The pairing,
the page's address and the settings survive an update.

Someone who has taken over the GitHub account can publish a release but
cannot get it installed. What this does not guard against is someone who
already controls the WordPress site, or the phone.

## The eye and the chat

**The eye.** While the page is unlocked it tells the site "I am here" every
four seconds, and the app does the same every five while it is on screen
(Home, the clock face or the chat). Each hears how long ago the other last
asked. The eye at the top right of the page is open when the phone asked in
the last twelve seconds and shut otherwise; it glows when something is
waiting in the chat. The app shows the same eye for the computer. The app's
background check asks quietly and does not count as being here, so an open
eye always means the other screen is really up. The page still shows no
words.

**The chat.** Clicking the eye opens the chat page (`talk.html`, at
`&talk`). Text and files up to 10 MB go both ways between it and *Portal* in
the app. Each side encrypts with the key the site never sees (AES-256-GCM;
a message is bound to the channel, a piece of a file to the channel, the
file and its place in it), so the site holds unreadable data, file names
included. A file travels in pieces of 180 KB.

- The site keeps two waiting lines per channel, as files under
  `uploads/goat-drop-talk/` in a folder whose name does not give the channel
  away. Something is deleted when the side it is for says it has it, or after
  a day. About 40 MB may wait on a channel; past that the sender is told to
  wait. Unpairing or re-keying wipes the lines.
- The page keeps nothing: the conversation is on screen until the page is
  closed. A file from the phone stays on the site until *Save* is pressed.
- The phone keeps the conversation and its files in the app's private
  storage, sealed; *Clear conversation* deletes them.
- The chat page may connect to this site and to nothing else
  (`connect-src 'self'`). The key reaches it after the `#`, as with the hub.
- Routes, all under `/c/<channel>`: `talk` (`{take?, got?, quiet?}` gives
  `{there, items}`), `talk/put` (a message or a file's label with `n` pieces
  to follow, or one piece), `talk/get` (one piece). With the take-secret the
  caller is the phone; without it, the page.

Anyone holding the passphrase or the link can read and send in the chat, as
they can already send a list. Treat both like a key.

## Limits

One drop is at most about 200 KB of text; five may wait on a channel; five
phones may be paired; sends, takes and pairing attempts are rate-limited per
address. In the chat a file is at most 10 MB and about 40 MB may wait.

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
`goat-drop-test/e2e-checkins.js <door> <dir> [a workbook saved by 1.8 or 1.9]`
is the check-in tracker: it pastes rows, saves the workbook, opens it again
(also after another program has re-saved it), reads the clipboard after each
Copy button, drops in a forms file (made-up wording) and a Word form, saves
one supervisor's file, and checks the Word documents embedded in it, the form tabs, the job descriptions link, that nothing is
handed over unless asked for and that no request was made.
`goat-drop-test/e2e-news.js <door> <dir>` is the newsletter maker: it makes
a picture flyer and a PDF flyer, drops them in, and checks the draft read off
the PDF, the preview, what Copy puts on the clipboard, saving and reopening an
issue, the print layout, and that the page fetched nothing but itself and the
PDF reader.
`goat-drop-test/e2e-talk.js <phone.txt> <dir> <wp dir>` is the eye and the
chat: Node plays the paired phone and Chromium the computer. The eye opens and
shuts with the phone, text and a 10 MB file cross each way byte for byte, the
site lets go of each once delivered, the hub still shows no words, and neither
the key nor anything said is on the wire or in the database.
`goat-drop-test/e2e-update.js <wp dir> <phone.txt> <plugin dir>` is the
updater: with stand-in releases served on 127.0.0.1:8089 (the test site is
pointed there by defining `GOAT_DROP_RELEASES_URL` and
`GOAT_DROP_DOWNLOAD_BASE`) it checks that nothing is offered before the phone
approves, that a wrong fingerprint, an unpaired caller and a stale approval
are refused, and that a swapped file fails at install.
`goat-drop-test/stand-in-release.js` serves one such release for the app's
`DropLiveTest` to approve (`GOAT_DROP_EXPECT_UPDATE=<version>`).

```bash
# a throwaway WordPress on SQLite, served at 127.0.0.1:8088, with this folder's
# goat-drop linked into wp-content/plugins and activated; then:
node goat-drop-test/e2e.js <dir containing wordpress/> <dir for screenshots>
```

The phone's side of the same exchange is `DropLiveTest` in the app's unit
tests; it runs when `GOAT_DROP_SITE` and `GOAT_DROP_CODE` are set, and writes
what the phone holds to `GOAT_DROP_OUT` for the passphrase test.
