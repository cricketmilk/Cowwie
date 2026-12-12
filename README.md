# SHACHIKU 社畜 + Ifreglen

A phone and a desk that work the same day job: healthcare HR.

- **Shachiku** (`app/`) is the Android app. Prop the phone on a stand and
  it is an always-on work face: a big clock, today's agenda from every calendar
  account on the phone, the day's follow-ups, faces-to-names for everyone you
  meet, and whatever the desk sent over. Formerly Cowwie; installs over it.
- **Ifreglen** (`desktop/`) is the desktop platform: an Electron shell with a
  real browser (The Wilds), a clip archive (the Trove), the Kenoma coding agent,
  Haruspex guarding the network, and four HR apps built for it: **Lookout**
  (monitoring and research bot), **Drafts** (letters and emails written by
  Kenoma from templates), **Credentials** (licence and certification
  compliance), and **Onboarding** (new-hire pipeline). Every working morning
  the desk files a brief of what changed overnight. See `desktop/README.md`.

`echo/` is a separate project that only shares this repository: an anonymous,
expiring terminal chat for strangers nearby, served from the website today and
from a pocket device later. See `echo/README.md`.

The two are paired over the LAN with one QR code. The desk's briefs land on the
phone's dashboard; a spoken note on the phone lands as a card on the desk; the
phone's messages and calls show as cards on the desk and the desk's replies are
typed back into them.

## The phone

The app is **SHACHIKU** (社畜), formerly Professional Goat and before that
Cowwie. It installs over both: the package id has never changed.

**Look.** Ink black ground, cosmic gold, demon-eye red and ghost white, taken
from the logo. Cards and buttons are the hand-drawn pieces in `branding/ui/`
(the inked card, the gold bar, the gold ring, the brush stroke), cut out and
stretched only through their middles so the drawn ends keep their shape
(`ui/Ink.kt`). Titles are lettered in Klee One and everything else is set in
Plus Jakarta Sans (both OFL, bundled). The mark sits on Home and the desk clock. `branding/` holds the artwork and the two scripts
that make the logo (kanji lifted to meet the ring and centred between the earrings, the stars in the circle
redrawn, the paper background removed) and the launcher icon from it.

**Your data stays.** The roster, follow-ups and who gets each list are written
so they are hard to lose (`data/SafeFile.kt`): a write cannot be half-finished,
the previous version and a snapshot per day are kept, and a file that will not
read is set aside and the last good copy used.

**And it is encrypted** (`data/Vault.kt`, AES-256-GCM throughout).
- *On the phone*: everything the app stores, and every kept copy of it, is
  sealed with a key that lives in the phone's secure hardware (the Android
  Keystore) and cannot be copied off it. The files are unreadable anywhere
  else, which is also why they cannot simply be moved to a new phone.
- *The backup*: set a passphrase under *Your details* and, after every change,
  a backup sealed with it is written to **Documents › Shachiku**, which
  survives uninstalling the app. *Restore from a backup* asks for the
  passphrase; *Send a copy* hands you the sealed file to keep elsewhere. Until
  a passphrase is set no backup is written outside the app. A forgotten
  passphrase cannot be recovered.
- Not sealed: People photos, and the settings file (your work email, the paste
  page's key and passphrase, the desk pairing).

### What it does

- **Home**: what needs you today and one tap to each tool. The day's numbers
  (check-ins past due, follow-ups due, meetings left), the next meeting with a
  countdown, the check-ins closest to or past their due date (tap the circle
  when the form comes in), today's follow-ups, anything the desk sent, and
  tiles for Check-ins, Cases, Follow-ups, People, Add hires, the leadership
  report and a voice note. A Cases card shows doctor visits and return dates
  coming up. The version is printed at the bottom.
- **Desk clock**: the always-on face, opened from Home. Keeps the screen
  awake, full-screen, pure-black OLED theme with a pixel shift every five
  minutes. Back returns to Home.
- **Screensaver mode**: registers as an Android screen saver, so the dashboard
  appears whenever the phone is docked or charging (Settings → Display → Screen
  saver → Shachiku).
- **Every synced calendar**: reads the phone's native calendar store, so the
  work Outlook/Google account already on the phone shows up with no sign-in.
- **Day digest**: an instant offline line ("2 of 5 events left · free after
  4:00 PM · 3 follow-ups"), optionally an AI digest via Claude with an API key.
- **Follow-ups**: typed or spoken, due today/tomorrow/next week, optionally
  about someone in People. Overdue and today's show on the dashboard; tap the
  ring to complete.
- **Check-ins**: every new hire's 30, 60 and 90-day check-ins, 90-day
  evaluation, 6-month and 1-year check-ins, laid out with due dates the moment
  the hire list goes in. See *New hire check-ins* below.
- **Cases**: leaves of absence and injury (loss prevention) cases, kept under
  made-up placeholders instead of names and updated by typing one line. See
  *Cases* below.
- **People**: take a picture, say their name, add role, department and a note.
  New hires at orientation, candidates, the charge nurse you met once. Share or
  save a photo, or start a follow-up about them.
- **Desk link**: pair with Ifreglen; see its briefs; send a spoken note; bridge
  notifications (opt-in via Android's notification access).

### New hire check-ins

Dashboard → **📋 Check-ins**.

- **Getting the list in.** Copy the rows out of the new-hire spreadsheet and
  paste them; or open the `.xlsx`/`.csv` from the Add menu; or share the file
  (or selected text) to Shachiku from mail or Files. With a header
  row the columns can be in any order (name or first/last, department/unit,
  manager/supervisor, manager email, start/hire date). Without one, the date
  is the start date, an address is the manager's email, and the rest are name,
  department, manager. What was found, grouped by department, is shown before
  anything is saved; lines it could not use are listed with why. Adding the
  same list twice adds nobody twice.
- **Straight from the work computer.** With the Goat Drop plugin on your own
  website (`wordpress/`), a hidden page takes the rows you copy out of Excel:
  open the bookmark, paste, Send, and the phone shows "N new hires received ·
  Review" within seconds. The rows are encrypted in that browser with a key
  only the phone has; the site holds unreadable text for at most 15 minutes and
  deletes it when the phone collects it. Set up once under Add → *Set up paste
  from computer*; the app then shows a short address on your site and a
  six-word passphrase to type there (or a link to bookmark instead).
- **Without the phone.** The same tracking can be done entirely on the work
  computer from the Goat Drop page: a workbook kept there is the record, and
  each supervisor's email is copied and pasted into Outlook. See
  `wordpress/README.md`.
- **Approving an update to the site's plugin.** A new version of Goat Drop is
  held by the site, uninstalled, until this phone approves it. The app looks
  in about every fifteen minutes while closed and posts a notification; on
  opening, the approval shows by itself: the version, the date and the file's
  fingerprint, with Approve, Dismiss update and Later. After Approve, the
  update can be installed from WordPress's Plugins screen for the next 24
  hours. *Check for a portal update* (in the portal dialog and the chat's
  menu) makes the site look right away and says what it found.
- **Portal: the eye and the chat.** Home shows an eye that is open while the
  portal page is unlocked on the computer. Tapping it opens a chat with that
  page: text and files up to 10 MB, both ways, encrypted on each side. The
  phone keeps the conversation (sealed); the computer keeps nothing. Something
  arriving while the app is closed is announced by a notification that never
  shows what it is.
- **Open with.** A spreadsheet tapped in mail or Files offers Shachiku.
- **The payroll export.** The sheet this is built around has the columns
  `Name - Last`, `Name - First`, `Department Desc`, `Hire Date`,
  `New Hire Date`, `Termination Date`. A **New Hire Date** means a rehire: it
  replaces the Hire Date as the date everything counts from, and the person is
  tagged REHIRE in the app, the trackers and the emails. A **Termination
  Date** tags them TERMINATED: they stay on the list, greyed, with nothing
  further owed or chased (a termination earlier than the rehire date belonged
  to their first time here and is ignored). Paste the same export every week:
  nobody is doubled, a new termination or department is picked up, and someone
  who left and has come back starts their check-ins over. Anyone can also be
  marked terminated (or not) from their Edit sheet.
- **Rows without their header.** Cells copied out of the sheet usually leave
  the header row behind. The app remembers the header of the last list that
  had one and reads a headerless paste by it; failing that it tries the payroll
  export's column order. A header is found even under a title line or two,
  and extra columns are passed over.
- **How each column is read.** The preview lists every column with the first
  row as an example and what it was taken to be (last name, first name,
  department, hire date, ...). If one is wrong, tap it and pick the right one;
  the choice is obeyed, and remembered for the next list with the same number
  of columns.
- **Who gets each list.** The department decides. The first time you send a
  department's tracker the app asks who it goes to (name and email) and
  remembers; the heading shows it and tapping it changes it.
- **Tracking.** Hires are grouped by department (or by manager, when the list
  has managers). Each has six
  boxes; tap one when its form comes in (tap again to undo). Red is past due,
  gold is due within 14 days, green is in. The two counters at the top filter
  to who needs attention, and the dashboard shows the same counts.
- **Mail goes through your work inbox.** Nothing can be sent to a manager
  from this phone, so every draft is addressed to your own work email (set it
  under *Your details*) and written to be forwarded from there. Its first line
  is `FORWARD TO: Sam Lee <address>`. When you forward, your mail program
  quotes a From/To block above it that shows the personal address the draft
  came from; delete that line and everything above it in one go and the
  manager sees neither. The subject is already the one they should see, and
  nothing in the body or the PDF names your personal address.
- **For a manager.** *Send tracker* on a department's heading. You see the tracker
  they will get (their hires, every milestone, what is past due), and *Email
  to work* opens your mail app with your work address, the subject, the body
  and the tracker as a PDF already in place. The email is written for where
  their team stands: a nudge listing what is past due, a heads-up for what is
  coming due, or a thank-you when everything is in.
- **Every department at once, as one Excel workbook.** *Send all departments
  as one Excel workbook* drafts a single message to your work email with one
  `.xlsx` attached: a Summary tab, then a tab per department, then a printable
  tab for each check-in form (30-day through 1-year), so the forms travel with
  the sheet. Each department tab lists
  every check-in with a Due column (red past due, gold due soon, green in) and
  a Received column that shows the date a form came in or is an empty box for
  the manager to fill. Rehires and terminated staff are marked. Every 90-day
  evaluation instruction states where the job descriptions live: `PUBLIC DRIVE
  > HUMAN RESOURCES > JOB DESCRIPTIONS > [CHOOSE DEPT] > [CHOOSE JOB]`. The workbook
  is built from the roster at that moment, so anything marked received since
  the last send shows as received in the next. Under the attachment, each
  department's message is laid out with who it goes to and which tab is theirs.
- **For leadership.** *Leadership report*: completion of items due to date,
  past due and coming due, broken down by department, manager and milestone,
  with the past-due and next-30-days lists. Email it to work with a cover
  note, share it as a PDF, or print it.
- *Your details* holds your work email, and the name and organization that
  sign the emails and head the reports.

Due dates: 30, 60 and 90 days, 6 calendar months and 1 year after the start
date; the 90-day evaluation falls with the 90-day check-in. The roster lives
in `hires.json` in the app's private storage and goes nowhere except in the
reports you choose to send.

### Cases

Home → **Cases**. Leaves of absence and injuries, tracked from one line typed
whenever something happens.

- **No names.** Each person is a placeholder you make up ("Maple Lantern").
  Nothing stored, backed up, sent or exported says who a case is about; the
  key from placeholder to person is yours to keep somewhere else, and the app
  never asks for it. If a new placeholder matches a name on the hire list, the
  app says so and asks for a made-up one. Placeholders hide who, not what:
  a note that only one person could fit still points at them, and so can a
  unit in a small department (the unit can be left off).
- **One line.** Start with the placeholder, then say what happened:

      maple lantern ICU back strain 12/3, saw dr, light duty, no lifting over 10, next dr 12/17
      maple lantern cleared full duty 12/20
      river stone FMLA starts 12/8, back 1/19

  The app works out whether it is an injury or a leave and picks out the unit,
  dates, treatment, lost time, work release, restrictions, temporary
  assignment, next doctor visit, leave type and expected return. It shows what
  it understood before anything is saved, and every field can be corrected
  there. It is pattern matching, not a mind reader: look before you file.
- **It keeps itself current.** A later line about the same placeholder updates
  their open case and is added to its timeline. "Cleared" or "returned" closes
  it. *Needs you* lists doctor visits and return dates within a week or
  already past, and cases with no update in 30 days.
- **From the work computer.** The moth on the site's page sends a line as a
  note (see `wordpress/README.md`). It waits under *From your computer* in
  Cases until you file it.
- **Getting it out.** *Email to work* or *Share the file* builds an Excel
  workbook with a Loss Prevention tab and an LOA tab: open cases first, then
  those closed in the last 45 days. It lists placeholders; the site's
  *Fill in names* page puts the names in on the work computer.

Cases live in `cases.json` in the app's private storage, sealed with a key
held by the phone's Keystore, and ride in the encrypted backup.

### Setup

1. Build: `./gradlew assembleDebug` with `JAVA_HOME` pointed at Android
   Studio's `jbr`, then install `app/build/outputs/apk/debug/app-debug.apk`.
   Every debug build is signed with the key in `signing/`, so a build from any
   machine installs over the last one and keeps the app's data. A copy
   installed before v0.6.0 was signed with a different key: uninstall it once.
   Ifreglen also serves the latest build at `/goat.apk`.
2. Grant calendar access on first launch.
3. **Pair with the desk**: long-press the dashboard → Desk link. Scan the
   pairing QR (Ifreglen → Trove → Apps → Shachiku) with the camera
   and choose *Open in Shachiku*, or paste the link.
4. **Notification bridge** (optional): in the same dialog, *Allow notification
   access*. One-time codes never leave the phone; message text is shown on the
   desk and never stored or sent to a model.
5. **AI digest** (optional): paste an Anthropic API key. Only event titles and
   times are ever sent.
6. Dock mode: Settings → Display → Screen saver → Shachiku.

### Project layout

```
app/src/main/java/com/professionalgoat/
├── MainActivity.kt              # Home, the desk-clock mode, calendar permission, goat://pair deep link
├── PeopleActivity.kt            # hosts PeopleScreen
├── TasksActivity.kt             # hosts TasksScreen (follow-ups)
├── CheckInsActivity.kt          # hosts CheckInsScreen; share target for hire lists
├── ReportActivity.kt            # hosts ReportScreen (preview, email, share, print)
├── CasesActivity.kt             # hosts CasesScreen (leave and injury cases); kept out of screenshots
├── cases/
│   ├── Case.kt                  # a leave or an injury under a placeholder; what needs attention (unit-tested)
│   ├── QuickLine.kt             # one typed line → what it says about a case (unit-tested)
│   └── CasesWorkbook.kt         # the Loss Prevention and LOA tabs (unit-tested)
├── checkins/
│   ├── Milestones.kt            # the six milestones, due dates, status, tallies (unit-tested)
│   ├── HireImport.kt            # pasted rows / CSV → hires, with or without a header (unit-tested)
│   ├── XlsxReader.kt            # first sheet of an .xlsx as tab-separated text (unit-tested)
│   ├── ListSource.kt            # a picked or shared file → text for HireImport
│   ├── Drop.kt                  # the paste page's link format and cipher (unit-tested)
│   ├── DropClient.kt            # pairing with, and collecting from, the Goat Drop plugin
│   ├── Talk.kt                  # the portal chat: the kept conversation, taking and sending (unit-tested)
│   ├── PortalWatch.kt           # the background look-in and its notifications; what the eye goes by
│   ├── XlsxWriter.kt            # writes a formatted multi-tab .xlsx with no library (unit-tested)
│   ├── TrackerWorkbook.kt       # the bulk send: a Summary tab and a tab per department (unit-tested)
│   ├── CheckInReport.kt         # manager tracker, leadership report, drafted email (unit-tested)
│   └── ReportPdf.kt             # a report page → paginated US Letter PDF
├── data/
│   ├── CalendarRepository.kt    # today's events via CalendarContract.Instances
│   ├── PersonRepository.kt      # photo + name + role/dept/note, JSON index
│   ├── TaskRepository.kt        # follow-ups, JSON file
│   ├── SafeFile.kt              # crash-safe files with a previous version and daily snapshots (unit-tested)
│   ├── Backup.kt                # the backup in Documents/Shachiku, and restoring from one (unit-tested)
│   ├── CaseRepository.kt        # the cases, sealed on disk (unit-tested)
│   ├── HireRepository.kt        # new hires, what has been turned in, and who gets each department's list
│   └── Settings.kt              # API key, model, desk pairing, bridge flags
├── desk/
│   ├── DeskLink.kt              # parses every pairing-link shape (unit-tested)
│   ├── DeskClient.kt            # HttpURLConnection + bearer: /ping /briefs /notes /mut/comms
│   ├── DeskNotificationListener.kt  # the notification bridge (a system-bound service)
│   └── Sensitive.kt             # the one-time-code filter (unit-tested)
├── summary/
│   ├── LocalSummarizer.kt       # offline digest line (unit-tested)
│   └── ClaudeSummarizer.kt      # optional AI digest via the Anthropic Java SDK
├── ui/
│   ├── HomeScreen.kt            # the hub: today's numbers, next meeting, urgent check-ins, tools
│   ├── DashboardScreen.kt       # the desk clock: clock, goat, digest, briefs, follow-ups, agenda
│   ├── TasksScreen.kt           # follow-ups list and editor
│   ├── CasesScreen.kt           # the one-line box, what it understood, open and closed cases
│   ├── CheckInsScreen.kt        # grouped hires, milestone boxes, import and edit dialogs
│   ├── ReportScreen.kt          # report preview with Draft email / Share / Print
│   ├── PeopleScreen.kt          # faces grid, details, follow up, share
│   ├── SettingsDialog.kt        # desk link, notification bridge, AI digest
│   ├── Ink.kt                   # the inked look: rough-edged cards and buttons, sparkles, the logo badge
│   └── Theme.kt                 # the SHACHIKU palette, lettering and shapes
└── dream/
    └── CalendarDreamService.kt  # screensaver hosting the same dashboard
```

## The paste page

`wordpress/goat-drop` is a one-file WordPress plugin for your own site; see
`wordpress/README.md`. It is how a hire list crosses from a computer the phone
has no connection to.

## The desk

`desktop/` holds Ifreglen. `cd desktop && npm install && npm start`. Its own
`README.md` covers the registry, the apps, the phone protocol and the tests;
its `CLAUDE.md` holds the constraints that are not discoverable from the code.

## Notes

- Keep the phone plugged in for always-on use.
- Nothing leaves the phone except: the optional Claude request (event titles
  and times), traffic to the paired desk on your own network, and requests to
  your own site to collect what the paste page was sent (which arrive, and stay
  in transit, encrypted).
- The AI digest refreshes only when the day's events change, so API usage is a
  handful of small requests per day.
