# Scancade guide: install and use

Scancade has two parts:

- **Scancade for Android** scans paper with the phone's camera and turns it into clean PDFs, pictures
  and searchable text.
- **Scancade Desktop for Windows** receives scans from the phone over your Wi-Fi, encrypted, and can
  edit pages on the computer.

Neither needs an account, and both work without the internet, which they only use to look for updates. Your
scans stay on your devices.

## Quick start

1. **Phone:** on the phone, download [`Scancade-Android.apk`][apk], open it, allow installing when
   Android asks, and tap **Install**.
2. **Computer:** download [`Scancade-Windows-Setup.exe`][setup] and open it. If Windows warns, click
   **More info › Run anyway**. Click **Next**, **Next**, **Install** and **Finish**: Scancade opens, and
   when Windows asks, allow it on **Private networks**.
3. **Send a scan:** put both on the same Wi-Fi. On the phone, scan a page, open it, tap the computer
   icon, then **Scan QR code on computer**, and point the camera at the code on the computer's screen.
   The scan arrives in **Downloads\Scancade**.

The rest of this guide explains each step and every screen.

[apk]: https://github.com/Peripazine/Scancade/releases/latest/download/Scancade-Android.apk
[setup]: https://github.com/Peripazine/Scancade/releases/latest/download/Scancade-Windows-Setup.exe
[portable]: https://github.com/Peripazine/Scancade/releases/latest/download/Scancade-Windows-Portable.zip
[releases]: https://github.com/Peripazine/Scancade/releases/latest

**Contents**

1. [Download](#1-download)
2. [Install on your phone](#2-install-on-your-phone)
3. [Use the phone app](#3-use-the-phone-app)
4. [Install on your computer](#4-install-on-your-computer)
5. [Send scans from the phone to the computer](#5-send-scans-from-the-phone-to-the-computer)
6. [Use the desktop app](#6-use-the-desktop-app)
7. [When something goes wrong](#7-when-something-goes-wrong)
8. [Privacy](#8-privacy)

---

## 1. Download

| For | File |
|---|---|
| Android phones and tablets, Android 8.0 or newer | [`Scancade-Android.apk`][apk] |
| Windows 10 or 11, 64-bit | [`Scancade-Windows-Setup.exe`][setup] (installer, recommended) |
| Windows, without installing | [`Scancade-Windows-Portable.zip`][portable] |

The links always give the newest version. All files, and what changed in each version, are on the
[Releases page][releases].

---

## 2. Install on your phone

1. On the phone, download [`Scancade-Android.apk`][apk] in your browser. (Or copy it to the phone
   with a USB cable.) If the browser says the file may be harmful, tap **Download anyway**.
2. Open the downloaded file: tap the download notification, or find it in *My Files › Downloads*.
3. Android asks whether this app (your browser or *My Files*) may install apps. Tap **Settings**,
   switch on **Allow from this source**, go back, and tap **Install**.
4. Google Play Protect may say the app is from an unknown developer, because it doesn't come from
   the Play Store. Tap **More details › Install anyway**. (The words differ a little between phones.)
5. Open **Scancade**.

Scancade doesn't ask for the camera permission: it uses your phone's own camera app to take the
picture. It asks to show notifications the first time you add a reminder.

### Updating

When there is a newer version, the home screen says so. Tap **Update**: Scancade downloads it and checks that it is
the real one. Then Android asks you to confirm: tap **Update** (or **Install**). Your scans stay. **Later** puts the
message away for three days.

The first time, Android also asks whether Scancade may install apps. Tap **Settings**, switch on **Allow from this
source** and go back. Scancade uses this only for its own updates.

If the internet drops, or Scancade is closed before the download is finished, nothing is installed and the version
you have keeps working. Tap **Update** again: the download starts from the beginning.

**Coming from 0.13.0 or older:** those versions can't install the update themselves, so this works one more time as
before. **Update** opens your browser, which downloads the file. Open that file and tap **Update**.

To look yourself, open **Settings › Updates** and tap **Check now**. There you can also switch off **Check once
a day**.

**Coming from 0.8.3 or older:** Android treats 0.9.0 as a new app, so it installs beside the old one and starts
empty. Your scans stay in the old app. Send the ones you want to keep to your computer from there before you
update Scancade Desktop, and uninstall the old app only when you no longer need its scans.

### If Android says "App not installed"

The Scancade already on the phone was installed another way (for example by a developer over USB),
so Android won't replace it. Uninstall it first, **but uninstalling deletes its scans**: send the ones
you want to keep to your computer ([section 5](#5-send-scans-from-the-phone-to-the-computer)) or share
them as PDFs before you do.

---

## 3. Use the phone app

### Scan a page

1. On the home screen, tap the big yellow **Scan** button. Your camera app opens. Take the picture and
   confirm it (✓ or **OK**).
2. **Corners.** Scancade finds the page and puts a yellow corner on each of its corners (round ones on
   cards too). Drag a corner to move it, then tap **Next**.
3. **Filter.** You see the page as it will be saved:
   - Pick a filter: **Original, Magic color, No shadows, Lighten, Sharpen, Grayscale, B&W, Warm paper,
     Invert, Pixel art**. Magic color makes paper white and text dark, and keeps the real colours of
     IDs and cards. Swipe the row to see them all.
   - **Flatten page** shows up when the paper is curved, and straightens it.
   - **Remove background** hides what shows around the page (the table, a curled corner) and the
     fingers that hold it. Headings and boxes printed up to the edge of the page stay.
   - The round arrow at the top right turns the page a quarter turn.
   - A yellow note **"A bit blurry"** means the photo is out of focus. The filters sharpen it a little,
     but a new photo from a bit farther away is better.
4. Tap **Add page** to take the next page of the same document, or **Save** when you're done.

**Tips for good scans:** use even light and avoid your own shadow; hold the phone flat above the
paper; keep the whole page in the picture; don't go too close, or the camera can't focus.

### Scan photos you already have

Tap **Import** on the home screen and pick one or more photos. Each one goes through the same corners
and filter steps.

### Auto capture (optional)

In **Settings** (the gear), **Auto capture** uses Google's scanner instead, which finds the page and
takes the picture by itself. It needs Google Play services and is off unless you switch it on.

### Your scans (home screen)

- Your scans are listed with the one you changed last at the top. The chips above them (Receipt,
  Invoice, ID / Card, …) show one type only.
- Scancade reads the text and names each scan, for example *Receipt · Golden Bakery · 18 Dec 2026*. Words
  that were hard to read, such as bad handwriting, are corrected to the closest real word. If the name still
  isn't right, **Rename** the scan: Scancade learns the words you type and never changes that name again.
- A scan nobody could read a title from is named by its date, such as *Scan 18 Dec 2026, 14:05*.
- **Search** (the magnifier) looks in the names and in the text inside every page.
- **Hold a scan** to **Open**, **Rename**, see its **Properties** (pages, size on the phone, when it was
  scanned and changed, and for bills and receipts the date, total and shop) or **Delete** it.
- **Expenses** appears when you tap the **Invoice** chip. **Export** makes one spreadsheet (CSV) of all your
  invoices and receipts, with shop, date, total and currency, and lets you share it to Excel, Google Sheets or
  email.
- **Reminders** (the bell) lists your upcoming reminders.

### A document

Tap a scan to open it.

- **Pages:** tap a page to open it. Hold a page to move it earlier or later, or to delete it (after asking).
- **What Scancade found:** the type, the shop, dates such as "valid until" or "due" with a one-tap
  reminder, and personal info it noticed (card or ID numbers, emails, phone numbers). Tap the type to
  change it.
- **Add pages:** **Use camera** or **Import photos**.
- **Share:** choose **PDF**, **Images (JPG)**, **Images (PNG)** or **Text (TXT)**; **Full quality** or
  **Smaller file** (for email limits). PNG keeps every detail of the saved page, but the files are several
  times larger than JPG. For a PDF, choose the **Paper size**: **A4**, **Letter** (short bond), **Long bond**
  (8.5 × 13 inches), **Legal**, **A5**, or **Fit to scan** (no white around the page, for reading on a
  screen). A wide page gets the same paper on its side, and Scancade remembers your choice. When you print
  it, load the same paper and choose "Actual size" or 100%.
  **Searchable PDF** (the text can be searched and copied in any PDF reader);
  **Hide personal info** (blacks out the kinds you tick, in the copy only: your saved scan isn't
  changed). Then **Share…** opens Android's share menu.
- **Computer icon** at the top: send it to your computer ([section 5](#5-send-scans-from-the-phone-to-the-computer)).
- **More** (⋮): **Rename** (or tap the title), **Document type**, **Filter all pages** (one filter for
  every page), **Add reminder** (pick a date and time), **Delete**.

### A page

- Swipe left and right between pages. Pinch or double-tap to zoom.
- **Rotate** turns the page a quarter turn.
- **Edit** opens the page as saved, at the filter step:
  - Change the **filter**, switch **Remove background** or **Flatten page** on or off.
  - **Corners** shows the yellow corners again, to trim the page. Then tap **Next**, or go back, to
    return to the filters. **What you trim off can't be brought back**, because Scancade keeps the
    saved page, not your original photo.
  - **Save** keeps the changes. Going back from the filters, or **Cancel** on the corners screen, leaves the
    page as it was. If you changed something, Scancade asks first: **Save**, **Discard** or **Keep editing**.
  - Flattening a page later straightens its lines but keeps its width and height. For the paper's
    exact shape (A4, letter, …), leave *Flatten page* on when you scan.
- **Text** shows the text on the page: **Copy**, **Share**, or **Read aloud** with the phone's voice.
- **Delete** removes the page.

### Reminders

When a scan shows an expiry or due date, Scancade offers a reminder (a month before an expiry, three
days before a due date). You can also add your own with **More › Add reminder**. Allow notifications
when asked; if they are off, the Reminders screen has a **Turn on** button. Reminders still go off
after the phone restarts. Delete one with its bin button.

### Settings

- **Auto capture:** see above.
- **Smart naming:** names new scans from what's on them. Switch it off for plain names.
- **Smart naming languages:** English, Filipino, Cebuano and Spanish. Choose the ones on your papers; words that
  were hard to read are corrected only to words in these languages. When you change them, the scans you haven't
  named yourself get their names again. With none chosen, names stay exactly as they were read.
- **Filter:** the filter new scans start with.
- **Computer:** the computer this phone remembers, and **Forget this computer**.
- **Updates:** whether there is a newer version, **Check now**, and the switch for looking once a day.

---

## 4. Install on your computer

1. Download [`Scancade-Windows-Setup.exe`][setup]. If your browser says the file isn't commonly
   downloaded, choose **Keep** (in Edge: **…** › **Keep**).
2. Open it. Windows may say **"Windows protected your PC"**, because the app isn't signed by a known
   publisher: click **More info**, then **Run anyway**.
3. The installer shows which folder Scancade goes in, then asks whether you want a desktop shortcut.
   Both are fine as they are: click **Next**, **Next**, then **Install**. It takes a few seconds and
   needs no administrator. Java isn't needed either: Scancade brings its own.
4. Click **Finish** with **Open Scancade** ticked. Later, open it from your desktop or the Start menu.
5. The first time, Windows Firewall asks whether to allow it on networks: tick **Private networks** and
   click **Allow**. Without that the phone can't reach the computer.

### Update, repair or uninstall

**Updating:** when there is a newer version, Scancade says so at the top of its window. Click **Update**: Scancade
downloads it, checks that it is the real one, closes, updates and opens again by itself. Your settings, history and
scans stay. If you are editing pages, it waits until you have saved them and click **Update now**. You can also look
yourself with **Settings › Updates › Check now**, or switch off **Check once a day** there.

If the internet drops, or Scancade is closed before the download is finished, nothing is installed and the version
you have keeps working. Click **Update** again.

**Coming from 0.8.0 or older:** those versions can't install the update themselves. **Update** opens your browser,
which downloads the installer. Save what you are working on, close Scancade, open the installer and choose **Update**.

When Scancade is already on the computer, the installer asks what you want to do:

| Choice | What it does |
|---|---|
| **Update** | Installs the newer version. Offered only when the installer is newer. |
| **Repair Scancade** | For when Scancade doesn't start, or the phone can't connect. Puts all program files and shortcuts back. It can also make Windows Firewall ask its question again (that needs an administrator) and start with fresh settings. The history and your scans stay. |
| **Uninstall Scancade** | Removes it, as below. Versions before 0.7.0 always keep the settings: update first to remove everything. |

**Uninstalling:** choose it in the installer, or go to *Settings › Apps › Installed apps*, then **…** next to
Scancade › **Uninstall**. Scancade asks how much to remove:

- **Uninstall, but keep my settings:** the settings, the remembered phone and the history are there again if you
  install Scancade later.
- **Remove everything:** also deletes the settings, the remembered phone, the history and Scancade's entry in
  Windows Firewall. Windows may ask for an administrator's permission for that last one.

Either way, the scans you received stay in their folder: they are your files. Delete them yourself if you don't
want them.

**Without installing:** download [`Scancade-Windows-Portable.zip`][portable], right-click it ›
**Extract All…**, and open **Scancade.exe** in the extracted **Scancade** folder (not from inside the
zip). Steps 2 and 5 above apply as well. This copy doesn't update itself: **Update** downloads the new zip with your
browser, and you replace the folder with the newer one. To remove it, delete the folder, and
`%USERPROFILE%\.scancade` for its settings and history.

---

## 5. Send scans from the phone to the computer

1. Put the phone and the computer on the **same Wi-Fi** (not a guest network). In Windows, that Wi-Fi
   should be **Private**: *Settings › Network & internet › Wi-Fi ›* your network *› Network profile type*.
2. Open Scancade on the computer. It shows a QR code.
3. On the phone, open a scan and tap the **computer icon** at the top. Choose the format, then tap
   **Scan QR code on computer** and point the camera at the code on the screen. (The first time, the
   phone may take a moment to fetch Google's QR reader.)
4. The files arrive in **Downloads\Scancade** on the computer and appear in the **History**. A scan sent as
   **several pictures** gets a folder of its own there, named after the scan. A single picture, a PDF or a text
   file goes straight into **Downloads\Scancade**.

The files go straight over your Wi-Fi, never through the internet, encrypted with a key that only
exists in that QR code.

**Skip the QR code next time:** in the desktop app's **Settings**, switch on **Remember this phone**.
After the next transfer the phone shows **Send to** *your computer's name* instead. **New code** (the
round arrow by the QR code) or **Forget phone** on the computer, or **Forget this computer** on the
phone, ends that.

---

## 6. Use the desktop app

- **History:** every file received, newest first, with **Open**, a folder button that shows it in
  File Explorer, and a red bin that moves it to the Recycle Bin (after asking). **Clear history**
  empties the list but keeps the files. Files you delete in File Explorer leave the list by themselves.
- **Save folder:** **Change…** at the bottom, or in Settings.
- **Leave it open:** minimised, it still receives scans and uses very little memory. Opening Scancade
  again brings back the window that is already open.
- **Edit pages:** the pencil on a received file, or **Import pictures** (JPG, PNG, WEBP, BMP, GIF and
  PDFs from the phone), or drop files on the window. Several pictures become one document. Each page
  has its corners (**Crop**), **Rotate**, **Remove**, the same ten filters, **Remove background** and
  **Flatten page**; **Use on every page** gives all pages one filter; the arrows move pages. **Save**
  makes a new PDF, JPGs or PNGs and never changes the file you opened. For a PDF you choose the same
  **paper sizes** as on the phone. Several pictures are saved together in a folder of their own.
- Reading the text on a page and turning pages upright by their text work only on the phone.

---

## 7. When something goes wrong

| What you see | What to do |
|---|---|
| "App not installed" on the phone | Another Scancade with a different key is installed: see [If Android says "App not installed"](#if-android-says-app-not-installed). |
| "Blocked by Play Protect" | Tap **More details › Install anyway**. |
| The phone can't reach the computer | Same Wi-Fi on both, not a guest network; the Wi-Fi is **Private** in Windows; Scancade is allowed in *Windows Security › Firewall & network protection › Allow an app through firewall*; switch off any VPN. |
| "That is not a Scancade desktop QR code" | Point the camera at the code in Scancade Desktop. If you did, one of the two apps is older: update both to the newest version. |
| "The computer did not accept the code" | The code changed. Scan the code on the screen again. |
| The page comes out blurry | Take the photo a little farther away, and tap the screen to focus before taking it. |
| The corners are wrong | Drag them before tapping **Next**, or later with **Edit › Corners**. |
| Some background still shows | Open the page, **Edit**, switch on **Remove background**. A table almost as white as the paper is hard to tell from it, so a darker one works best. |
| A finger or a missing heading on a page saved with an older version | Open the page, tap **Edit**, check that **Remove background** is on, then tap **Save**. The page is measured again. |
| A printed photo of a hand or an arm at the edge of the page disappears | It looks like a finger holding the page. Open the page, tap **Edit** and switch off **Remove background**. |
| Text isn't found, or search misses a word | Better light helps. Text reading works for Latin letters (English, Filipino, …). |
| A reminder didn't show | Allow Scancade's notifications in the phone's settings, and don't put Scancade to sleep in battery settings. |
| "There is no internet connection" | Only updates need the internet. Connect, then try again. Everything else keeps working. |
| "A secure connection to GitHub wasn't possible" | Some Wi-Fi, in a hotel for example, wants you to sign in first: open your browser and do that. Also check that the date and time are right. |
| "The newest version couldn't be found out" | GitHub can't be reached just now. Try again later, or look at the [Releases page][releases]. |
| "The update couldn't be confirmed as the real Scancade" | The download was damaged or changed, or a release is just being published. Nothing was installed. Try again later. |
| The computer went off while Scancade was being updated | If Scancade doesn't start any more, run `Scancade-Windows-Setup.exe` and choose **Update** or **Repair Scancade**. |
| Scancade doesn't start any more on the computer | Run `Scancade-Windows-Setup.exe` and choose **Repair Scancade**. |
| "Windows protected your PC" | **More info › Run anyway**. |
| The browser won't keep `Scancade-Windows-Setup.exe` | Choose **Keep** (Edge: **…** › **Keep**, then **Keep anyway**). |
| The firewall question never came, or you clicked Cancel | Run `Scancade-Windows-Setup.exe` again, choose **Repair Scancade** and tick **My phone can't connect**. The next time Scancade starts, Windows asks again: tick **Private networks** and click **Allow**. Or by hand: *Windows Security › Firewall & network protection › Allow an app through firewall › Change settings*, then tick **Private** for Scancade (or **Allow another app…** and pick Scancade from the Start menu folder). |

---

## 8. Privacy

- No account, no ads, no cloud. Scanning, text reading, naming and finding personal info all happen on
  the phone.
- Your scans leave the phone only when you share them, or send them to your own computer over Wi-Fi,
  encrypted.
- The update check reads one small public file on GitHub with the number of the newest version, once a day at most.
  It sends nothing about you or your scans, and you can switch it off in the Settings of each app. The new version
  itself is downloaded only when you choose **Update**.
- Google's scanning parts (text recognition, the optional auto capture and the QR reader) may send
  Google usage and performance statistics.
- **Hide personal info** blacks out card numbers, ID and account numbers, emails and phone numbers in
  the copy you share. It works on the words it can read, so glance at the copy for important documents.

---

*For building the apps yourself, see the [Android app's README](ScancadeAndroid/README.md) and the
[desktop app's README](ScancadeDesktop/README.md).*
