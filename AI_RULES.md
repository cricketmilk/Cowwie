# Tech Stack

Two products in one repo: **Shachiku**, the Android phone app at the
root (`app/`), and **Ifreglen**, the Electron desktop platform in `desktop/`.
They talk over the phone bridge described in `desktop/README.md`.

## Shachiku (Android, `app/`)

- Native Android app: Kotlin, Gradle Kotlin DSL, Java 17, AGP 8.7, Kotlin 2.1, minSdk 26, compileSdk/targetSdk 35. Build with `./gradlew assembleDebug` (JAVA_HOME = Android Studio's `jbr`).
- Kotlin package is `com.professionalgoat`; the `applicationId` stays `com.cowwie` on purpose so an install over the old Cowwie build keeps its People photos and settings. Do not change it.
- `MainActivity` shows `HomeScreen` (the hub); the always-on `DashboardScreen` is its desk-clock mode and the screensaver. All debug builds are signed with `signing/goat-debug.keystore` so builds from any machine install over each other; do not remove it or change its alias.
- UI is Jetpack Compose with Material 3 (`androidx.activity:activity-compose`). Activities only host `setContent`; screens live in `app/src/main/java/com/professionalgoat/ui/`.
- Async work uses Kotlin coroutines (`kotlinx-coroutines-android`). UI state is Compose state (`remember` / `mutableStateOf`), not ViewModel or a DI framework. Lifecycle hooks use `androidx.lifecycle:lifecycle-runtime-compose`.
- Calendar data comes from the device `CalendarContract` via `ContentResolver` in `data/CalendarRepository.kt`. Do not add Google Calendar, Outlook, or other remote calendar SDKs.
- Small persistent settings (API key, model id, desk pairing) use `SharedPreferences` in `data/Settings.kt`. People, follow-ups and the roster are small JSON files in the private files dir, always read and written through `data/SafeFile.kt` (never `File.writeText`, and never treat an unreadable file as empty); every save also calls `Backup.saveOutside`. Do not add DataStore, Room, or a database unless the user asks for structured local storage beyond that.
- New hire check-ins live in `checkins/` (pure Kotlin except `ListSource` and `ReportPdf`) with the roster in `data/HireRepository.kt` (`hires.json`). Reports are HTML strings built in `CheckInReport.kt`, previewed in a WebView and attached as a PDF drawn from an offscreen WebView (`ReportPdf`); if the PDF cannot be made the HTML file is attached instead. Report files are written to `cacheDir/reports` and deleted after a day. The roster is personnel data: it is never sent to Claude or to the desk, and leaves the phone only inside a report the user sends. The bulk send is an Excel workbook written by `checkins/XlsxWriter.kt` (zip + XML, no spreadsheet library; do not add one) and laid out in `TrackerWorkbook.kt`. Run `./gradlew testDebugUnitTest` and open `app/build/sample-reports/*.html` and `trackers.xlsx` to see a report change; check the workbook in a real spreadsheet program (LibreOffice: `soffice --headless --convert-to pdf`).
- The paste page: `wordpress/goat-drop/goat-drop.php` (a WordPress plugin on the user's own site) and `checkins/Drop.kt` + `DropClient.kt` are two halves of one protocol (AES-256-GCM, channel as associated data, key only in the link fragment and on the phone, take-secret hashed on the site). Change the format in both or not at all, and rerun `wordpress/goat-drop-test/e2e.js` plus `DropLiveTest` against a local WordPress. The passphrase door derives key and channel with PBKDF2-HMAC-SHA256 (600,000 rounds, salt `goat-drop/v1/<door>`, 32 + 16 bytes) identically in `Drop.derive` and the page; `app/src/main/assets/drop-words.txt` is the BIP39 English list (MIT) the passphrase is drawn from. The site must never receive the key, the passphrase or plaintext.
- Optional AI digests use the Anthropic Java SDK (`com.anthropic:anthropic-java`) in `summary/ClaudeSummarizer.kt`, called on `Dispatchers.IO`. Always keep `LocalSummarizer` as the offline fallback. Only event titles and times are ever sent; never People, follow-ups, or message text.
- The desk bridge (`desk/`) uses `java.net.HttpURLConnection` with a bearer token, plain HTTP on the LAN (`usesCleartextTraffic`). Route paths are Ifreglen's (`/ping`, `/briefs`, `/notes`, `/mut/comms*`); change them in both places or not at all. `DeskLink` parses every pairing-link shape and is unit-tested.
- `desk/DeskNotificationListener` is a `NotificationListenerService`. It never sends one-time codes (`desk/Sensitive.kt`), its own notifications, group summaries, or ongoing notifications except a ringing call. It logs flags and counts, never message words.
- Day/time math uses `java.time` (`LocalDate`, `ZoneId`, `DateTimeFormatter`). Do not use `java.util.Calendar` or Joda-Time.
- Dependencies are declared only in `app/build.gradle.kts`, versions via the Compose BOM where it applies. Do not add a second Gradle module or a `libs.versions.toml` unless asked.

### Library rules (Android)

- UI: Jetpack Compose + Material 3 only. No XML layouts, ViewBinding, Fragments, or third-party UI kits (no Compose Destinations, Accompanist, Coil unless image loading is explicitly requested).
- Theming: `GoatTheme` in `ui/Theme.kt` is the SHACHIKU look (palette in `Ink`, titles in Klee One via `Hand`, everything else in Plus Jakarta Sans). Cards use `Modifier.inkCard()` and buttons are the `Button`/`OutlinedButton`/`BrushButton` in `ui/Ink.kt`, all drawn from the artwork in `res/drawable-nodpi/ui_*.webp`, which `branding/make_ui_assets.py` cuts from `branding/ui/*-source.jpg`; they are (same names as Material\'s, so screens in the `ui` package get them without an import); do not import Material\'s. The desk clock alone stays pure black for always-on OLED. No light theme, no dynamic colour.
- Navigation: start new screens as a `ComponentActivity` plus a `@Composable` screen, launched with an `Intent`. Do not add Navigation-Compose or a router library for this small app.
- The dashboard is also rendered by `dream/CalendarDreamService`, which has no activity-result registry: anything that calls `rememberLauncherForActivityResult` must sit behind `interactive == true`.
- Permissions and activity results: `ActivityResultContracts` and `ContextCompat`, not the deprecated `requestPermissions` / `startActivityForResult`.
- Files and photos: AndroidX `FileProvider` and the system camera intent. Do not add a camera SDK. Use `androidx.exifinterface` only when reading EXIF (for example orientation).
- Networking: only the Anthropic Java SDK and `HttpURLConnection`. Do not add OkHttp, Retrofit, Ktor, or another HTTP client. Do not log or hardcode API keys or the desk token.
- Storage of people/photos/follow-ups stays in the app's private files directory. Do not upload photos or calendar contents anywhere except the optional Claude summary request; notes and notifications go only to the paired desk.
- Icons and simple drawings: Compose Canvas / vector drawables. The logo and launcher icon are generated: `branding/make_logo.py` makes `branding/shachiku-logo.png` from the source artwork, `branding/make_assets.py` makes the images under `res/` from that. Change the scripts and rerun; do not hand-edit the outputs.
- Tests: JUnit 4 under `app/src/test` for pure Kotlin (`DeskLink`, `Sensitive`, `LocalSummarizer`, `checkins/`). `ui/ScreenshotTest.kt` renders the real screens with Robolectric + Roborazzi to `app/build/outputs/roborazzi/*.png`; after changing a screen, run `./gradlew testDebugUnitTest` and look at the image. A screen that should be checked this way takes its data as a state object (see `HomeContent`). Do not add Espresso.
- Strings shown to the user can live in Compose for short dashboard copy; reusable labels go in `res/values/strings.xml`.

## Ifreglen (Electron, `desktop/`)

- Read `desktop/CLAUDE.md` before changing anything there. It is a stripped clone of the Xixoxis shell; its constraints (rail overlay rule, capability stripping for external pages, no native modules, `${SHELL}`/`${ROOST}` roots, secrets as `${NAME}` placeholders) still hold.
- Hosted apps live in `desktop/apps/<id>/` (unlike Xixoxis, where apps were sibling repos). Kenoma (`C:\Forge`) and Haruspex (`C:\haruspex`) stay external and are registered by path.
- Zero npm dependencies in `desktop/lib` and `desktop/apps`: Node 22 built-ins only. Never `npm audit fix --force`.
