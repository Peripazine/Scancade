<p align="center">
  <img src="docs/images/banner.gif" alt="Scancade, the private pocket document scanner" width="100%">
</p>

<p align="center">
  <b>Scan paper with your phone, get clean and searchable PDFs, and send them straight to your computer.</b><br>
  No account. No ads. No watermark.
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B-1FA38C?style=flat-square&logo=android&logoColor=white" alt="Android 8.0 or newer">
  <img src="https://img.shields.io/badge/Windows-10%20%7C%2011-2E7BC4?style=flat-square" alt="Windows 10 or 11">
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-0D2C53?style=flat-square&logo=kotlin&logoColor=white" alt="Made with Kotlin and Jetpack Compose">
  <img src="https://img.shields.io/badge/Works-offline-FFD60A?style=flat-square" alt="Works offline">
  <a href="https://ko-fi.com/peripazine"><img src="https://img.shields.io/badge/Ko--fi-Support%20Scancade-FF6B7A?style=flat-square&logo=kofi&logoColor=white" alt="Support Scancade on Ko-fi"></a>
</p>

<p align="center">
  <a href="#download">Download</a> ·
  <a href="#screenshots">Screenshots</a> ·
  <a href="#features">Features</a> ·
  <a href="#privacy">Privacy</a> ·
  <a href="#roadmap">Roadmap</a> ·
  <a href="#support">Support</a> ·
  <a href="#disclaimer">Disclaimer</a> ·
  <a href="#build-from-source">Build</a> ·
  <a href="GUIDE.md"><b>Full guide</b></a>
</p>

## About

Scancade is a document scanner in two parts that work together:

- **Scancade for Android** photographs a page, finds its edges, flattens and cleans it, reads the text and
  files it under a sensible name.
- **Scancade Desktop for Windows** receives your scans over your own Wi-Fi, encrypted, edits pages on a
  bigger screen, and scans with a webcam.

Everything happens on your own devices, in a navy and yellow pixel-art style.

## Download

> [!IMPORTANT]
> Scancade is a free personal project, provided **as is** and without any warranty. By installing or using it, you
> accept that you do so **at your own risk**. Please read the [disclaimer](#disclaimer) first, and download Scancade
> only from this page.

| Device | File | Install |
|---|---|---|
| **Android** 8.0 or newer | [**Scancade-Android-0.81.0.apk**](https://github.com/Peripazine/Scancade/releases/download/v0.81.0/Scancade-Android-0.81.0.apk) | Open it on the phone, allow installing when asked, tap **Install**. |
| **Windows** 10 or 11 | [**Scancade-Windows-Setup-0.71.0.exe**](https://github.com/Peripazine/Scancade/releases/download/v0.81.0/Scancade-Windows-Setup-0.71.0.exe) | Open it. If Windows warns, choose **More info › Run anyway**. Click through to **Finish**. On first start, allow **Private networks**. |
| **Windows**, no install | [**Scancade-Windows-Portable-0.71.0.zip**](https://github.com/Peripazine/Scancade/releases/download/v0.81.0/Scancade-Windows-Portable-0.71.0.zip) | Extract it and open `Scancade.exe`. |

> [!NOTE]
> **Version 0.81 is a major update** (0.71 on the computer). It adds **books**, hands-free, with the left and the right
> page saved separately, **removing objects** such as a pen or a finger from a page, **signatures and stamps**, a new
> **Crop**, a second way to scan **large sheets**, and cameras that turn with your phone.
> [Everything that is new in 0.81.0](https://github.com/Peripazine/Scancade/releases/tag/v0.81.0)
>
> Is your Scancade older than 0.41 (0.31 on the computer)? Its **Update** button can't get this version: install the new
> file over it, and your scans stay.

**Send your first scan:** put both devices on the same Wi-Fi, open a scan on the phone, tap the computer icon,
then **Scan QR code on computer**. It arrives in `Downloads\Scancade`.

**Updating:** both apps look for a newer version once a day and tell you on their home screen. **Update** there
downloads and installs it: on the phone Android asks you to confirm, on the computer Scancade closes and opens again by
itself. Your scans and settings stay. **What's new** in the app says what has changed. Update both apps together. (Versions older than
Android 0.41.0 and Desktop 0.31.0 can't update themselves any more: download the new file and install it over the old
one.)

The [guide](GUIDE.md) explains every step, every screen and what to do when something goes wrong. Older
versions and changes are on the [Releases page](https://github.com/Peripazine/Scancade/releases).

## Screenshots

### On the phone

| Your scans | Finds the page | Cleans it up | Understands it | Prints ID photos |
|:---:|:---:|:---:|:---:|:---:|
| <img src="docs/images/phone-home.png" alt="Home screen with four sample scans" width="165"> | <img src="docs/images/phone-live.png" alt="The camera pointed at a receipt on a table, with a yellow frame around the receipt" width="165"> | <img src="docs/images/phone-filter.png" alt="The same receipt, straight and white, with the filters below" width="165"> | <img src="docs/images/phone-document.png" alt="An invoice with its total, due date and a reminder button" width="165"> | <img src="docs/images/phone-idphotos.png" alt="A sheet with twenty ID photos of a drawn person in three sizes" width="165"> |

### On the computer

| Receive scans | Edit pages |
|:---:|:---:|
| <img src="docs/images/desktop-receive.png" alt="The desktop app with four received files" width="430"> | <img src="docs/images/desktop-edit.png" alt="The desktop editor with a receipt, its pages and the filters" width="430"> |

### Expense report

Made on the phone or on the computer, as PDF or as an Excel file with the same look:

<p align="center"><img src="docs/images/expense-report.png" alt="An expense report with the robot, the total, charts by month and by shop, and nine receipts" width="560"></p>

<sub>All documents, shops, people and devices in these pictures are made up.</sub>

## Features

### Scan

- **Shows the page's corners live** while you point the camera at it, with a light for dark rooms. Prefer your phone's
  own camera app? Switch the live view off.
- **Sharp photos:** focuses on the page before it takes the photo, or on any spot you tap.
- **Photo quality** to choose from, such as HD, FHD, 4K or more, as far as your phone's camera allows.
- **Finds the page for you**, including the round corners of IDs and cards. **Crop** it your way: drag a
  corner or a whole side, turn the photo, or take all of it. A small window shows the spot larger while you drag.
- **Flat, true-to-size pages.** Straightens photos taken at an angle and flattens curved paper.
- **Ten filters** with a live preview: Original, Magic color, No shadows, Lighten, Sharpen, Grayscale, B&W,
  Warm paper, Invert and Pixel art. IDs and cards keep their real colors.
- **Remove background** hides the table around the page and the fingers that hold it, and keeps headings printed up to the edge.
- **Blur check** warns you before you save a photo that is out of focus, and sharpens slight blur.
- **Large sheets:** take several photos of a poster, plan or drawing, and Scancade joins them into one page. Or use the
  **Guided sweep:** move the phone over the sheet, and it takes the photos by itself and shows what is still missing.
- **Books:** one photo becomes the left and the right page, flat and upright, with a frame that shows where the book belongs.
  Switch on **Auto** to go hands-free: turn the pages, and Scancade takes a photo each time new ones lie still.
- **Upright or sideways:** hold the phone as it suits the page, even when it is locked to portrait. The icons turn with it.
- **Remove objects:** a pen, a coin or a finger on the page disappears, and lines, tables, colors and pictures go on where it
  was. Words that were cut off are completed if only one fits, for you to check. Text that was hidden completely comes back
  from a second photo, never from guessing.
- **Import photos** you already have, or let the optional auto capture take the picture.
- **ID photos, ready to print:** turn one photo into a sheet of **1×1**, **2×2**, passport or wallet photos. Scancade
  frames the face, you choose how many of each, and it prints in the real size on photo paper, A4 or bond paper.
  The camera can show an outline for your head and shoulders, for selfies too.
- **IDs, front and back:** scan both sides and get a PDF in the card's real size, with both in the middle of one page, or on
  two pages that line up when you print back to back.
- **Edit later:** change the filter, crop, background or flattening of any saved page.

### Organize

- **Smart names** from what's on the page, such as *Receipt · Golden Bakery · 18 Dec 2026*.
- **Corrects bad handwriting in names:** *Pidkke Bal keomp* becomes *Pickle Ball Accomplishments*. It knows
  English, Filipino, Cebuano and Spanish words, you choose which to use, and it works offline. It starts with English.
- **Search inside every scan**, not only in the names.
- **Large pictures or a list:** switch the view with one tap. Hold a scan to select several, then set their type or delete them together.
- **Sorted your way:** by name, by date, or in your own order: hold a scan and drag it to its place.
- **Reminders** for expiry and due dates that Scancade spots on IDs, bills and warranties. If one was misread, tap it to
  correct it beside the scan.
- **Expense reports:** your receipts and invoices become one neat **Excel** file or **PDF**, with totals, charts by month and
  by shop, and a list of everything. Scancade reads the shop, date and total, and you can correct each of them first. On the
  phone and on the computer.
- **Read aloud, copy or share** the text on any page.

### Share

- **See it before you send it:** a preview shows the pages of the file with the layout, paper and hidden info you chose.
- **Your own layout:** drag, resize and turn the scans on the sheet until the page looks right, for IDs and other documents.
- **Sign and stamp:** save your signature once, drawn or from a photo, and put it on any page with one tap. Stamps such as PAID or
  RECEIVED too, with your own words and the date. It works right after cropping a new scan, and later on too. *Signatures and
  stamps* on the home screen keeps them in one place, and downloads them as PNG (see-through) or JPG for other apps.
- **PDF, JPG, PNG or text**, in full quality or as a smaller file for email.
- **Paper sizes for PDFs:** A4, Letter, long bond (8.5 × 13 in), Legal or A5, ready to print, any size you type in
  cm or inches, or fitted to the scan.
- **Searchable PDFs:** the text can be searched and copied in any PDF reader.
- **Hide personal info:** blacks out card numbers, ID and account numbers, emails and phone numbers in the
  copy you share. Your own scan isn't changed.
- **Download to your phone:** save scans, IDs, ID photo sheets and expenses in **Downloads › Scancade**, where your other
  apps find them.
- **Google Drive, if you like:** save a copy of a scan to your own Drive. The Google Drive app on your phone does the
  uploading, and you choose the account and the folder.

### On the computer

- **Send by QR code**, straight over your Wi-Fi. The phone can remember the computer for next time.
- **Sorted for you:** a scan sent as several pictures gets a folder of its own, named after the scan.
- **History** of received files, sorted by time, by name or by dragging them into your own order, to open, find in File
  Explorer or delete, with the properties of each one. Files sent together are one entry, and you can clear one entry
  without deleting its files.
- **One type at a time:** receipts, invoices, IDs, contracts, letters and notes each have a button above the History, as in
  the phone app.
- **Choose pictures by looking at them:** large previews, your usual folders at the side, and numbers that show the order
  of the pages.
- **See it before you save it:** a preview shows every page as it will be in the file.
- **Full page editor** with the same crop, filters, flattening and background removal, for received scans
  and for pictures already on the computer.
- **Books, objects and signatures:** split a photo of an open book into its pages, remove what lies on a page, and sign or stamp
  it with the mouse.
- **Scan with a webcam:** the one built into your computer, or any USB camera, with the page's corners shown live.
- **ID photos, IDs, front and back, and large sheets**, made on the computer too.
- **Reads the pages** with the text recognition of Windows: searchable PDFs, names from what's on the page, plain text,
  and personal info blacked out in the copy you save.
- **Light in the background:** keeps receiving while minimized and uses little memory.
- **One installer for everything:** run it again to update, repair or uninstall Scancade. Uninstalling can keep
  your settings or remove everything, and never touches the scans you received.

## Privacy

- Scanning, text recognition, naming and finding personal info all run **on the phone**, or on your computer when you
  use the desktop app.
- Scans are kept inside the app. **Download** puts a copy into your phone's Downloads, where other apps can open it.
- Scans leave the phone only when **you** share them, save a copy to your Google Drive or send them to your computer.
  Scancade never sees your Google account: the Google Drive app does the uploading.
- The **camera** is used only while you scan or take a photo. The live view is looked at on that device, and only
  the photos you take are kept.
- **Signatures** you save stay on that phone or computer, in Scancade's own folder. Only pages you signed and files you download
  contain them.
- Transfers are encrypted with **AES-256-GCM**, with a key that exists only in the QR code on your screen, and
  never go through the internet. The [transfer protocol](ScancadeAndroid/docs/TRANSFER_PROTOCOL.md) is documented.
- The **update check** reads one small public file on GitHub with the newest version and what is new in it. It sends nothing
  about you or your scans, and can be switched off in the Settings of each app.
- **Updates are checked before they are installed.** Scancade installs only a file signed for with the creator's
  release key. One that is incomplete, changed, or older than what you have is refused, and nothing is installed
  unless you choose **Update**.
- **Why the phone app may ask to install apps:** Android wants that permission from any app that updates itself outside
  the Play Store. Scancade uses it only for its own updates, and Android asks you to confirm them. You can
  refuse it and install new versions by hand.
- Google's ML Kit, which reads text and QR codes, may send Google usage and performance statistics.

## Roadmap

Planned for later versions, and the order may change. What is ticked is in the apps already.

### Scanning

- [x] **Large sheets:** scan posters, plans and drawings that are too big for one photo. You take them piece by piece,
  and Scancade joins the pieces into one page.
- [x] **Books, hands-free:** leaf through a book with the phone above it. Scancade takes a picture of each new pair of
  pages without a tap, and saves the left and the right page separately.
- [x] **Remove objects:** take a pen, a coin or a finger off a page that is already in the photo.

### Scans you can edit

- [ ] **To Excel:** turn a scanned table into a spreadsheet, with its rows and columns in place.
- [ ] **To Word:** turn a scan into a Word document you can edit, with its headings and paragraphs kept.

### Signing

- [x] **Sign and stamp:** put your saved signature or a stamp on any page, while you scan or later, and manage all of them from the home screen.

### Printing

- [x] **ID photos, ready to print:** turn a formal picture into **1×1 inch**, **2×2 inch** and other common sizes.
  Scancade crops it to the right shape, you choose how many pieces of each size you need, and it fills the sheet.
- [x] **IDs, front and back:** scan both sides of an ID and get a PDF in the card's real size, with both sides on one
  page, or on two pages that line up when you print back to back.
- [x] **Paper sizes for PDFs:** choose A4, Letter, Legal, long bond paper (8.5 × 13 in) and more.

### Expenses

- [x] **A better expenses spreadsheet:** a neatly laid out Excel file or PDF with totals and charts, instead of a plain list.
- [x] **Save it straight to the phone**, without going through the share menu.

### Saving

- [x] **Google Drive:** save scans to your own Google Drive from the phone. It's optional: Scancade keeps working offline and
  without an account, and nothing goes to Drive unless you choose it.

### Google Play

- [ ] **Play Store release:** if enough people download or support Scancade, it will come to the Google Play Store too.

Smaller ideas for the phone app are in its [own README](ScancadeAndroid/README.md#roadmap).

## Support

Scancade is free for everyone: no ads, no account and nothing to unlock. We make it for free too, so every support means
a lot. If Scancade helps you, you can say thanks here:

<p align="center">
  <a href="https://ko-fi.com/peripazine"><img src="https://img.shields.io/badge/Support%20Scancade%20on%20Ko--fi-FF6B7A?style=for-the-badge&logo=kofi&logoColor=white" alt="Support Scancade on Ko-fi"></a><br>
  <a href="https://ko-fi.com/peripazine">ko-fi.com/peripazine</a>
</p>

The same link is in both apps, under **Settings › Support Scancade**. Support is voluntary. Everyone gets the same app, and a tip doesn't buy extra features, a warranty or a promise about the
[roadmap](#roadmap). Telling a friend about Scancade helps too.

## Disclaimer

By downloading, installing or using Scancade, you agree to the following:

- **No warranty.** Scancade is provided "as is" and "as available", without warranties of any kind, express or
  implied. It may contain errors, and it may change or stop being updated at any time.
- **No liability.** As far as the law allows, the creator of Scancade is not liable for any loss or damage that comes
  from using it or not being able to use it. This includes lost or damaged scans, wrong or missed information, and
  problems with a device.
- **Keep your originals and a backup.** Scans are stored only on your own devices. Uninstalling the phone app deletes
  the scans in it, and nobody can bring them back for you.
- **Check the results.** Names, dates, totals, reminders and the text that is read can be wrong, and **Hide personal
  info** can miss something. Look over every document before you rely on it or share it.
- **You are responsible for what you scan.** Only scan, share and print documents you have the right to use, and
  follow the law where you live. Never use Scancade to forge or misuse IDs or other documents.
- **Use the official downloads.** The [license](#license) lets others share and change Scancade, but the creator answers
  for no copy from another website or person: it may have been changed.

Scancade is an independent project. It isn't made, endorsed or checked by Google, Microsoft or any other company named
on this page. If you don't agree with this disclaimer, please don't install or use Scancade. The disclaimer takes away none
of the rights that the [MIT License](#license) gives you.

**How it was made:** Scancade was created by [Peripazine](https://github.com/Peripazine) with the help of
[Claude](https://claude.com), the AI assistant made by Anthropic, which helped write and test the code and this guide.
Anthropic doesn't endorse Scancade and isn't responsible for it.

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

## License

Scancade's own code, pixel art and fonts are free to use, change and share under the [MIT License](LICENSE). Keep the
copyright notice with every copy.

Some parts come from others and keep their own terms:

- The word list, [`words.txt`](ScancadeAndroid/app/src/main/assets/words.txt), is built from other people's lists and
  shared under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). See [Credits](#credits).
- The libraries Scancade uses have their own licenses. Google's ML Kit, which the phone app uses to read text and QR
  codes and for Google's own scan screen, is free to use but isn't open source.

Both apps list all of them, with their full texts, under **Settings › Licenses**.

## Credits

The words Scancade corrects names and completes cut words with come from these open word lists, shortened and combined:

- [SymSpell](https://github.com/wolfgarbe/SymSpell) by Wolf Garbe (English), MIT License.
- [wordfreq](https://github.com/LuminosoInsight/wordfreq) by Robyn Speer (Filipino),
  [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).
- [FrequencyWords](https://github.com/hermitdave/FrequencyWords) by Hermit Dave (Spanish), made from
  [OpenSubtitles](https://www.opensubtitles.org/), CC BY-SA 4.0.

The combined list, [`words.txt`](ScancadeAndroid/app/src/main/assets/words.txt), is shared under CC BY-SA 4.0 too. The
full notices are in [`words-credits.txt`](ScancadeAndroid/app/src/main/assets/words-credits.txt), which is also inside the app.
