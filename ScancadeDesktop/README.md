# Scancade Desktop

The Windows app that receives scans from the Scancade phone app. It shows a QR code; the phone
scans it and sends pages or PDFs straight over your Wi-Fi, encrypted, never through the internet.
It also edits pages like the phone does (crop, rotate, filters, flatten, remove background), both
received ones and pictures already on the computer, scans with a built-in or USB camera, and makes ID photos and
copies of IDs in their real size.
Same look as the phone app: the navy and yellow pixel style, the same two pixel fonts and icons.

It follows `docs/TRANSFER_PROTOCOL.md` in the phone project (`..\ScancadeAndroid`).

## Build and run

Needs JDK 17 (here it is at `%USERPROFILE%\Android\jdk-17`). Gradle comes with the project (`gradlew.bat`).

```powershell
$env:JAVA_HOME = "$env:USERPROFILE\Android\jdk-17"
cd ScancadeDesktop
.\gradlew.bat run                    # opens the app
.\gradlew.bat test                   # all tests, plus pictures of every screen in build\screens
.\gradlew.bat createDistributable    # a stand-alone app: build\compose\binaries\main\app\Scancade\Scancade.exe
.\gradlew.bat packageSetup           # the installer: build\installer\Scancade-Windows-Setup-<version>.exe
```

The `Scancade` folder made by `createDistributable` carries its own Java, so it runs on a computer
without Java: copy the whole folder anywhere and double-click `Scancade.exe`.

The installer is made with [Inno Setup 6](https://jrsoftware.org/isinfo.php), which has to be on the
computer (`winget install JRSoftware.InnoSetup`). `src\main\packaging\installer.iss` says what it does:
it puts that same folder in `%LOCALAPPDATA%\Scancade`, or a folder of your choice, for the current
Windows user (no administrator needed), and adds a Start menu shortcut, a desktop shortcut if wanted,
and an entry in *Settings › Apps*. It asks to close Scancade if it is open, and removes a Scancade
installed by the earlier kind of installer (up to the first 0.4.0). Where Scancade is installed already, it
offers to update, repair or uninstall it. The uninstaller asks whether to keep `%USERPROFILE%\.scancade` or to
remove everything, the firewall entry included; `unins000.exe /SILENT /EVERYTHING` does the latter without asking,
and `/SILENT` alone keeps the settings. When Scancade updates itself, it starts the downloaded installer with
`/SILENT /UPDATING`: it waits until Scancade has closed, updates it and opens it again. Received scans are never deleted. Its pictures are drawn by
`InstallerPicturesTest` into `build\screens`; copies are kept beside the script.

**For a release:** raise `version` in `build.gradle.kts` and `VERSION` in `App.kt`, and write what is new at the top of
`src/main/resources/whats-new.txt`, which people see in the app before and after the update; never change `AppId`
in `installer.iss`, or the new installer won't find the old one. A release needs the installer,
`Scancade-Windows-Setup-0.31.0.exe`, and the zipped `Scancade` folder, `Scancade-Windows-Portable-0.31.0.zip`.
Zip it with `jar cfM Scancade-Windows-Portable-0.31.0.zip -C build\compose\binaries\main\app Scancade`: zips made by Windows PowerShell have backslashes in their names, which some programs can't unpack.

Every release, of either app, also needs a file `latest.json`, which is where the apps look for updates. It holds the
newest version of both, and the size and SHA-256 of the files, signed with the release key: Scancade installs nothing
else (`update/UpdateDownload.kt`, the same file in both projects). `SignRelease.java` makes it once the installer is
finished: see *Making a release* in [`../ScancadeAndroid/README.md`](../ScancadeAndroid/README.md). An installer that
is built again afterwards needs a new `latest.json`.

To try the app without the Windows firewall question (the phone can't connect then):

```powershell
.\gradlew.bat run -Pscancade.loopbackOnly=true
```

`.\gradlew.bat liveCheck` opens the real window that way, reads the QR code off the screen, sends
made-up scans to it with the phone's own sending code, deletes one with the mouse (it moves the mouse
for a moment; its made-up files skip the Recycle Bin), deletes another from the folder and checks it
leaves the list, and saves screenshots to `build\live`.

`.\gradlew.bat memoryCheck` also opens the real window that way. It edits four large made-up photos in
it and prints the memory and processor time it takes: waiting, editing, and after closing the editor.

## Sending from the phone

1. Open Scancade on the computer. The first time, **Windows asks whether to allow it on networks:
   tick Private networks and choose Allow.** Without that the phone can't reach the computer.
   (The prompt names "Scancade" for `Scancade.exe`, or "OpenJDK Platform binary" with `gradlew run`.)
2. Phone and computer must be on the same Wi-Fi, and Windows must treat that Wi-Fi as **Private**
   (Settings › Network & internet › Wi-Fi › your network › Network profile type).
3. On the phone, open a scan, tap the computer icon at the top, pick a format and tap
   **Scan QR code on computer**. On the computer, click the eye beside **Scan to send** to show the code (another click
   hides it), and point the camera at it.
4. Files land in `Downloads\Scancade` (change it with **Change…** at the bottom or in Settings) and
   appear in the **History**, each with **Open**, a folder button that shows it in Explorer, an
   **i** button for its properties, a **×** that takes it off the list, and a red bin button that deletes it. A scan sent as several pictures gets a folder of its own there, named
   after the scan; a second one with the same name becomes "Name (1)". The phone app has to be 0.10.0 or newer.

## History, Delete and Clear

- The History lists every file received, newest first unless it is sorted in another way, with when it came ("Today 14:05",
  "Yesterday 09:12", "18 Dec 14:05"). It stays after Scancade closes (`%USERPROFILE%\.scancade\history.json`,
  names, sizes, times and types only, the newest 1000).
- Files that were sent together, or saved in one go, are **one entry** with their number and size together. It is
  called like their folder, or like the first file "and 3 more". **Show files** lists each of them with its own buttons;
  the × clears them all from the list, and the red bin on the entry asks, then deletes them all. Files received before 0.30.2 are together only if they have a
  folder of their own.
- **Types** (`DocumentTypes.kt`): the buttons above the files show the documents of one type. The phone sends the type with each
  file (`X-Scancade-Type`), and only one that this version knows counts. For files without one, the name is looked at ("Receipt -
  Corner Shop - …"), and then the first two pages are read, one document after another in a thread of lowest priority that
  rests as long as it works and waits while pages are edited or files arrive. The result is kept in `history.json`, so each file
  is read only once. A click on the picture on its left changes the type; a type set by hand is never replaced.
- **Properties** (the **i** on a file) shows its name, type, size, the pages and paper of a PDF or the pixels of a
  picture, when it arrived, which phone sent it, and its folder. The words can be selected and copied.
- **Delete** (the red bin on a file) asks first, then moves the file to the Recycle Bin, so it can
  still be put back from there. A file that is open in another program can't be deleted; the app says so.
- **Sort** (above the list) shows the newest or oldest first, sorts by name, or shows the user's own order, which is made by
  dragging entries with the mouse. The choice is in the settings, and the own order beside the files in `history.json`. New
  entries come first in it. `Moving.kt` and `ListOrder.kt`, which do the dragging and sorting, are the phone app's own files.
- **Clear one entry** (the × on it) takes it off the list at once and says so. Its files stay in their folder, so nothing
  is asked. The second click of a double click is left out, or it would clear the entry below as well.
- **Clear history** (above the list, or in Settings) asks first, then empties the list. The files
  themselves stay in their folder.
- A file you delete or move in Explorer leaves the list by itself within a couple of seconds, also
  when it happened while Scancade was closed. A file on a USB stick or network drive that isn't
  connected stays listed as "Not found" until the drive is back; its × takes it off the list.

## Editing and importing pictures

The same page editing as the phone app, on the computer. The file you open is never changed: Save
always makes a new file in the save folder, and it joins the History as coming from "This computer".

- **Import** (below the QR code) opens JPG, PNG, WEBP, BMP and GIF pictures, and PDFs
  from the phone. Or drop them anywhere on the window. `LeftSide` in `ReceiveScreen.kt` gives what is below the code the room that
  the code leaves: buttons with only their names, buttons that say more, or these and a place to drop files on. Several at once become one document, in that order.
- The window for choosing them shows a preview of each file and starts in the folder used last. JPGs are read at a part of
  their size for that, only the few that are on the screen, and never those that are only in OneDrive's cloud. Slow or
  missing network drives hold nothing up. **Windows' window** opens the usual one instead.
- The pencil on a received file opens it for editing. A PDF from the phone opens page by page; a PDF
  made another way (typed, or from a printer) can't be edited and the app says so.
- Imported pictures stay whole: many are cropped already, and what looks like a page in those may only be a part of it.
  **Crop** has the phone's yellow frame, whose corners and whole sides can be dragged, **Left** and **Right** to turn the
  picture, **All**, and **Auto crop**, which searches the photo as the phone does; then the page is cut
  out straight. Photos from the camera are searched by themselves. Each page has **Rotate**, **Remove**, the ten
  filters (Magic color, No shadows, B&W, Pixel art, …), **Remove background** and **Flatten page**
  (for curved paper, off at first). **Use on every page** gives all pages the same filter. The arrows by a page
  move it earlier or later. **Add pictures** adds more pages.
- While a corner or a side is dragged, a small window shows that spot three times larger (**Zoom**).
- **Large sheet** (below the QR code) joins up to 20 overlapping photos of a poster, plan or drawing into one page, which then
  opens in the editor. The work is done by the phone's own files (`SheetPiece`, `SheetJoiner`, `SheetPainter`).
- **Split book** cuts a photo of an open book at the fold into two flat pages, and **Join pages** undoes it.
- **Objects** removes what lies on a page. Lines, tables, colors and pictures are continued there (`imaging/PageGuess.kt`,
  the phone's own file). Words that were cut off are completed with the phone's word list if only one fits (`imaging/CutWords.kt`,
  `desktop/KnownWords.kt`), and text that was hidden completely comes only from a second photo. **Put the objects back** undoes it.
- **Sign** puts saved signatures and stamps on a page; **Sign or stamp it** in Crop goes straight on to it. **Signatures** below
  the QR code manages them, and saves one as a see-through PNG or a JPG on white. They are kept in `%USERPROFILE%\.scancade\signatures`, are never sent
  anywhere, and uninstalling with **Remove everything** deletes them. The work of all three is done by the phone's own files.
- PDFs have the phone's layouts: full pages, with margins, two per page, or **Custom**, where every scan is dragged and
  resized on the sheet. **This is an ID** offers the ones for IDs instead; it switches itself on when the text says so.
- **Save** makes one PDF (for A4, Letter, long bond, Legal or A5 paper, a size typed in cm or inches, or in the shape
  of the scan, like the phone) or one JPG or PNG per page, several in
  a folder of their own. The preview is laid out by the same code as the file. A page you didn't change is saved exactly as it was, without being compressed again.
- Where Windows has text recognition, PDFs are searchable, **Text** saves only the text, **Hide personal info** covers
  numbers, emails and phone numbers, and new scans are named after what is on them.
- Not on the computer: turning a page upright by its text (Rotate does it by hand), and correcting misread names with the
  word list; Windows reads print well.

## Expense reports

**Expenses** (below the QR code) makes one report of receipts and invoices, as Excel or PDF. Each file added is one receipt.

- The shop, date, total and currency are read with Windows' text recognition and shown beside the picture to be corrected. A
  scan from the phone keeps the shop and date in its file name, because those may have been corrected there.
- The report is laid out by the same code as on the phone (`expenses/`): `ReportPages` draws the pages for the preview and
  the PDF, `ReportWorkbook` writes the Excel file. Its totals and charts are formulas over the list on the second sheet.
- The list lives in memory only. Nothing but the saved report is written, and the receipts themselves are never changed.

## Camera, IDs and ID photos

- **Camera** (below the QR code) uses any camera Windows knows, built in or on USB, through Media Foundation. It
  looks for new ones every two seconds while the screen is open, and goes on with another when one is unplugged. Of
  the sizes a camera offers it takes the largest that still moves smoothly. A photo is the sharpest of four pictures in a row.
- The page's corners are followed in the live picture with the phone's own search. It runs on two threads and rests at
  least half of the time. Without a drawn picture no new ones are made, so a hidden window does little.
- **IDs** makes ID photos (the face is found by Windows) and copies of IDs, front and back, with the phone's own layout code.
- Nothing had to be added to the app for this: camera, text and faces are parts of Windows, called through JNA
  (`desktop/windows`). It has been tried with a real webcam; the tests use films in the
  formats that webcams send, because not every computer that builds this has one.

**Remember this phone** (Settings) keeps the same code after restarts, so the phone can send
without scanning again. **New code** (the round arrow beside the eye) or **Forget phone** makes a
fresh code; a phone that saw the old one can no longer send.

## If the phone can't connect

- The phone says it couldn't reach the computer: check both are on the same Wi-Fi (not a guest
  network, which often keeps devices apart), that the Wi-Fi is Private in Windows, and that
  Scancade is allowed in *Windows Security › Firewall & network protection › Allow an app through firewall*.
- The phone says the computer did not accept the code: the code changed (New code, or Remember was
  turned off). Scan the code on the screen again.
- A VPN on either device can hide the computer from the phone.

## How it works

| Part | File |
|---|---|
| Window, title bar, the size it opens with | `desktop/Main.kt`, `desktop/TitleBar.kt`, `desktop/OpeningSize.kt` |
| One running copy: starting it again shows the open window | `desktop/OneCopy.kt` |
| Giving memory back to Windows | `desktop/Memory.kt`, `smallMemory` in `build.gradle.kts` |
| Screens | `desktop/ui/ReceiveScreen.kt`, `desktop/ui/SettingsScreen.kt`, `desktop/ui/QrCode.kt` |
| Pixel style (from the phone app) | `ui/pixel/*`, `ui/theme/Theme.kt`, `resources/font/*.ttf` |
| States shown on screen, Delete, Clear history | `desktop/ReceiverModel.kt`, `desktop/ui/Dialogs.kt` |
| History kept across restarts, files sent together | `desktop/History.kt`, `desktop/HistoryEntries.kt` |
| Properties of a file | `desktop/FileDetails.kt`, `desktop/ui/Properties.kt` |
| The protocol: hello, files, done | `desktop/receive/ReceiveServer.kt`, `MiniHttp.kt` |
| Safe file names, never overwriting | `desktop/receive/FileNames.kt` |
| Which addresses go in the QR code | `desktop/receive/LocalNetwork.kt` |
| Encryption (the phone's own file, unchanged) | `transfer/TransferCrypto.kt` |
| Page editing: finding the page, flattening, filters, background (the phone's own files, unchanged) | `imaging/*` except the six below, `export/JpegPdfWriter.kt`, `export/PaperSize.kt`, `data/PageFilter.kt` |
| The desktop's own picture handling (instead of Android's) | `imaging/ImageProcessor.kt`, `imaging/Raster.kt`, `imaging/PictureFiles.kt`, `imaging/SheetWork.kt`, `imaging/ObjectWork.kt`, `imaging/SignWork.kt` |
| Editor and import | `desktop/edit/Editor.kt`, `Opening.kt`, `PdfPages.kt`, `desktop/ui/EditorScreen.kt` |
| Books, objects, signatures | `desktop/ui/ObjectTool.kt`, `desktop/ui/SignTool.kt`, `imaging/ObjectWork.kt`, `imaging/SignWork.kt`; the phone's own `imaging/BookFold.kt`, `ObjectFinder.kt`, `PageRepair.kt`, `CutWords.kt`, `sign/*`, `ui/sign/*` |
| Choosing pictures: folders, previews | `desktop/edit/PictureFolders.kt`, `desktop/KnownFolders.kt`, `desktop/ui/PictureChooser.kt` |
| The preview when saving | `desktop/ui/SavePreview.kt` |
| Saving all files or none | `desktop/edit/NewFiles.kt` |
| Cameras: which one, its pictures, taking photos | `desktop/camera/CameraSession.kt`, `desktop/ui/CameraScreen.kt` |
| Windows' cameras, text recognition and face search | `desktop/windows/WindowsCameras.kt`, `Recognition.kt`, `Com.kt` |
| ID photos and IDs | `desktop/idphoto/SheetMaker.kt`, `desktop/ui/IdScreens.kt`; the phone's own `idphoto/*`, `export/PageLayouts.kt`, `export/Placement.kt`, `ui/layout/*` |
| Types, names and personal info (the phone's own files, unchanged) | `smart/*` |
| Licenses | `resources/licenses/*`, `desktop/LicenseFiles.kt`, `desktop/ui/LicensesScreen.kt`; the phone's own `licenses/*`, `ui/licenses/*` |

- Each file is decrypted as it streams in and written under a hidden temporary name; only when the
  whole file has decrypted correctly is it renamed into place. Anything else (wrong key, changed
  data, cut short, the phone stopping or going quiet for 45 s) is deleted and shown as a plain reason.
- Only callers on this network are answered (private, link-local or this computer's own subnets).
  Wrong tokens are slowed down; files over 4 GB, or bigger than the free disk space, are refused.
- Settings live in `%USERPROFILE%\.scancade\settings.properties`. The token and key are stored there
  only while Remember this phone is on. The history is beside it in `history.json`.
- Photos are kept in memory only at the sizes shown, and read again in full for saving. For the screen, a large JPG is
  read at a half or a quarter of its size, which takes a fraction of the memory. A few seconds
  after starting, after the editor closes and when the window is minimised, Scancade cleans up and tells
  Windows it may use the memory that isn't needed for waiting. The small animations move in steps and
  stop while another window is in front, so waiting takes hardly any processor time.
- Half-received or half-saved files (`.scancade-….part`) left by a crash or power cut are removed from
  the save folder at the next start, once they are 10 minutes old.
- The pixel fonts are drawn at whole multiples of their pixel grid for your screen scaling, so they
  stay sharp at 100 %, 125 %, 150 % and 200 %.
- The cyan edge that shows which button the keyboard is on appears only after Tab or an arrow key;
  a mouse click, or coming back from Explorer or a Windows dialog, hides it (`ui/pixel/KeyboardFocus.kt`).

## Licenses

*Settings › Licenses* shows Scancade's license and those of everything in the app, without internet. The list is
`src/main/resources/licenses/licenses.txt`, with the texts beside it. When a library is added, updated or removed,
`LicensesTest` fails and names the lines to correct; `.\gradlew.bat listLibraries` writes all libraries into
`build\licenses\libraries.txt`. How to go about it is in [the phone app's README](../ScancadeAndroid/README.md#licenses).

The texts about Java aren't in the list. They are read from the `legal` folder of the Java that Scancade brings along, so
they always belong to that version. Skiko is one library for Gradle, but has Skia and other parts inside, which the
test can't see: look at them again when Compose, and Skiko with it, gets a newer version.

## Tests

`.\gradlew.bat test` runs more than 200 tests (one to three minutes):

- **PhoneEndToEndTest**: the phone's own `TransferClient.kt` and `PairingInfo.kt` (copied unchanged
  from the Android app; `SharedCodeTest` checks they still match) read the desktop's QR code and send
  made-up PDFs, JPEG pages and text over a real connection on this computer. Also: an old code is
  refused, cancelling on the phone leaves no half file, a remembered phone works after a restart.
- **ReceiveServerTest**: the protocol byte by byte: tokens, tampered data, wrong key, renamed or
  cut-off files, hang-ups, stalls, size limits, name clashes, folder escapes.
- **ScreensTest**: draws every screen and state into `build\screens` at 150 % and 100 %, and reads
  the QR code back from the drawn pixels.
- **HistoryTest**: the history after a restart, files sent together, Delete, a failed Delete, clearing one entry or all, files deleted
  or moved in the folder (also while Scancade was closed), unplugged drives, a damaged history file.
- **FileDetailsTest**: what Properties say about pictures, PDFs, damaged files and files that are gone.
- **OpeningSizeTest**: the window opens no larger than the screen, and the code and every button fit in it.
- **EditorToolsFlowTest**: also downloads a signature, takes the file in again, and clicks Cade in the banner.
- **SkyTest**: the main screen in the morning, by day, in the evening and at night.
- **ReadmeBannerTest**: draws the moving picture at the top of the README, `build\screens\readme-banner.gif`.
- **AppFlowTest**: clicks through the real screens: Delete and Clear history ask first, Cancel keeps
  everything, Settings can clear too, a file deleted in Explorer leaves the screen.
- **ImagingTest**: the phone's page code on the computer: a made-up photo of a page on a table is
  found within 25 pixels and cut out flat at A4 shape, a loose crop's background is removed, every
  filter runs, camera-turned photos come out upright, see-through PNGs lie on white.
- **EditorTest**: Import, Save as PDF, JPG or PNG (never overwriting, the files opened untouched, unchanged
  pages kept byte for byte), every paper size, editing a received PDF, moving and removing pages, broken files reported.
- **EditorFlowTest**: clicks through Import → filter → Save into the History, and editing a received
  PDF then leaving without saving. **EditorScreensTest** draws the editor into `build\screens`.
- **PictureChooserTest**: what a folder shows and in which order, previews that are quick and the right way up, choosing
  with clicks, Shift and the keyboard, a drive that doesn't answer, and importing what was chosen.
- **SavePreviewTest**: the preview has the pages of the file, and hides what the file will hide.
- **SharedCodeTest**: every file copied from the phone app is still the same as the phone's.
- **LicensesTest**: every library in the app is on the Licenses page and every text can be read there, Java's as well;
  draws the page into `build\screens`.
- **DamagedFilesTest**: broken, looping and deeply nested PDFs are refused without a crash, a typed
  letter with one picture isn't taken for a scan, grey JPGs and camera-turned pages save correctly.
- **OneCopyTest**: a second start asks the first copy to show its window; one that hangs doesn't keep Scancade from starting.
- **FileNamesTest**, **LocalNetworkTest**.

All test documents and photos are made up (`MadeUpScans.kt`, `MadeUpPhotos.kt`), and the tests never
use the real Recycle Bin.
