# Scancade: private document scanner for Android

Scancade scans paper with the phone camera and turns it into clean PDFs, images and searchable
text. It covers what people expect from a scanner app and adds features aimed at what such
apps usually get wrong: privacy, paperwork reminders, and getting files to your computer.

Native Android: **Kotlin, Jetpack Compose (Material 3), Room, WorkManager, on-device ML Kit.**
No account, no server, no ads, no watermark.

## Features

### The essentials

| Feature | How |
|---|---|
| Live view: the camera with the page's corners drawn on it as they are found, several times a second. It can be switched off (Settings), and the phone's own camera app opens instead | `ui/capture/LiveCamera` (CameraX), `PageWatcher` keeps the corners calm, `imaging/PageFinder.follow` is the quick search. It runs on two threads of its own and rests at least half of the time |
| Photo quality (HD, FHD, 4K, Max) from the sizes the phone's camera really offers | `data/PhotoQuality` names them; `LiveCamera` asks CameraX, and falls back to less if a phone can't manage a huge one beside the live view |
| Focus: on the page before each photo, or on a spot the user touches | `ui/capture/Shooting`, which waits two seconds at most |
| Take the photo in full size, then crop (corners are found for you, also the round ones of an ID), straighten, turn upright by itself, and pick a filter with a live preview | `ui/capture` + `imaging/PageFinder`; the text on a page tells which way up it goes |
| Pages come out like flat paper: in their real proportions (A4, letter, long bond and cards exactly) however the phone was tilted, and curved paper is flattened; *Flatten page* switches that off | `imaging/PageBend` works out the shape from the corners, the camera's focal length, the curve of the paper's sides and its lines of text (`imaging/TextLines`) |
| Remove background: hides what shows around curled, torn or crooked paper and the round corners of cards, on new scans and (with *Edit*) on saved ones; it can be switched off again | `imaging/PageEdges` follows the background's colour inwards from around the page. It divides the page into areas of one colour first, so print that touches the background is told apart from it as a whole; fingers are found by their colour and shape. The page as scanned is always kept |
| Crop: a frame whose corners and whole sides can be dragged, on the photo turned as you like; Auto crop finds the page again, All takes the whole photo. What is dragged is shown three times larger; a button switches that off | `ui/capture/CornerEditor` and `CropTools`, the same files in the desktop app; `imaging/Corners.sideMoved` lets a side slide along those beside it, so they stay on the page's edges |
| Large sheets: up to 20 overlapping photos of a poster, plan or drawing become one page | `imaging/SheetPiece` finds marks in each photo, `SheetJoiner` compares them and works out where each photo lies, `SheetPainter` joins them at full size, one photo in memory at a time; `ui/capture/LargeSheetScreen` |
| Guided sweep: the camera is moved over the large sheet and takes the photos by itself | `ui/capture/SweepWatcher` compares small pictures to know where the phone is and when a photo is due: once half of the picture is new and it is held still. Lines of text look alike everywhere, so a place only counts if it stands out from those beside it; `SweepCameraScreen`, `SweepGuide` (the colour over the sheet and the map) |
| Books: a photo of each pair of pages, cut at the fold and flattened, up to 100 photos; with Auto (off at first) the photo is taken as soon as they lie still | `ui/capture/BookCameraScreen` and `BookGuide` (the frame), `BookWatcher` first finds out how the camera itself moved, and then tells a turned page from a shaking phone, a hand or a page that is only being lifted, `imaging/BookFold` finds the fold and the curve of both pages, `BookWork` cuts them out, `BookBench` does that while the next photos are taken; what is done is noted beside each photo, so nothing is lost if Android closes the app |
| Hold the phone upright or sideways in every camera, also when the screen is locked | `ui/capture/HeldPhone` (`Leaning` tells it from the pull of the earth): the screen stays as it is, while icons, words and the photo turn |
| Remove objects from a page; words that were cut off are completed, and what was hidden completely comes only from a second photo | `imaging/PaperField` knows the bare paper, `ObjectFinder` what doesn't belong to it, `PageRepair` takes the part from the second photo (found with `SheetPiece`), or else `PageGuess` works out how the page goes on: it moves other pieces of the page there, joined along the seams that show least (`SeamCut`), and leaves letters out. `PageShade` takes the object's shadow away, `PageAreas` and `PageRules` continue colours and lines, `PageStamps` keeps letters that were painted over, and `CutWords` completes words, see [below](#completing-cut-words); `ui/capture/ObjectScreen`, `MaskEditor`, `MarkWidth`, `CompletedWords` |
| Sign and stamp, right after Crop or on a saved page: saved signatures (drawn or from a photo) and stamps, moved, resized and turned on the page, and taken off again later | `sign/` (`MarkShelf` keeps them, `InkPicker` lifts ink off paper, `Stamp` draws stamps, `MarkPainter` puts them on the page), `ui/sign/` (`SignDesk` has the tools for both places); the page without them is always kept |
| Import photos taken earlier and turn them into scans the same way | Android photo picker |
| Optional auto capture (off by default, under Settings) | ML Kit Document Scanner (Google Play services) |
| Multi-page documents, add pages later, reorder, delete | Document screen (long-press a page) |
| Filters: Original, Magic color, No shadows, Lighten, Sharpen, Grayscale, B&W, Warm paper, Invert, Pixel art | `imaging/`: Magic color measures the paper's colour and light across the page, so warm lamps and shadows turn into white paper |
| IDs and cards keep their own colours; photos of a screen lose their stripes, and dark pages stay readable | `imaging/PageTones` tells cards and dark pages from white paper, `imaging/ScreenSmoother` takes out the stripes, `imaging/PageFilters` puts the steps together |
| Reduces the blur of photos that are a little out of focus, and says so before you save | `imaging/FocusFixer` measures how wide the sharpest edges are; sharp pages are left alone, and strong blur can't be undone |
| Edit a saved page later: change the filter, remove the background, flatten curved paper, trim or turn it (Crop button); leaving with changes asks whether to save them | `PageScreen` opens `CropScreen` on the page as saved; `DocumentRepository.reshape` cuts it again only when the corners or the bend changed (the full camera photo isn't kept, so what is cut off stays cut off) |
| The scans as large pictures or as a list; hold one to select several, then set their type or delete them, or rename one or see its properties | `LibraryScreen` |
| Sorting the scans by name or date, or by dragging them into an order of one's own, in every type | `ScanOrder`, `ListOrder`, `Moving` |
| OCR text: copy, share | ML Kit Text Recognition, bundled model, works offline |
| Export PDF, JPG, PNG, TXT in full quality or as a smaller file, and share to any app | `Exporter` + system share sheet |
| Download scans, IDs, print sheets and expenses to *Downloads › Scancade*; several pictures get a folder, and nothing there is replaced | `export/PhoneDownloads`: MediaStore, which needs no permission; Android 8 and 9 write the files themselves and ask once (`WRITE_EXTERNAL_STORAGE`, limited to those versions). A download is finished even if its screen is closed |
| Save to Google Drive, when its app is on the phone | `ShareUtil.saveToDrive` opens the upload window of the Drive app itself: no Google sign-in, no Drive API and no extra permission |
| PDF pages for A4, Letter, long bond, Legal or A5 paper, a size typed in cm or inches, or in the shape of the scan | `PaperSize`, `ui/layout/PaperSizeDialog` |
| Library with type filters and search; scans whose type isn't known are kept under *Unrecognized* | Home screen; `DocCategory.UNKNOWN` is never saved, it is a scan without a chosen or recognized type |
| ID photos: one photo becomes a print sheet of 1×1, 1.5×1.5, 2×2 inch, passport and wallet photos in their real size, as PDF or JPG | `idphoto/SheetPlan` lays the photos out, `PhotoFrame` holds the framing, `FaceFinder` uses the face search built into Android, `PortraitCamera` shows the outline on the front or back camera, `SheetMaker` writes the files (a PDF stores each size once) |

| IDs, front and back: two scans in one document, and a PDF with both in the card's real size on one page, or on two that line up back to back | `export/PageLayouts` lays them out (the desktop app has the same file), `Exporter` writes them |
| Custom layout: drag, resize and turn the scans on the sheet, with guide lines, real size and undo | `export/Placement` holds the rules, `ui/layout/PlacementEditor` is the screen; both are the same files in the desktop app |
| Preview before sharing or sending: the pages of the file as they will be, with hidden info covered | `export/PreviewPages` uses the same layout rules as the file, `ui/document/ExportPreview` draws it from small pictures, one page at a time |

### Beyond the basics

1. **Searchable PDFs that stay small.** A custom PDF writer embeds the JPEGs as-is and adds an
   invisible text layer, so PDFs can be searched and copied from in any reader.
2. **Hide personal info before sharing.** Finds card numbers (Luhn-checked), IBANs (checksum),
   ID/account numbers, emails and phone numbers, and blacks them out in the copy you share. The
   hidden words are also left out of the PDF text layer, so they can't be copied. Your saved scan
   is not changed.
3. **Smart naming and sorting.** Reads the text and works out the type (receipt, invoice, ID,
   contract, letter) and a useful name, e.g. `Receipt · Golden Bakery · 18 Dec 2026`. Words the text reader
   wasn't sure of are corrected (`Pidkke Bal keomp` → `Pickle Ball Accomplishments`), in the languages chosen
   in Settings; see [Correcting names](#correcting-names).
4. **Expiry and due-date reminders.** Spots "valid until", "expires" and "due" dates on IDs,
   licences, bills and warranties, and offers a one-tap reminder (a month before expiry, three
   days before a due date). Reminders survive reboots (WorkManager).
5. **Receipts to an expense report.** Pulls merchant, date, total and currency from receipts and invoices, lets you correct
   them, and makes an Excel file or a PDF with totals and charts. Choose the *Receipt* or *Invoice* filter on the home screen, then
   *Make a report*.
6. **Search inside every scan.** Full-text search over the OCR text of all pages, offline.
7. **Read aloud.** Any page's text can be read with the phone's text-to-speech.
8. **Send to computer by QR code.** Scan a QR code on the computer and files go
   straight over your Wi-Fi, encrypted end to end with AES-256-GCM using a key that only exists
   in the QR code. See [docs/TRANSFER_PROTOCOL.md](docs/TRANSFER_PROTOCOL.md).
9. **Private by design.** Scanning, OCR and analysis run on the phone; scans leave it only when you
   share them or use item 8. Google's ML Kit libraries may send Google usage and performance
   statistics and download their scanner module. Say so in the Play Store data-safety form.

## Build and run

1. Install **Android Studio** (Ladybug 2024.2 or newer).
2. *File > Open* and pick the `ScancadeAndroid` folder. Let Gradle sync. Android Studio downloads
   Gradle 8.11.1 and the dependencies.
3. Run on a phone with USB debugging on, or an emulator. Auto capture and the QR reader need Google
   Play services, and may take a moment the first time while it fetches their modules. Everything
   else works without it.

Command line: needs JDK 17+ (`JAVA_HOME`) and an Android SDK (`local.properties` points to it).
`./gradlew assembleDebug` writes `app/build/outputs/apk/debug/app-debug.apk`, which installs on a
phone. It is signed with the computer's own debug key, so it can't update an app installed from a
release, and the other way round (see *Making a release* below).

Tests that run on the computer: right-click `app/src/test` > *Run tests*, or
`./gradlew testDebugUnitTest`. They cover document understanding, personal-info detection, filters and
corner finding, encryption and sending over a real local connection, and (with Robolectric) the real
database, files, exports and screens, from pressing Scan to the saved document. Set `SCANCADE_SHOTS` to
a folder to get a picture of every screen, and the phone pictures for the front page (`ReadmePictures`, made-up
documents only; they are kept, smaller, in `docs/images`).

`src/sharedTest` has the made-up pages that the tests on the computer and on the phone both use.

`OnPhoneTest` checks real text recognition and a 12-megapixel photo on a phone. **Don't run it with
`connectedAndroidTest` on a phone that has real scans: that uninstalls the app and deletes them.** Install
both APKs over the existing app instead:

```
./gradlew assembleDebug assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w com.scancade.scanner.test/androidx.test.runner.AndroidJUnitRunner
adb uninstall com.scancade.scanner.test
```

The debug build is several times slower than the released app. To test and time the shrunk build that people get, use
`./gradlew assembleRelease assembleReleaseAndroidTest -PtestRelease` and install the two APKs from `release` and
`androidTest/release` the same way. `howLongAScanTakes` logs the time of every step of a scan (tag `OnPhoneTest`).

`./gradlew assembleRelease -PtryRelease` makes a shrunk copy that installs beside the real app
(`com.scancade.scanner.check`), to check that the release build runs.

## Making a release

The release build is shrunk (R8) and not debuggable. Gradle leaves it unsigned; it is signed by hand
so that the key's password is only ever typed, never stored. First put the finished `Scancade-Windows-Setup-0.31.0.exe`
and `Scancade-Windows-Portable-0.31.0.zip` of the same release into a folder, here `dist`, because the size and SHA-256 of
the installer are signed too:

```
./gradlew assembleRelease
cd ..
zipalign -p -f 4 ScancadeAndroid/app/build/outputs/apk/release/app-release-unsigned.apk Scancade-aligned.apk
java -cp <build-tools>/lib/apksigner.jar ScancadeAndroid/tools/SignRelease.java ks=<path to scancade-release.jks> aligned=Scancade-aligned.apk dist=<dist> release=v0.41.0 android=0.41.0 desktop=0.31.0
apksigner verify --print-certs <dist>/Scancade-Android-0.41.0.apk
```

`tools/SignRelease.java` asks for the password once and writes `Scancade-Android-0.41.0.apk` and `latest.json` into `dist`,
and a copy of the app, the installer and the zip without the version in their names. Upload the three files with a version
and `latest.json` to the GitHub release `v0.41.0` and don't change any of them afterwards. **The three plain names stay
out since 0.42.0**, to keep the list short: only Scancade before 0.41.0 (0.31.0 on the computer) asks for them, and it
can't update itself without them. `latest.json` still vouches for them, so uploading them later is enough to bring that
back. On GitHub every file gets a label,
so that new users see at once which one they need: `Android phone: Scancade-Android-0.41.0.apk`, `Windows computer: …`,
`Windows without installing: …`, and `Not needed: used by the Update button` for
`latest.json` (`gh release create … "<file>#<label>"`). The release notes start with *Which file do I need?*.

`latest.json` is what both apps read to find updates:

```json
{"android": "0.41.0", "desktop": "0.31.0", "signed": "{\"release\": \"v0.41.0\", …, \"files\": {…}}", "signature": "…"}
```

`signed` holds the versions, the tag of the release, the size and SHA-256 of both files, and what is new; `signature` is made from
that text with the release key (SHA256withRSA). `update/UpdateDownload.kt` has the public half of the key, and
refuses a release that isn't signed with it, a file that differs, and any version that isn't newer. Versions up to 0.13.0
read only the two numbers in front. Another key means another `RELEASE_KEY` there, and apps that are installed already
won't accept its updates.

A version for the Play Store must leave out the in-app update and the permission `REQUEST_INSTALL_PACKAGES`: Google Play
does the updating there. Google Play also has rules of its own about links for donations, so check them for the Ko-fi
link in the Settings.

`zipalign` and `apksigner` are in the Android SDK's `build-tools`. The key file lives outside the
repository and must never be committed. **Keep a copy of it and its password somewhere safe:**
without them no update can be installed over the released app, only a new install that deletes the
scans. Raise `versionCode` and `versionName` in `app/build.gradle.kts` for every release.

**What's new:** each app has a `whats-new.txt` (here `app/src/main/assets/`, on the desktop `src/main/resources/`): a
version on a line of its own, then a line beginning with `- ` for each change, the newest version first. People see it
in the app after an update, at most the five latest versions. `SignRelease.java` also puts both into `latest.json`, so that they see it before the update,
and stops if one of them doesn't begin with the version that is being released.

## Send to computer

Use the Windows app in [`../ScancadeDesktop`](../ScancadeDesktop/README.md). On the phone, open a
document, tap the computer icon, then *Scan QR code on computer*.

`tools/desktop-receiver/scancade_receiver.py` is an older stand-in that follows the same protocol, kept
for reference; it has never been run (`pip install qrcode cryptography`, then run it with Python).

## Project layout

```
app/src/main/java/com/scancade/scanner/
  data/        Room entities + DAO, file storage, settings, DocumentRepository (core operations)
  imaging/     Filters, finding and cutting out the page, rotation, decoding
  ocr/         ML Kit text recognition wrapper
  smart/       DocAnalyzer (type, name, totals), Dates (what each date is, and corrections), TitleFixer (misread words), SensitiveDataDetector   <- pure Kotlin
  sign/        Signatures and stamps: keeping, drawing, lifting ink off a photo, painting   <- pure Kotlin, also in the desktop app
  export/      JpegPdfWriter (searchable PDF), PaperSize, Exporter (redaction, JPG/PNG/TXT), ReportMaker, sharing
  expenses/    Expense reports: adding up, ReportPages (the pages), PixelPdf, ReportWorkbook (Excel)   <- pure Kotlin, also in the desktop app
  idphoto/     ID photos: sizes and sheet layout, framing, finding the face, making the files
  update/      Updates: the daily look for a newer version, and which news to show. UpdateDownload: gets it and checks its signature. News: reads whats-new.txt (the desktop app has the same files)
  transfer/    PairingInfo (QR payload), TransferCrypto (chunked AES-GCM), TransferClient
  reminders/   WorkManager scheduling + notifications
  licenses/    Reads the list and the texts of the Licenses page (the desktop app has the same file)
  ui/          Compose screens: library, capture (crop and filter), document, page viewer, reminders, settings, licenses
docs/TRANSFER_PROTOCOL.md       phone <-> desktop protocol, v1
tools/desktop-receiver/         reference desktop receiver (Python)
tools/SignRelease.java          signs a release: the phone app, and latest.json for the updates of both apps
tools/word-list/                makes assets/words.txt, the words that names are corrected and cut words are completed with
```

`smart/` and `transfer/TransferCrypto.kt` use no Android APIs, so the desktop app can reuse them.

## Correcting names

ML Kit says how sure it is of every word. `TitleFixer` leaves the words it is sure of alone (0.7 and up), and
compares each other word of a title with the 51,500 words of `assets/words.txt`:

- `Misreading` measures how easily one word is read as the other. Thin letters (l, i, r) get lost cheaply, and
  letters of the same shape (m/w, h/n, a/o, cl/d) are swapped cheaply. Words that are common in titles may also have
  their end cut off.
- Common words, words common in titles, words in the language of the rest of the page and words from names the
  user typed are preferred.
- A word that is still unreadable is left out, and a line that is mostly unreadable is skipped. The shop on a
  receipt is only corrected for small slips, because shops are often names no list has.

Only the languages chosen in Settings count, at first English. A word that is right in one of the others is left as it is.

**Finding the title.** `Headings` weighs the size of the letters, the place on the page and the words of each line, so that a
heading wins over an address, a slogan or a number. A page whose words the reader isn't sure of is read a second time
from an enlarged picture with the shadows taken out, and `Readings` keeps the better of the two.

On 731 made-up handwritten titles read by a phone, 80% of the words come out right instead of 63%, and clearly
printed ones stay as they are. It is a guess all the same: very bad handwriting can still give a wrong word.

## Completing cut words

When an object is removed, `CutWords` completes the words that it cut off. The text recognition reads the page without the
object, and each cut word is compared with the words of `assets/words.txt` and those elsewhere on the page:

- Only letters that can be seen whole count as certain. What is left of the others has to fit: every letter of a possible word
  is laid there, as it looks elsewhere on the page.
- The room there is counts too, as far as the next word or the margin, and how common a word is in the page's language.
- A word is only completed when it is at least nine times likelier than all others together, unknown ones included. Its letters are
  copied from other words of the page, so if one of them isn't there, the word stays as it is.

On 140 made-up pages with a pen, a key, a finger or a hand on them, read by Windows, 337 words were completed and 12 of them (4%) were
wrong. That is why the app lists them, and why each one can be left out.

The sources of the word lists, and how to make `words.txt` again, are at the top of `tools/word-list/make-words.pl`.
To add words of your own, add them to `title-words.txt` or `cebuano-words.txt` there and run it.

## Licenses

*Settings › Licenses* shows Scancade's license and those of everything in the app, without internet. The list is
`app/src/main/assets/licenses/licenses.txt`, with the texts beside it. The desktop app has a list of its own in
`src/main/resources/licenses`, because it is made with other libraries.

**When you add, update or remove a library,** `LicensesTest` fails and names the lines that are missing or too many: it
compares the list with what Gradle puts into the released app, including the libraries that other libraries bring
along. `./gradlew listLibraries` writes all of them into `app/build/licenses/libraries.txt`. Look up the license in the
library's own POM or files, also when only its version changed, then correct the list. A library with another license
needs its text as well.

Two kinds of texts are put in while the app is built (`CollectLicenses` in `app/build.gradle.kts`): `LICENSE` from the
front page, and the notices that Google packs into its libraries for the open-source parts in them. ML Kit and Play
services themselves aren't open source; their entry links to Google's terms.

## Roadmap

The main plans are in the [front page's roadmap](../README.md#roadmap): scans to Excel and Word.
The ideas below come on top of those.

**Desktop app.** Done for Windows (`../ScancadeDesktop`): receives scans and edits pages. Later:
send files from the computer to the phone.

**Phone, later:**
- Password-protected PDFs
- App lock with fingerprint / face
- More OCR scripts (ML Kit has Chinese, Japanese, Korean, Devanagari models)
- On-device translation of page text (ML Kit Translate)
- Optional backup to the user's own OneDrive
- Home-screen widget: "Scan" and "Upcoming expiries"

## Notes

- Document understanding is rule-based (keywords + patterns), tuned on English receipts, IDs and
  bills, including Philippine formats (₱/PHP, TIN). It is a good first pass, not a guarantee;
  users can rename and re-type documents.
- Redaction works on words the OCR can read. Always glance at the shared copy for documents that
  really matter.

## Look and artwork

Pixel-art arcade style: navy and teal screens, yellow for anything you can press. Everything is
original and drawn in code, so there are no image or font licences to track. (The word lists do have licences:
see `app/src/main/assets/words-credits.txt`. So do the libraries: see [Licenses](#licenses).)

- `ui/pixel/PixelIcons.kt`, `ui/pixel/PixelArt.kt`: icons, the robot mascot and the scenery, typed as text.
- `ui/pixel/Cade.kt`: what the robot in the banner does when he is touched.
- `ui/pixel/DayTime.kt`: which sky is above him at which hour. The scene is drawn once and again only when the sky changes; reports and the README always have the night.
- `ui/pixel/PixelComponents.kt`: colours, buttons, panels, dialogs and progress bars.
- `tools/pixel-font/make-fonts.ps1`: rebuilds the two fonts in `res/font` from the bitmaps inside it.
