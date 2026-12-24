# Scancade local transfer protocol, v1

How the Scancade phone app sends scans to the Scancade desktop app over the local Wi-Fi.
The files go straight from the phone to the computer, not through the internet.

```
 Desktop app                                  Phone app
 ───────────                                  ─────────
 1. starts HTTP server on the LAN
 2. shows QR code  ───────── scan ─────────▶  3. reads host, port, token, key
                    ◀── GET /api/v1/hello ──  4. finds a reachable address
                    ◀── POST /api/v1/files ─  5. one request per file, AES-256-GCM encrypted
                    ◀── POST /api/v1/done ──  6. batch finished
 7. decrypts, saves to Downloads/Scancade,
    shows a notification
```

## 1. QR code payload

UTF-8 JSON, kept short so the QR stays easy to scan:

```json
{
  "app": "scancade",
  "v": 1,
  "name": "Office PC",
  "hosts": ["192.168.1.20", "10.0.0.5"],
  "port": 48613,
  "token": "k3J9...22 chars",
  "key": "base64url, no padding, 32 random bytes"
}
```

| Field   | Meaning |
|---------|---------|
| `app`   | Always `"scancade"`. The phone ignores other QR codes. |
| `v`     | Protocol version. This document is `1`. |
| `name`  | Name shown on the phone ("Sending to Office PC"). |
| `hosts` | Every LAN IPv4/IPv6 address of the computer. The phone tries them in order. |
| `port`  | TCP port of the desktop HTTP server. |
| `token` | Random, at least 128 bits, base64url. Sent in every request as `X-Scancade-Token`. |
| `key`   | AES-256 key, base64url. **Never sent over the network**; it only exists in the QR code. |

A new token and key are generated each time the desktop shows a QR code, unless the user
chose "Remember this phone" (see section 5).

## 2. Requests

All requests carry:

- `X-Scancade-Token: <token>`: compare in constant time; reply `401` if wrong.
- `X-Scancade-Device: <phone maker and model>`: for display only.

### `GET /api/v1/hello`

Response `200`, JSON:

```json
{ "app": "scancade-desktop", "v": 1, "name": "Office PC", "trusted": false,
  "accepts": ["application/pdf", "image/jpeg", "image/png", "text/plain",
              "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"] }
```

`accepts` lists the kinds of file the desktop takes. Without it (before 0.6.0) those are PDF, JPG and
text, so the phone doesn't send PNG there but says that the desktop app needs an update.

`trusted: true` tells the phone it may store the pairing and skip the QR next time.

### `POST /api/v1/files`

One file per request. Headers:

| Header            | Value |
|-------------------|-------|
| `Content-Type`    | `application/octet-stream` |
| `Content-Length`  | exact length of the encrypted body (see below) |
| `X-Scancade-Name`    | base64url of the UTF-8 file name, e.g. `Receipt - Golden Bakery - 18 Dec 2026.pdf` |
| `X-Scancade-Mime`    | `application/pdf`, `image/jpeg`, `text/plain`, or another kind the desktop accepts (see `hello`) |
| `X-Scancade-Type`    | optional, since 0.50: what the document is (`RECEIPT`, `INVOICE`, `ID_CARD`, `CONTRACT`, `LETTER`, `NOTES`, `OTHER` or `UNKNOWN`). The desktop ignores a word it doesn't know |
| `X-Scancade-Size`    | plaintext size in bytes |
| `X-Scancade-Nonce`   | base64url of an 8-byte random nonce prefix, new for every file |
| `X-Scancade-Chunk`   | chunk size, always `1048576` in v1 |

Body: the encrypted file (section 3). Reply `200 {"ok":true,"savedAs":"..."}` after the whole
file decrypted correctly and was saved. Reply `400` if decryption fails; the desktop must
delete any partial file. Reply `415` to any other kind of file, and `409` to a nonce that was already
used for a saved file, so that a recorded upload can't be sent again. Desktops should sanitise the name (strip folders and characters that
are illegal on Windows/macOS) and never overwrite an existing file; add ` (1)`, ` (2)`...

A scan sent as several pictures names its folder too: `Garden plan/Garden plan_1.jpg`,
`Garden plan/Garden plan_2.jpg`. The desktop puts them together in a new folder of that name, up to
the next `done` or `hello` from that phone. Only one level is allowed; any other path loses its folders.
A desktop that doesn't know about folders (before 0.5.0) simply saves the files side by side.

### `POST /api/v1/done`

Body `{"count": 3}`. The desktop can now show "3 files received" and open the folder.

## 3. Encryption: chunked AES-256-GCM

The file is cut into chunks of 1 MiB (the last is shorter; an empty file is one empty chunk).

```
chunks      = max(1, ceil(size / 1048576))
nonce(i)    = prefix (8 bytes) || uint32_big_endian(i)
aad(i)      = utf8(file name) || (0x01 if i is the last chunk else 0x00)
chunk_out   = AES-256-GCM(key, nonce(i), aad(i), chunk_plain)   // ciphertext || 16-byte tag
body        = chunk_out(0) || chunk_out(1) || ...
body length = size + 16 * chunks
```

Why this shape:

- **Constant memory**: each side handles 1 MiB at a time, so 500 MB PDFs are fine.
- **Name binding**: the name is in the AAD, so a file can't be renamed in transit.
- **Truncation detection**: only the last chunk has `0x01`, so cutting chunks off fails.
- **Reordering detection**: the chunk index is in the nonce.

Reference implementations: `app/src/main/java/com/scancade/scanner/transfer/TransferCrypto.kt`
(pure Kotlin/JVM, reusable in a Compose Desktop app) and `tools/desktop-receiver/scancade_receiver.py`.

## 4. Security notes

- The key is only in the QR code, which is only on the computer's screen. Someone on the same
  Wi-Fi who sniffs traffic sees the token and file sizes, but cannot read or alter files.
- With a sniffed token, an attacker could send junk uploads; they fail GCM authentication and
  are rejected. The desktop should still rate-limit and cap upload size.
- File names are visible in transit only as base64 of the name, which is not secret. A future
  v2 can encrypt names too.
- The desktop server must bind to LAN addresses only and stop listening when the receive window
  is closed (unless the user turned on "Remember this phone").

## 5. Remembered phones (optional)

If the user ticks "Remember this phone", the desktop keeps the same token and key across
restarts and answers `hello` with `"trusted": true`. The phone then stores the pairing and
offers "Send to Office PC" without scanning. "Forget" on either side clears it; the desktop
should then rotate the token and key.

## 6. Building the desktop app

Suggested stack: **Kotlin + Compose Multiplatform (Desktop)**, so it can reuse
`TransferCrypto.kt` and `DocAnalyzer.kt` unchanged and share the look of the Android app.
Ktor (CIO engine) works well for the embedded HTTP server; ZXing renders the QR code.
`tools/desktop-receiver/scancade_receiver.py` is a complete working receiver to test against
in the meantime.
