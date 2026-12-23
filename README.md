<p align="center">
  <img src="docs/images/banner.png" alt="Scancade, the private pocket document scanner" width="100%">
</p>

<p align="center">
  <b>Scan paper with your phone, get clean and searchable PDFs, and send them straight to your computer.</b><br>
  No account. No cloud. No ads. No watermark.
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B-1FA38C?style=flat-square&logo=android&logoColor=white" alt="Android 8.0 or newer">
  <img src="https://img.shields.io/badge/Windows-10%20%7C%2011-2E7BC4?style=flat-square" alt="Windows 10 or 11">
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-0D2C53?style=flat-square&logo=kotlin&logoColor=white" alt="Made with Kotlin and Jetpack Compose">
  <img src="https://img.shields.io/badge/Works-offline-FFD60A?style=flat-square" alt="Works offline">
</p>

<p align="center">
  <a href="#download">Download</a> ·
  <a href="#screenshots">Screenshots</a> ·
  <a href="#features">Features</a> ·
  <a href="#privacy">Privacy</a> ·
  <a href="#build-from-source">Build</a> ·
  <a href="GUIDE.md"><b>Full guide</b></a>
</p>

## About

Scancade is a document scanner in two parts that work together:

- **Scancade for Android** photographs a page, finds its edges, flattens and cleans it, reads the text and
  files it under a sensible name.
- **Scancade Desktop for Windows** receives your scans over your own Wi-Fi, encrypted, and edits pages on a
  bigger screen.

Everything happens on your own devices, in a navy and yellow pixel-art style.

## Download

| Device | File | Install |
|---|---|---|
| **Android** 8.0 or newer | [**Scancade-Android.apk**](https://github.com/Peripazine/Scancade/releases/latest/download/Scancade-Android.apk) | Open it on the phone, allow installing when asked, tap **Install**. |
| **Windows** 10 or 11 | [**Scancade-Windows-Setup.exe**](https://github.com/Peripazine/Scancade/releases/latest/download/Scancade-Windows-Setup.exe) | Open it. If Windows warns, choose **More info › Run anyway**. Click through to **Finish**. On first start, allow **Private networks**. |
| **Windows**, no install | [**Scancade-Windows-Portable.zip**](https://github.com/Peripazine/Scancade/releases/latest/download/Scancade-Windows-Portable.zip) | Extract it and open `Scancade.exe`. |

**Send your first scan:** put both devices on the same Wi-Fi, open a scan on the phone, tap the computer icon,
then **Scan QR code on computer**. It arrives in `Downloads\Scancade`.

**Updating:** both apps look for a newer version once a day and tell you on their home screen; **Update** there
downloads it. Open the file to install it: your scans and settings stay. Update both apps together.

The [guide](GUIDE.md) explains every step, every screen and what to do when something goes wrong. Older
versions and changes are on the [Releases page](https://github.com/Peripazine/Scancade/releases).

## Screenshots

### On the phone

| Your scans | Finds the page | Cleans it up | Understands it |
|:---:|:---:|:---:|:---:|
| <img src="docs/images/phone-home.png" alt="Home screen with four sample scans" width="210"> | <img src="docs/images/phone-corners.png" alt="A receipt on a table with a yellow corner on each of its corners" width="210"> | <img src="docs/images/phone-filter.png" alt="The same receipt, straight and white, with the filters below" width="210"> | <img src="docs/images/phone-document.png" alt="An invoice with its total, due date and a reminder button" width="210"> |

### On the computer

| Receive scans | Edit pages |
|:---:|:---:|
| <img src="docs/images/desktop-receive.png" alt="The desktop app with its QR code and three received files" width="430"> | <img src="docs/images/desktop-edit.png" alt="The desktop editor with a receipt, its pages and the filters" width="430"> |

<sub>All documents, shops, people and devices in these pictures are made up.</sub>

## Features

### Scan

- **Finds the page for you**, including the round corners of IDs and cards. Drag any corner to adjust it.
- **Flat, true-to-size pages.** Straightens photos taken at an angle and flattens curved paper.
- **Ten filters** with a live preview: Original, Magic color, No shadows, Lighten, Sharpen, Grayscale, B&W,
  Warm paper, Invert and Pixel art. IDs and cards keep their real colors.
- **Remove background** hides the table around the page and the fingers that hold it, and keeps headings printed up to the edge.
- **Blur check** warns you before you save a photo that is out of focus, and sharpens slight blur.
- **Import photos** you already have, or let the optional auto capture take the picture.
- **Edit later:** change the filter, corners, background or flattening of any saved page.

### Organize

- **Smart names** from what's on the page, such as *Receipt · Golden Bakery · 18 Dec 2026*.
- **Corrects bad handwriting in names:** *Pidkke Bal keomp* becomes *Pickle Ball Accomplishments*. It knows
  English, Filipino, Cebuano and Spanish words, you choose which to use, and it works offline.
- **Search inside every scan**, not only in the names.
- **Reminders** for expiry and due dates that Scancade spots on IDs, bills and warranties.
- **Expenses, right with your invoices:** choose the **Invoice** filter and export the shop, date, total and
  currency of all your invoices and receipts to a spreadsheet (CSV).
- **Read aloud, copy or share** the text on any page.

### Share

- **PDF, JPG, PNG or text**, in full quality or as a smaller file for email.
- **Searchable PDFs:** the text can be searched and copied in any PDF reader.
- **Hide personal info:** blacks out card numbers, ID and account numbers, emails and phone numbers in the
  copy you share. Your own scan isn't changed.

### On the computer

- **Send by QR code**, straight over your Wi-Fi. The phone can remember the computer for next time.
- **Sorted for you:** a scan sent as several pictures gets a folder of its own, named after the scan.
- **History** of received files, to open, find in File Explorer or delete.
- **Full page editor** with the same filters, corners, flattening and background removal, for received scans
  and for pictures already on the computer.
- **Light in the background:** keeps receiving while minimized and uses little memory.
- **One installer for everything:** run it again to update, repair or uninstall Scancade. Uninstalling can keep
  your settings or remove everything, and never touches the scans you received.

## Privacy

- Scanning, text recognition, naming and finding personal info all run **on the phone**.
- Scans leave the phone only when **you** share them or send them to your computer.
- Transfers are encrypted with **AES-256-GCM**, with a key that exists only in the QR code on your screen, and
  never go through the internet. The [transfer protocol](ScancadeAndroid/docs/TRANSFER_PROTOCOL.md) is documented.
- The **update check** reads one small public file on GitHub with the number of the newest version. It sends nothing
  about you or your scans, and can be switched off in the Settings of each app.
- Google's ML Kit, which reads text and QR codes, may send Google usage and performance statistics.

## Build from source

Both apps are written in Kotlin with Jetpack Compose and need **JDK 17**. The Android app also needs the
**Android SDK**; put its location in `ScancadeAndroid/local.properties`.

```powershell
# Android: ScancadeAndroid\app\build\outputs\apk\debug\app-debug.apk
cd ScancadeAndroid
.\gradlew.bat assembleDebug testDebugUnitTest

# Windows: opens the app
cd ..\ScancadeDesktop
.\gradlew.bat test run
```

| Folder | Contents |
|---|---|
| [`ScancadeAndroid`](ScancadeAndroid/README.md) | The Android app: features in detail, tests, project layout and how to make a release |
| [`ScancadeDesktop`](ScancadeDesktop/README.md) | The Windows app: build, tests, packaging and settings |
| [`docs/images`](docs/images) | The pictures on this page |

## Credits

The words Scancade corrects names with come from these open word lists, shortened and combined:

- [SymSpell](https://github.com/wolfgarbe/SymSpell) by Wolf Garbe (English), MIT License.
- [wordfreq](https://github.com/LuminosoInsight/wordfreq) by Robyn Speer (Filipino),
  [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).
- [FrequencyWords](https://github.com/hermitdave/FrequencyWords) by Hermit Dave (Spanish), made from
  [OpenSubtitles](https://www.opensubtitles.org/), CC BY-SA 4.0.

The combined list, [`words.txt`](ScancadeAndroid/app/src/main/assets/words.txt), is shared under CC BY-SA 4.0 too. The
full notices are in [`words-credits.txt`](ScancadeAndroid/app/src/main/assets/words-credits.txt), which is also inside the app.
