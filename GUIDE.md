# Scancade guide: install and use

Scancade has two parts:

- **Scancade for Android** scans paper with the phone's camera and turns it into clean PDFs, pictures
  and searchable text.
- **Scancade Desktop for Windows** receives scans from the phone over your Wi-Fi, encrypted, and can
  edit pages on the computer.

Neither needs an account, and both work without the internet, which they only use to look for updates. Your
scans stay on your devices, unless you share them or save a copy to your own Google Drive.

## Quick start

1. **Phone:** on the phone, download [`Scancade-Android-0.81.0.apk`][apk], open it, allow installing when
   Android asks, and tap **Install**.
2. **Computer:** download [`Scancade-Windows-Setup-0.71.0.exe`][setup] and open it. If Windows warns, click
   **More info › Run anyway**. Click **Next**, **Next**, **Install** and **Finish**: Scancade opens, and
   when Windows asks, allow it on **Private networks**.
3. **Send a scan:** put both on the same Wi-Fi. On the phone, scan a page, open it, tap the computer
   icon, then **Scan QR code on computer**, and point the camera at the code on the computer's screen.
   The scan arrives in **Downloads\Scancade**.

The rest of this guide explains each step and every screen.

[apk]: https://github.com/Peripazine/Scancade/releases/download/v0.81.0/Scancade-Android-0.81.0.apk
[setup]: https://github.com/Peripazine/Scancade/releases/download/v0.81.0/Scancade-Windows-Setup-0.71.0.exe
[portable]: https://github.com/Peripazine/Scancade/releases/download/v0.81.0/Scancade-Windows-Portable-0.71.0.zip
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
| Android phones and tablets, Android 8.0 or newer | [`Scancade-Android-0.81.0.apk`][apk] |
| Windows 10 or 11, 64-bit | [`Scancade-Windows-Setup-0.71.0.exe`][setup] (installer, recommended) |
| Windows, without installing | [`Scancade-Windows-Portable-0.71.0.zip`][portable] |

Do you have Scancade already? Then you don't need to download anything: open it and tap **Update**.

The number in a file's name is its version. What changed in each version is on the [Releases page][releases]. You can
ignore the file there that says **Not needed**: Scancade reads it by itself when you tap **Update**.

**0.81 is a major update** (0.71 on the computer). Is your version older than 0.41 (0.31 on the computer)? Then install the
new file over it: its **Update** button can't get the new version. Don't uninstall the old one first. Your scans and
settings stay.

---

## 2. Install on your phone

1. On the phone, download [`Scancade-Android-0.81.0.apk`][apk] in your browser. (Or copy it to the phone
   with a USB cable.) If the browser says the file may be harmful, tap **Download anyway**.
2. Open the downloaded file: tap the download notification, or find it in *My Files › Downloads*.
3. Android asks whether this app (your browser or *My Files*) may install apps. Tap **Settings**,
   switch on **Allow from this source**, go back, and tap **Install**.
4. Google Play Protect may say the app is from an unknown developer, because it doesn't come from
   the Play Store. Tap **More details › Install anyway**. (The words differ a little between phones.)
5. Open **Scancade**.

Scancade asks to use the camera the first time you scan: allow it, so that you can take pictures. Scancade
uses the camera only while you scan or take a photo with it. It asks to show notifications the first time
you add a reminder.

### Updating

When there is a newer version, the home screen says so. Tap **Update**: Scancade downloads it and checks that it is
the real one. Then Android asks you to confirm: tap **Update** (or **Install**). Your scans stay. **Later** puts the
message away for three days.

**What's new** tells you what the newer version brings before you decide. After an update, Scancade shows it once more
by itself. To read it again, open **Settings › Updates** and tap **What's new**.

The first time, Android also asks whether Scancade may install apps. Tap **Settings**, switch on **Allow from this
source** and go back. Scancade uses this only for its own updates.

If the internet drops, or Scancade is closed before the download is finished, nothing is installed and the version
you have keeps working. Tap **Update** again: the download starts from the beginning.

**Coming from a version older than 0.41.0:** its **Update** button can't get the new version. Download the Android file
once more from the [Releases page][releases], open it and tap **Update**. Your scans stay. Don't uninstall the old app
first, because that deletes its scans. From then on, **Update** works by itself.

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

1. On the home screen, tap the big yellow **Scan** button. The camera opens. Point it at the page: a yellow
   frame shows the page as Scancade sees it. Hold still and tap the yellow camera button.
   - Scancade makes the page sharp before it takes the photo, so hold still until the next screen opens.
   - **Focus by touch:** tap a place in the picture. The mark turns green when it is sharp, and the photo is focused
     there too. Tap the green mark again to go back to automatic focus. A red mark usually means that you are too close.
   - **Photo quality:** the button at the top right, such as **4K · 12 MP**, lets you choose smaller or larger photos.
     You only see sizes that your phone's camera offers to apps like Scancade, so the list differs from phone to phone.
   - **Light** switches on the phone's light.
   - **Corners** switches the yellow frame off and on. You can take the photo without it, too.
   - **Sideways:** hold the phone as it suits the page, also when it is locked to portrait. The icons and words turn with it,
     and the photo is saved the right way up. When the phone lies flat above a table it can't tell how you hold it: tap
     **Turn** until the icons stand upright for you. It is the same in all of Scancade's cameras.
2. **Crop.** Scancade looks at the photo once more and puts a yellow frame around the page (around cards with round
   corners too). What is outside the frame is cut off. Change it if you like, then tap **Next**.
   - **Drag a corner** (the squares) to move just that corner.
   - **Drag a side** (the bars) to move the whole side: the upper and the lower one go up and down, the others to the left
     and right. The other sides stay where they are, also when the page was photographed at an angle.
   - **Zoom:** while you hold a corner or a side, a small window shows that spot **three times larger**, so that you can set
     it exactly. The button switches this off and on.
   - **Left** and **Right** turn the photo a quarter turn. If you don't, Scancade turns the page upright by its text.
   - **Auto crop** puts the frame back to where Scancade found the page. **All** takes the whole photo.
   - **Retake** takes a new photo.
3. **Filter.** You see the page as it will be saved:
   - Pick a filter: **Original, Magic color, No shadows, Lighten, Sharpen, Grayscale, B&W, Warm paper,
     Invert, Pixel art**. Magic color makes paper white and text dark, and keeps the real colours of
     IDs and cards. Swipe the row to see them all.
   - **Flatten page** shows up when the paper is curved, and straightens it.
   - **Remove background** hides what shows around the page (the table, a curled corner) and the
     fingers that hold it. Headings and boxes printed up to the edge of the page stay.
   - The round arrow at the top right turns the page a quarter turn.
   - **Sign** puts your signature or a stamp on the page before it is saved, see [Sign and stamp](#sign-and-stamp). It stays in
     its place on the paper when you go back to **Crop** or turn the page.
   - A yellow note **"A bit blurry"** means the photo is out of focus. The filters sharpen it a little,
     but a new photo from a bit farther away is better.
4. Tap **Add page** to take the next page of the same document, or **Save** when you're done.

**Tips for good scans:** use even light and avoid your own shadow; hold the phone flat above the
paper; keep the whole page in the picture; don't go too close, or the camera can't focus.

### Scan photos you already have

Tap **Import** on the home screen and pick one or more photos. Each one goes through the same **Crop**
and **Filter** steps.

- **Skip** keeps the whole photo as it is, without cutting anything off, and goes on to the filters.
- With several photos, the bin at the top right leaves one of them out.

### Scan a large sheet

A poster, plan or drawing is often too big for one sharp photo. Take several photos of its parts, and Scancade joins them
into one page.

1. On the home screen, tap **Large sheet**. (To add one to a scan you have, open it and tap
   **Add pages › Large sheet**.)
2. Lay the sheet flat and tap **Take photo**, or **Gallery** for photos you have already. Start with a corner of the sheet and
   go over it row by row. **Each photo has to show about a third of the one before.**
3. After every photo you see the sheet as far as it is known, and what to do next. Tap a small picture to see which part it
   shows; **Remove** takes it out, so that you can take it again.
4. When the whole sheet is there, tap **Join**. Then set the frame and the filter as for any page, and save.

**Guided sweep: the other way.** Here you only move the phone, and Scancade takes the photos by itself.

1. In Large sheet, tap **Guided sweep** and hold the phone flat above a corner of the sheet. Tap the round button for the first
   photo.
2. Move slowly along the first row. What has been photographed is **coloured**, and the small map shows how far you are. When
   it says **Hold still for a moment**, do so until you hear the camera.
3. At the end of a row go down by about half a picture, and come back along the next one.
4. The frame turns red when something is wrong: you are too fast, too far from the last photo, or it doesn't know the place.
   The line below says what to do. The arrow at the top deletes the last photo, and the red button pauses.
5. Tap **Done**, look at the sheet, and tap **Join**.

A sweep takes more photos for the same sheet, because they overlap by about half. You can mix both ways: photos you take one
by one and photos of a sweep become one sheet.

You can use up to 20 photos. Keep the phone at about the same height, in even light and without your shadow. Photos of a bare
wall or an empty part of the sheet can't be placed, because there is nothing on them to compare. The joined page has up to
27 megapixels, so on a very large sheet the smallest print may not stay readable.

### Scan a book

Take one photo of each pair of pages, and Scancade saves the left and the right page separately, flat and upright. It can also
take the photos by itself while you turn the pages.

1. On the home screen, tap **Book**, then **Start camera**. (To add a book to a scan you have, open
   the scan and tap **Add pages › Book**.)
2. Hold the phone above the open book, sideways, and fit the book into the **frame**. The frame turns yellow when Scancade sees
   the book, the dashed line belongs on the fold, and the numbers show which page comes first. Even light helps, and so does a
   table in another colour than the paper.
3. Tap the round button, turn the page, and tap it again. The arrow at the top deletes the last photo.
   - **Guide on / off** shows or hides the frame.
   - **Pages 1 | 2** changes the order: **2 | 1** is for books that are read from right to left, and with **One page** each
     photo stays one page.
   - **Auto on / off** takes the photos by itself. It is off at first, see below.
4. Tap **Done** to look at the pages. The left and the right page are two pages of the scan, cut apart at the fold, turned
   upright and flattened. Tap a page to crop it differently or to change its filter. If a photo was cut in the wrong way, switch
   **Two pages** off or on below it, or take it again with the camera button.
5. **Go on** takes more photos, **Gallery** adds photos of a book you have already, and **Save** makes the scan.

**Hands-free, with Auto.** Put the phone above the book on a stand, or on a pile of books at the edge of the table, and switch
**Auto on**. The edge of the picture glows. Now just turn the pages: once new ones lie still, Scancade takes a photo, with the
sound of a camera unless the phone is muted. Take your hands away before that, or hold the pages down at the very edge. The
red button stops it.

Auto takes each pair of pages once. A shaking phone, a hand above the book or a page that is only being lifted doesn't set it
off. You can hold the phone in your hand, but on a stand the photos get sharper.

A book can have up to 100 photos (200 pages) in one scan. Pages that shine, or stand up steeply beside the fold, come out less
flat: press the book open a little more. Please scan only books that you may copy.

### Remove something that lies on the page

A pen, a coin, a paper clip or a finger is on the page in your photo? At the filter step, tap **Objects**. When Scancade sees
something that looks like one, it says so there.

1. What it found is marked in **red**. Tap it to unmark it, tap something else to mark it, or paint over it with your finger.
   **Mark** and **Unmark** choose what painting does, two fingers zoom, and the arrow at the top takes back the last step.
   - Drag along the **bars** to set how wide you paint: thin for a paper clip, wide for a hand.
   - **Unmark all** takes away all the red at once.
   - It doesn't matter if you paint over letters beside the object. What can still be seen of them is kept.
2. Tap **Remove**. The object is gone. Scancade works out from the rest of the page how it goes on there: the lines of a form or
   a table, coloured rows and boxes, and pictures are continued as well as it can tell.
3. **Words that were cut off** are completed if enough letters are left and only one word fits, in English, Filipino, Cebuano
   or Spanish. They are listed below the page. **Check them:** now and then one is wrong. Tap it, and the word stays as it was.
4. **Was more hidden?** Nobody can know what a photo doesn't show, so whole words and lines that were covered stay empty.
   To get the real text back, tap **Second photo**, move the object to another place and photograph the same page
   again. Scancade takes only the hidden part from it.
5. Tap **Done**.

It works on saved pages too, with **Edit**. Small, thin or paper-coloured things such as paper clips are often not found by
themselves: paint over them. Check pages that matter before you use them.

### Live view (optional)

The camera with the yellow frame is Scancade's own. If you prefer your phone's camera app, for its zoom or
other settings, switch off **Live view** in **Settings** (the gear). Scancade then finds the page after you
have taken the photo.

### Auto capture (optional)

In **Settings** (the gear), **Auto capture** uses Google's scanner instead, which finds the page and
takes the picture by itself. It needs Google Play services and is off unless you switch it on.

### Your scans (home screen)

The picture at the top follows the clock: sunrise from 5 in the morning, a blue sky from 10, sunset from 5 in the afternoon and
a starry night from 7. The robot below that sky is Cade. Tap him, and see what he does.

- Your scans are listed with the one you changed last at the top. The chips above them (Receipt,
  Invoice, ID / Card, …) show one type only.
- **Sort** (the arrow with lines, beside "Your scans") lists them by **name**, by **date** (newest or oldest first), in **your
  own order**, or with the one you **changed last** first, as at the beginning. It counts for every type, and Scancade remembers it.
- **Your own order:** hold a scan and drag it to where you want it. The others make room, and at the top or bottom edge the
  list scrolls along. This turns on *Your own order*; **Undo** in the message puts everything back. While you look at one
  type, only the scans of that type change places. New scans come first until you move them, and your order is kept while
  you sort in another way.
- **The button beside "Your scans"** switches between large pictures and a **list**, where more scans fit on the
  screen. Scancade remembers what you chose.
- **Unrecognized**, the last chip, keeps all scans together whose type Scancade couldn't tell. To sort them, hold
  one, tap others like it, then tap **Set type** and choose. They then move to that type.
- Scancade reads the text and names each scan, for example *Receipt · Golden Bakery · 18 Dec 2026*. Words
  that were hard to read, such as bad handwriting, are corrected to the closest real word. If the name still
  isn't right, **Rename** the scan: Scancade learns the words you type and never changes that name again.
- A scan nobody could read a title from is named by its date, such as *Scan 18 Dec 2026, 14:05*.
- **Search** (the magnifier) looks in the names and in the text inside every page.
- **Hold a scan** and let go to select it, then tap others to select them too. **Select all** takes every scan that the list shows
  at that moment. At the bottom you can:
  - **Set type**, to sort all of them at once.
  - **Delete** all of them, after a question. It can't be undone.
  - **Rename** one, or see its **Properties**: pages, size on the phone, when it was scanned and changed, and for bills
    and receipts the date, total and shop.

  The **X** at the top, or going back, ends it without changing anything.
- **Expenses** appears when you tap the **Receipt** or **Invoice** chip. **Make a report** turns your receipts and invoices into one
  [expense report](#expense-reports) as Excel or PDF.
- **Reminders** (the bell) lists your upcoming reminders.

### A document

Tap a scan to open it.

- **Pages:** tap a page to open it. Hold a page to move it earlier or later, or to delete it (after asking).
- **What Scancade found:** the type, the shop, dates such as "valid until" or "due" with a one-tap
  reminder, and personal info it noticed (card or ID numbers, emails, phone numbers). Tap the type to
  change it, and a date to [correct it](#correct-a-date).
- **Download:** [save it on your phone](#save-a-scan-on-your-phone).
- **Add pages:** **Use camera** or **Import photos**.
- **Share** first shows **how the file will look**: its pages with the layout and paper you choose, and with personal
  info covered if you hide it. Tap a page to see it large. Then choose **PDF**, **Images (JPG)**, **Images (PNG)**
  or **Text (TXT)**; **Full quality** or
  **Smaller file** (for email limits). PNG keeps every detail of the saved page, but the files are several
  times larger than JPG. For a PDF, choose the **Layout**: **Full pages**, **With margins**, **Two per page**, or
  **Custom** to [place every page yourself](#place-the-pages-yourself). ([IDs](#an-id-front-and-back) have layouts of
  their own.) Then choose the **Paper size**: **A4**, **Letter** (short bond), **Long bond**
  (8.5 × 13 inches), **Legal**, **A5**, or **Fit to scan** (no white around the page, for reading on a
  screen). For any other paper, use [**Custom size**](#a-paper-size-of-your-own). A wide page gets the same paper on its side, and Scancade remembers your choice. When you print
  it, load the same paper and choose "Actual size" or 100%.
  **Searchable PDF** (the text can be searched and copied in any PDF reader);
  **Hide personal info** (blacks out the kinds you tick, in the copy only: your saved scan isn't
  changed). Then choose where it goes: **Download** [saves it on your phone](#save-a-scan-on-your-phone), **Google Drive**
  [saves a copy to your Drive](#save-a-scan-to-google-drive), and **Share…** opens Android's share menu.
  Swiping up and down only scrolls. To close the window, tap the **X**, go back, or tap beside it.
- **Computer icon** at the top: send it to your computer ([section 5](#5-send-scans-from-the-phone-to-the-computer)).
- **More** (⋮): **Download**, **Rename** (or tap the title), **Document type**, **Filter all pages** (one filter for
  every page), **Add reminder** (pick a date and time), **Delete**.

### A page

- Swipe left and right between pages. Pinch or double-tap to zoom.
- **Rotate** turns the page a quarter turn.
- **Edit** opens the page as saved, at the filter step:
  - Change the **filter**, switch **Remove background** or **Flatten page** on or off.
  - **Crop** shows the yellow frame again, to trim or turn the page. Then tap **Next**, or go back, to
    return to the filters. **What you trim off can't be brought back**, because Scancade keeps the
    saved page, not your original photo.
  - **Save** keeps the changes. Going back from the filters, or **Cancel** on the Crop screen, leaves the
    page as it was. If you changed something, Scancade asks first: **Save**, **Discard** or **Keep editing**.
  - Flattening a page later straightens its lines but keeps its width and height. For the paper's
    exact shape (A4, letter, …), leave *Flatten page* on when you scan.
- **Sign** puts [signatures and stamps](#sign-and-stamp) on it.
- **Text** shows the text on the page: **Copy**, **Share**, or **Read aloud** with the phone's voice.
- **Delete** removes the page.

### ID photos

Turn one photo into a sheet of ID photos that prints in the right size. On the home screen, tap
**ID photos**.

1. **Take or choose a photo.** Stand in front of a plain, light wall and face a window.
   - **Take photo** opens the front camera with an outline. Hold the phone at eye level, fit your head and shoulders
     into the outline and look into the camera, not at the screen. The picture is mirrored while you look at it, but
     the photo isn't: it shows you as others see you.
   - **Flip** switches to the camera on the back, with the same outline, if someone else takes the photo. That looks
     even better, from about two steps away. Scancade remembers which camera you used last.
   - **Guide on**, at the top right, switches the outline off and on again. Scancade remembers that too.
   - **Choose photo** uses a photo you already have, for example one from your phone's own camera app.
2. **Frame the head.** Scancade looks for the face and puts it in the frame. Drag and pinch until the head fits the
   dashed oval. Passport and wallet photos are narrower: they show what is between the dashed lines. The round arrow
   turns the photo.
3. **Choose what to print.** The preview at the top shows it at once. If the photos need more than one sheet, you see
   them all: swipe, or tap the arrows.
   - **How many:** use − and + for each size, or **Clear** to set them all back to zero. **Fill up** uses the rest of the
     sheet for the size you changed last. Scancade adds more sheets when one isn't enough.
   - **Paper:** **4R** or **5R** photo paper, **A4**, **Letter** (short bond) or **Long bond**.
   - **Print to the edge** fits more photos, but only works with printers that can print without a white border. On
     4R paper it makes a big difference: six 2×2 photos instead of two.
   - **File:** **PDF** is best for printers and print shops, **JPG** for photo shops.
4. Tap **Download** to save the sheet [on your phone](#save-a-scan-on-your-phone), **Share** to send it to another app, or
   **Computer** to print it from your computer.

| Size | In centimetres |
|---|---|
| 1×1 inch | 2.5 × 2.5 |
| 1.5×1.5 inch | 3.8 × 3.8 |
| 2×2 inch | 5.1 × 5.1 |
| Passport | 3.5 × 4.5 |
| Wallet | 6.4 × 8.9 |

**When you print:** load the paper you chose and pick "Actual size" or 100% in the print window. With "Fit to page"
the photos can come out too small. Then cut along the thin grey lines.

Scancade doesn't change the background or the face. Some offices ask for a certain background color, size or head
height, so check their rules first. The photo isn't added to your scans, and Scancade deletes its copy when you go back.

### An ID, front and back

Scan both sides of an ID and get a PDF in its real size. On the home screen, tap **ID card**.

1. Take a photo of the **front**, check the frame and the filter as usual, and tap **Scan the back**.
2. Turn the ID over and take a photo of the **back**. (If only one side matters, tap **Front only** instead.)
3. Tap **Save**. Both sides are one scan, of the type **ID / Card**.
4. Open it and tap **Share** or the **computer icon**. Both sides are already in the middle of the page, in their real
   size: upright cards beside each other, others one above the other. You can choose another **Layout**:
   - **Side by side** or **Top and bottom:** both sides on one page.
   - **Back to back:** two pages that line up, for printing on both sides of the paper.
   - **Custom:** you [place both sides yourself](#place-the-pages-yourself). The next ID starts the same way.
   - **Full pages:** each side fills a page of its own.
   - **Size of the ID:** **ID card** (8.6 × 5.4 cm: national IDs, licenses, bank and school cards), **Large ID** or
     **Passport page**.

**When you print:** choose "Actual size" or 100% in the print window, or the ID comes out too small. For back to back,
switch on printing on both sides; either way of turning the paper lines up.

An ID you scanned earlier works too. If Scancade doesn't offer the ID layouts for it, set **More › Document type** to
**ID / Card** first; other documents don't show them. Give copies of an ID only to people and offices you trust.

### Place the pages yourself

Choose **Custom** under **Layout** when you share or save a PDF. You see the sheet of paper with your scans on it:

- **Move:** drag a scan. A red line shows when it is in the middle or in line with another one, and it stays there.
- **Resize:** drag a yellow corner, or use two fingers. On the computer, turn the mouse wheel. The size is shown in cm,
  and an ID says **real size** when it is right.
- **Turn** turns the chosen scan, **Turn paper** the sheet.
- **Center** puts everything in the middle, **Real size** makes an ID as large as the card, and **Same size** makes all
  scans as large as the chosen one.
- **To a new page** and **To page 1** move a scan to another sheet.
- **Paper** changes the size of the sheet: A4, Letter, long bond, Legal, A5, or a
  [size of your own](#a-paper-size-of-your-own). Your scans keep their size.
- **Undo** takes back one step at a time, **Start over** all of them.

On the computer, the arrow keys move the chosen scan by 1 mm (with **Shift** by 5 mm), **+** and **−** resize it, and
**Ctrl+Z** is Undo. Tap **Done** when it looks right, and **Move and resize** to change it again. Most printers can't
print outside the dashed line. On a small screen, a yellow arrow shows that there are more buttons: swipe up to see them.

### Expense reports

One report of your receipts and invoices: the total, charts by month and by shop, and a list of everything. It works on
the phone and on the computer.

1. **On the phone:** tap the **Receipt** or **Invoice** chip on the home screen, then **Make a report**. All your
   receipts and invoices are in it. **On the computer:** click **Expenses** below the QR code, then **Add receipts**, or drop files on the window. One
   file is one receipt.
2. **Check what was read.** Small or faded print is easily misread, so look at every total. Tap a receipt to correct the
   shop, total, currency, date or type; the scan is beside it. What you corrected is never changed again by itself.
   On the phone, the scan's own screen has a button for it too: **Correct total or currency**.
3. Untick what doesn't belong in the report. A red **No total** means that no amount was found: type it, or that receipt is
   listed but not counted.
4. Type a **Title** if you like, and choose the file:
   - **Excel** to go on working with. The list is on its own sheet, **Expenses**. When you change or add something
     there, the totals and charts on the first sheet follow.
   - **PDF** to print or hand in.
5. **On the phone**, tap **Download**, **Share** or **Computer**. **On the computer**, click **Save**.

Amounts in different currencies are never added together: each currency gets its own page in the report. If there is one
too many, a currency was misread: tap that receipt, then the button under **Currency**. On the computer, your list of receipts stays until you **Clear** it or close Scancade.

### Save a scan on your phone

Scans are kept inside Scancade, so your phone's file and gallery apps don't show them. **Download** saves a copy where
those apps find it. The button is on the screen of every scan and ID, below ID photos, and with **Expenses**.

1. Open the scan and tap **Download**.
2. Choose the file type and the other options. **Hide personal info** works here too.
3. Tap **Download** again. A message says when the file is saved, and under which name.

You find it in **Downloads › Scancade**, with an app such as *My Files* or *Files*. A scan saved as several pictures gets
a folder of its own there. Saving a scan again doesn't replace anything: the new file or folder gets a number, such as
*(1)*. If saving fails or is stopped, nothing half-finished is left there.

These copies are ordinary files. Other apps that may read your files can open them, and they stay when you change or
delete the scan, or uninstall Scancade. Android 8 and 9 ask you once to allow this.

### Save a scan to Google Drive

This is optional, and Scancade itself needs no account for it. The Google Drive app must be on your phone, as it is on most
Android phones, and you must be signed in there.

1. Open the scan and tap **Share**.
2. Choose the file type and the other options, as for sharing. **Hide personal info** works here too.
3. Tap **Google Drive**. The upload window of the Google Drive app opens.
4. Check the name, the account and the folder, and save it.

The Google Drive app uploads the file and shows when it's done. If you are offline, it is up to that app when it uploads.
Every time you save a scan, Drive gets a new copy: changing or deleting the scan in Scancade later doesn't change what is
in your Drive.

### A paper size of your own

When you share, send or save a PDF, choose **Custom size** after the paper sizes. In the **Custom** layout it is the last
choice under **Paper**.

1. Choose **cm** or **inches**. If you change it later, the numbers are converted.
2. Type the **width** and the **height**, from 2.5 to 120 cm (1 to 47 inches).
3. Tap **Use it**.

Scancade remembers the last size you typed and offers it beside the others. If an ID is larger than the paper, it is
made smaller to fit, and Scancade tells you. To print, load paper of this size, choose the same size in the
print window, and print at "Actual size" or 100%. [ID photos](#id-photos) have their own papers.

### Correct a date

A bill can have many dates. Scancade lists the ones that matter first: when it is **due**, when something **expires** or is
**disconnected**, and when it was **issued**. **Show more dates** shows the others, such as the billing period.

- **Tap a date** to change the day or what it is; the scan is beside it. **Remove this date** takes it off the list.
- **Hard to read. Is this date right?** means that a figure was missing and Scancade worked it out from the other dates.
  Tap it, compare it with the scan, and tap **Save**.
- **Add a date** if one is missing.

What you corrected stays that way. The name of the scan and a reminder you set for that date change along.

### Sign and stamp

1. **While you scan:** tap **Sign** at the filter step, right after Crop. **On a scan you have:** open it and tap **Sign**, above
   its pages or below a page.
2. The first time, tap **Signature** and sign with your finger, or use **a photo of your signature** on white paper, which
   looks best: Scancade takes away the paper and keeps only the ink. It is saved, so that **one tap puts it on a page the next
   time**.
3. Drag it into place. The yellow corner resizes and turns it; two fingers do that too. The bin takes it off again.
4. **Stamp** makes a stamp of words, such as PAID, RECEIVED or your own, in red, blue, green or black, with or without a frame
   and the date of the day you use it. A real stamp can be taken from a photo.
5. In a scan with more pages, the arrows go to the other ones. Tap **Done** or **Save** at the top right when you are done.

You can move or take off a signature later, in the same way: the page under it is kept. In files you share, it is part of the
picture.

**Signatures and stamps** on the home screen lists everything you saved: rename it, delete it, or add more, so that it is ready
when you need it. You also find it as **Manage signatures** at the end of the row and in the **Settings**.

To use a signature or stamp in another app, tap the **Download** arrow beside it and choose:

- **PNG, see-through:** only the ink, without a background. Best for putting it on other documents.
- **JPG, on white:** for apps that don't take a PNG.

The file goes to **Downloads › Scancade**. Whoever gets it can use your signature too, so share it with care.

Your signatures stay on this phone in Scancade's own storage, where other apps can't read them. Only pages you signed and files
you download contain them. Uninstalling Scancade deletes them, but not what you downloaded.

A signature here is **a picture of your signature**. It isn't a digital certificate, which some offices and banks ask for.
Sign only for yourself, or for somebody who asked you to.

### Reminders

When a scan shows an expiry, due or disconnection date, Scancade offers a reminder (a month before an expiry, three
days before the others). You can also add your own with **More › Add reminder**. Allow notifications
when asked; if they are off, the Reminders screen has a **Turn on** button. Reminders still go off
after the phone restarts. Delete one with its bin button.

### Settings

- **Auto capture** and **Live view:** see above.
- **Smart naming:** names new scans from what's on them. Switch it off for plain names.
- **Smart naming languages:** English, Filipino, Cebuano and Spanish. At first only English is chosen. Choose the ones on your
  papers; words that were hard to read are corrected only to words in these languages. When you change them, the scans you haven't
  named yourself get their names again. With none chosen, names stay exactly as they were read.
- **Filter:** the filter new scans start with.
- **Signatures and stamps:** **Manage signatures** adds, renames and deletes them, see [Sign and stamp](#sign-and-stamp).
- **Computer:** the computer this phone remembers, and **Forget this computer**.
- **Updates:** whether there is a newer version, **What's new**, **Check now**, and the switch for looking once a day.
- **Licenses:** **Show the licenses** lists Scancade and everything it is made with. Tap a name to read who made it and
  its full license. This works without internet too.
- **Support Scancade:** **Support on Ko-fi** opens our Ko-fi page in your browser, if you would like to give something.

---

## 4. Install on your computer

1. Download [`Scancade-Windows-Setup-0.71.0.exe`][setup]. If your browser says the file isn't commonly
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

**What's new** tells you what the newer version brings. After an update, Scancade shows it once by itself, and it stays
under **Settings › Updates**.

If the internet drops, or Scancade is closed before the download is finished, nothing is installed and the version
you have keeps working. Click **Update** again.

**Coming from a version older than 0.31.0:** its **Update** button can't get the new version. Download the Windows
installer once more from the [Releases page][releases]. Save what you are working on, close Scancade, open the installer
and choose **Update**. From then on, **Update** works by itself.

When Scancade is already on the computer, the installer asks what you want to do:

| Choice | What it does |
|---|---|
| **Update** | Installs the newer version. Offered only when the installer is newer. |
| **Repair Scancade** | For when Scancade doesn't start, or the phone can't connect. Puts all program files and shortcuts back. It can also make Windows Firewall ask its question again (that needs an administrator) and start with fresh settings. The history and your scans stay. |
| **Uninstall Scancade** | Removes it, as below. Versions before 0.7.0 always keep the settings: update first to remove everything. |

**Uninstalling:** choose it in the installer, or go to *Settings › Apps › Installed apps*, then **…** next to
Scancade › **Uninstall**. Scancade asks how much to remove:

- **Uninstall, but keep my settings:** the settings, your saved signatures, the remembered phone and the history are there
  again if you install Scancade later.
- **Remove everything:** also deletes the settings, your saved signatures, the remembered phone, the history and Scancade's
  entry in Windows Firewall. Windows may ask for an administrator's permission for that last one.

Either way, the scans you received stay in their folder: they are your files. Delete them yourself if you don't
want them.

**Without installing:** download [`Scancade-Windows-Portable-0.71.0.zip`][portable], right-click it ›
**Extract All…**, and open **Scancade.exe** in the extracted **Scancade** folder (not from inside the
zip). Steps 2 and 5 above apply as well. This copy doesn't update itself: **Update** opens the download page in your
browser, where you take the new Portable zip under **Assets** and replace the folder with the newer one. To remove it, delete the folder, and
`%USERPROFILE%\.scancade` for its settings, history and saved signatures.

---

## 5. Send scans from the phone to the computer

1. Put the phone and the computer on the **same Wi-Fi** (not a guest network). In Windows, that Wi-Fi
   should be **Private**: *Settings › Network & internet › Wi-Fi ›* your network *› Network profile type*.
2. Open Scancade on the computer and click the **eye** beside **Scan to send**. It shows the QR code; another click hides
   it again.
3. On the phone, open a scan and tap the **computer icon** at the top. You see how the file will look. Choose the
   format, then tap
   **Scan QR code on computer** and point the camera at the code on the screen. (The first time, the
   phone may take a moment to fetch Google's QR reader.)
4. The files arrive in **Downloads\Scancade** on the computer and appear in the **History**. A scan sent as
   **several pictures** gets a folder of its own there, named after the scan. A single picture, a PDF or a text
   file goes straight into **Downloads\Scancade**.

The files go straight over your Wi-Fi, never through the internet, encrypted with a key that only
exists in that QR code.

**Skip the QR code next time:** in the desktop app's **Settings**, switch on **Remember this phone**.
After the next transfer the phone shows **Send to** *your computer's name* instead. **New code** (the
round arrow beside the eye) or **Forget phone** on the computer, or **Forget this computer** on the
phone, ends that.

---

## 6. Use the desktop app

- **History:** every file received, with **Open**, a folder button that shows it in
  File Explorer, an **i** button for its properties (type, size, pages and paper or pixels, when it arrived, which phone
  sent it, and its folder), a **×** that clears it from the list but keeps the file, and a red bin that moves it to the
  Recycle Bin (after asking). Files that were sent together are one entry: **Show files** lists each of them with its own
  buttons, the **×** clears the whole entry, and the red bin deletes them all. **Clear history** empties the whole list but
  keeps the files. Files you delete in File Explorer leave the list by themselves.
- **Sort the History:** the button with the arrow and lines lists it with the **newest** (as at the beginning) or **oldest** first,
  by **name**, or in **your own order**. For your own order, drag an entry up or down with the mouse. To go back, choose
  **Newest first** again. Files that were sent together move together. Scancade remembers your choice and your order.
- **One type only:** the buttons above the files (**Receipt**, **Invoice**, **ID / Card**, …) list the documents of one type, and
  **All** lists every file again. In a low window they are in a menu, beside the sort button. The phone says what each scan is.
  For files from older versions, Scancade reads the first pages on your computer, once and in the background; what it can't
  tell is under **Unrecognized**. **To change a type**, click the picture on the left of the file and choose. While you look at one
  type, dragging and **Clear these** are only for the files that are shown.
- **Save folder:** **Change…** at the bottom, or in Settings.
- **Leave it open:** minimised, it still receives scans and uses very little memory. Opening Scancade
  again brings back the window that is already open.
- **Edit pages:** the pencil on a received file, or **Import** below the QR code (JPG, PNG, WEBP, BMP, GIF and
  PDFs from the phone), or drop files anywhere on the window. While the code is hidden, there is also a place for them below
  the buttons, which opens your folders when you click it. Several pictures become one document. Each page
  has **Crop**, **Rotate**, **Remove**, the same ten filters, **Remove background** and
  **Flatten page**; **Use on every page** gives all pages one filter; the arrows move pages. **Save**
  makes a new PDF, JPGs or PNGs and never changes the file you opened. A **preview** beside the choices shows every page as
  it will be in the file; click it to see it large. For a PDF you choose the same
  **layouts** and **paper sizes** as on the phone, also a [size of your own](#a-paper-size-of-your-own); switch on **This is an ID** for the layouts for IDs. Several pictures are saved together in a folder of their own.
- **Choosing pictures:** your usual folders and drives are on the left, and every picture has a preview. Click the ones you
  want; the numbers show the order of the pages. They stay chosen while you look into other folders. A double click opens
  a picture at once, **Shift** and a click chooses everything in between, and **Ctrl+A** all of them. Scancade starts in
  the folder you used last. Pictures that are only in OneDrive's cloud say **Online** and have no preview; Windows
  downloads them when you open them. For pictures on a phone connected by cable, or if you like Windows' own window
  better, click **Windows' window**.
- **Imported pictures stay whole:** nothing is cut off or straightened by itself. For a photo of a page on a table, open
  **Crop** and click **Auto crop**, or drag the frame yourself: the squares move one corner, the bars a whole side. **Left** and
  **Right** turn the picture, and **All** takes the whole of it again. Switch on **Flatten page** if the paper is curved.
- **Sign or stamp it**, below **Done** in Crop, goes straight on to [signing the page](#books-objects-and-signatures-on-the-computer).
- **Setting the frame exactly:** while you drag a corner or a side, a small window shows that spot three times larger. **Zoom**
  switches this off and on.
- **Text on the pages:** Scancade reads it on your computer with the text recognition that is part of Windows. PDFs can
  be searched, **Text** saves only the text, a new scan gets a name from what is on it, and **Hide personal info** blacks
  out card, ID and account numbers, emails and phone numbers. It can't read handwriting, so look at the result before
  you share it. If your Windows has no text recognition, these choices aren't shown.
- Turning pages upright by their text and correcting misread words in names work only on the phone.
- **Licenses:** **Settings › Licenses › Show the licenses** lists Scancade and everything it is made with, each with its
  full license, also without internet. Below it, **Support on Ko-fi** opens our Ko-fi page in your browser.

### Scan with a camera on the computer

Click **Camera** below the QR code. Scancade uses the camera built into your computer, or a **USB camera** you plug in: it
appears by itself. With more than one, choose which to use on the right.

1. Hold the page flat in front of the camera, with light on it. A yellow frame shows the page as Scancade sees it. You
   can switch that off with **Show the corners**.
2. Click **Take photo** for each page, then **Done**. The pages open in the editor, where you can crop them,
   change the filter and save.

In the editor, the camera button beside **Add pictures** adds more pages. Most webcams take smaller photos than a phone,
so small print looks better when you scan it with the phone.

### Join photos of a large sheet on the computer

Click **Large sheet** below the QR code, then **Add photos**, or drop them on the window. The photos have to overlap by about a
third, as [on the phone](#scan-a-large-sheet), and there can be up to 20. Click a small picture to see where it is on the sheet.
**Join** makes one page of them and opens it in the editor. Your own photos are never changed.

### Books, objects and signatures on the computer

Open a page with the pencil or **Import**. The tools are at the right:

- **Split book** cuts a photo of an open book into its left and its right page, and flattens both. **Join pages** undoes it.
  Photos of books taken with a phone's camera app work best.
- **Objects** removes a pen, a coin or a finger from the page, [as on the phone](#remove-something-that-lies-on-the-page): click
  what lies there or paint over it, then **Remove**. The bars set how wide you paint, and **Unmark all** takes the red away.
  Lines, tables, colours and pictures go on where it was, and words that were cut off are completed if only one fits: check
  them, and click one that is wrong. For text that was hidden, choose a **Second photo** of the same page.
  **Put the objects back** undoes it.
- **Sign** puts your signature or a stamp on the page. Draw it with the mouse, a pen or your finger, or take it **from a
  picture** of white paper. Drag it, resize and turn it with the yellow corner, or move it a little with the arrow keys.
  In **Crop**, **Sign or stamp it** goes straight on to it. **Manage** names and deletes what you saved. You can also do that
  without a page open: click **Signatures** below the QR code, or **Manage signatures** in the **Settings**. The **Download**
  arrow there saves one for other programs, as a see-through **PNG** or as a **JPG** on white. It goes to your Scancade folder and
  into the History.

The file you opened is never changed: **Save** makes a new one. Your signatures stay on this computer, but whoever uses your
Windows account can use them too, so delete them on a shared computer. The phone and the computer each have their own.

### IDs and ID photos on the computer

Click **IDs** below the QR code.

- **ID photos:** **Take photo** opens the camera with an outline for your head and shoulders (switch it off with **Frame
  guide**), or use **Choose photo**. Drag the photo and turn the mouse wheel until the head fits the oval, then choose
  how many of each size you need, and the paper. **Save** makes a PDF or JPG. The sizes and tips are the same as
  [on the phone](#id-photos).
- **ID front and back:** **Use camera** takes the front, then the back. **Choose pictures** uses two you have already.
  Then **Save** with one of the [layouts for IDs](#an-id-front-and-back).

---

## 7. When something goes wrong

| What you see | What to do |
|---|---|
| "App not installed" on the phone | Another Scancade with a different key is installed: see [If Android says "App not installed"](#if-android-says-app-not-installed). |
| "Blocked by Play Protect" | Tap **More details › Install anyway**. |
| The phone can't reach the computer | Same Wi-Fi on both, not a guest network; the Wi-Fi is **Private** in Windows; Scancade is allowed in *Windows Security › Firewall & network protection › Allow an app through firewall*; switch off any VPN. |
| "That is not a Scancade desktop QR code" | Point the camera at the code in Scancade Desktop. If you did, one of the two apps is older: update both to the newest version. |
| My scans aren't in the phone's files or gallery | They are kept inside Scancade. Open the scan and tap **Download**: the copy is in **Downloads › Scancade**. |
| "To save files, allow Scancade to use the storage" | Only on Android 8 and 9: open the phone's settings, then *Apps › Scancade › Permissions › Storage*, and allow it. |
| There is no **Google Drive** button | It is shown only when the Google Drive app is on your phone and switched on. Install it from the Play Store, or use **Share…** for another app. |
| "The computer did not accept the code" | The code changed. Scan the code on the screen again. |
| "Scancade may not use the camera" | Open the phone's settings, then *Apps › Scancade › Permissions › Camera*, and allow it. You can still use **Import** without it. |
| The yellow frame doesn't find the page | Keep all four corners in the picture with a little of the table around them, on a table of another colour. **Light** helps in the dark. You can take the photo anyway and set the frame afterwards. |
| "No camera found" on the computer | Plug in a USB camera, and it appears by itself. If it doesn't, try another USB port, or open the *Camera* app of Windows to see whether it works there. |
| "The camera isn't available" on the computer | Close other programs that use the camera, such as video calls. If Windows blocks it, click **Open Windows' settings** and allow desktop apps to use the camera. |
| The page comes out blurry | Take the photo a little farther away, about 30 cm from the page: most cameras can't focus closer. Tap the text to focus on it, and hold still until the next screen opens. More light helps too. |
| I can't choose 50 MP or more | Many phones keep their largest size for their own camera app. Scancade shows every size it gets, and 12 MP is plenty for a sharp page. If you want to use your phone's app instead, switch off **Live view** in **Settings**, or import the photo. |
| Too much or too little is cut off | Drag the frame before tapping **Next**, or tap **All** to keep the whole photo. Later you can trim more with **Edit › Crop**. |
| "Photo … doesn't fit" on a large sheet | It has to show about a third of another photo. Remove it and take it again, closer to a part you have already, from the same height and with the phone held the same way. |
| Some background still shows | Open the page, **Edit**, switch on **Remove background**. A table almost as white as the paper is hard to tell from it, so a darker one works best. |
| A finger or a missing heading on a page saved with an older version | Open the page, tap **Edit**, check that **Remove background** is on, then tap **Save**. The page is measured again. |
| A printed photo of a hand or an arm at the edge of the page disappears | It looks like a finger holding the page. Open the page, tap **Edit** and switch off **Remove background**. |
| Text isn't found, or search misses a word | Better light helps. Text reading works for Latin letters (English, Filipino, …). |
| A reminder didn't show | Allow Scancade's notifications in the phone's settings, and don't put Scancade to sleep in battery settings. |
| "There is no internet connection" | Only updates need the internet. Connect, then try again. Everything else keeps working. |
| "A secure connection to GitHub wasn't possible" | Some Wi-Fi, in a hotel for example, wants you to sign in first: open your browser and do that. Also check that the date and time are right. |
| "The newest version couldn't be found out" | GitHub can't be reached just now. Try again later, or look at the [Releases page][releases]. |
| "The update couldn't be confirmed as the real Scancade" | The download was damaged or changed, or a release is just being published. Nothing was installed. Try again later. |
| The computer went off while Scancade was being updated | If Scancade doesn't start any more, run the installer again and choose **Update** or **Repair Scancade**. |
| Scancade doesn't start any more on the computer | Run the installer (`Scancade-Windows-Setup-….exe`) again and choose **Repair Scancade**. |
| "Windows protected your PC" | **More info › Run anyway**. |
| The browser won't keep the installer | Choose **Keep** (Edge: **…** › **Keep**, then **Keep anyway**). |
| The firewall question never came, or you clicked Cancel | Run the installer again, choose **Repair Scancade** and tick **My phone can't connect**. The next time Scancade starts, Windows asks again: tick **Private networks** and click **Allow**. Or by hand: *Windows Security › Firewall & network protection › Allow an app through firewall › Change settings*, then tick **Private** for Scancade (or **Allow another app…** and pick Scancade from the Start menu folder). |

---

## 8. Privacy

- No account and no ads. Scanning, text reading, naming and finding personal info all happen on
  the phone, or on your computer when you use the desktop app.
- The camera is on only while you scan or take a photo. What it sees is looked at on that device, and only the
  photos you take are kept.
- **Download** saves a copy in your phone's Downloads. Other apps that may read your files can open it, and it stays until
  you delete it there.
- Your scans leave the phone only when you share them, save a copy to your own Google Drive, or send them to your own
  computer over Wi-Fi, encrypted.
- **Google Drive** is optional. The Google Drive app does the uploading, so Scancade never sees your Google account, your
  password or the other files in your Drive. What you save there is kept by Google under its own privacy policy.
- The update check reads one small public file on GitHub with the newest version and what is new in it, once a day at
  most. It sends nothing about you or your scans, and you can switch it off in the Settings of each app. The new version
  itself is downloaded only when you choose **Update**.
- Google's scanning parts (text recognition, the optional auto capture and the QR reader) may send
  Google usage and performance statistics.
- **Signatures and stamps** you save stay on that phone or computer. Scancade never sends them anywhere by themselves: only
  pages you signed and files you download contain them.
- **Hide personal info** blacks out card numbers, ID and account numbers, emails and phone numbers in
  the copy you share. It works on the words it can read, so glance at the copy for important documents.

---

*For building the apps yourself, see the [Android app's README](ScancadeAndroid/README.md) and the
[desktop app's README](ScancadeDesktop/README.md).*
