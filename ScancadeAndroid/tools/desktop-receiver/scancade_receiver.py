#!/usr/bin/env python3
"""
Scancade reference desktop receiver (protocol v1, see docs/TRANSFER_PROTOCOL.md).

A stand-in for the future Scancade desktop app, for testing "Send to computer":

    pip install qrcode cryptography
    python scancade_receiver.py                 # new pairing every run
    python scancade_receiver.py --trust         # remember the phone across runs
    python scancade_receiver.py --out D:\\Scans  # choose where files go

It prints a QR code in the terminal. On the phone: open a document, tap the
computer icon, then "Scan QR code on computer". Files land in ~/Downloads/Scancade.
"""

import argparse
import base64
import hmac
import json
import os
import re
import secrets
import socket
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

try:
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    from cryptography.exceptions import InvalidTag
except ImportError:
    sys.exit("Missing dependency. Run:  pip install cryptography qrcode")

try:
    import qrcode
except ImportError:
    qrcode = None

CHUNK = 1 << 20
TAG = 16
MAX_FILE = 4 * 1024 ** 3  # 4 GiB
CONFIG = Path.home() / ".scancade-receiver.json"


def b64(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def unb64(text: str) -> bytes:
    return base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))


def lan_addresses() -> list[str]:
    found = []
    try:
        # UDP "connect" sends nothing; it just asks the OS which interface it would use.
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("10.254.254.254", 1))
            found.append(s.getsockname()[0])
    except OSError:
        pass
    try:
        for addr in socket.gethostbyname_ex(socket.gethostname())[2]:
            if addr not in found:
                found.append(addr)
    except OSError:
        pass
    return [a for a in found if not a.startswith("127.")] or ["127.0.0.1"]


def safe_name(name: str) -> str:
    name = os.path.basename(name.replace("\\", "/"))
    name = re.sub(r'[<>:"/\\|?*\x00-\x1f]', "_", name).strip(" .")
    return name[:150] or "scancade-file"


def unique_path(folder: Path, name: str) -> Path:
    target = folder / name
    stem, suffix = target.stem, target.suffix
    n = 1
    while target.exists():
        target = folder / f"{stem} ({n}){suffix}"
        n += 1
    return target


def load_pairing(trust: bool) -> dict:
    if trust and CONFIG.exists():
        try:
            data = json.loads(CONFIG.read_text())
            if len(unb64(data["key"])) == 32 and data.get("token"):
                return data
        except (ValueError, KeyError):
            pass
    data = {"token": b64(secrets.token_bytes(16)), "key": b64(secrets.token_bytes(32))}
    if trust:
        CONFIG.write_text(json.dumps(data))
    return data


class Receiver(BaseHTTPRequestHandler):
    server_version = "ScancadeReceiver/1"
    token: str = ""
    key: bytes = b""
    name: str = ""
    trusted: bool = False
    out_dir: Path = Path(".")

    def log_message(self, fmt, *args):  # quieter default logging
        pass

    def _reply(self, code: int, body: dict):
        data = json.dumps(body).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def _authorised(self) -> bool:
        given = self.headers.get("X-Scancade-Token", "")
        if not hmac.compare_digest(given.encode(), self.token.encode()):
            self._reply(401, {"ok": False, "error": "bad token"})
            return False
        return True

    def do_GET(self):
        if self.path != "/api/v1/hello":
            return self._reply(404, {"ok": False})
        if not self._authorised():
            return
        device = self.headers.get("X-Scancade-Device", "phone")
        print(f"  connected: {device}")
        self._reply(200, {"app": "scancade-desktop", "v": 1, "name": self.name, "trusted": self.trusted})

    def do_POST(self):
        if self.path == "/api/v1/done":
            if not self._authorised():
                return
            length = int(self.headers.get("Content-Length", "0") or 0)
            body = json.loads(self.rfile.read(min(length, 4096)) or b"{}")
            print(f"  done: {body.get('count', '?')} file(s) received\n")
            return self._reply(200, {"ok": True})
        if self.path != "/api/v1/files":
            return self._reply(404, {"ok": False})
        if not self._authorised():
            return
        try:
            self._receive_file()
        except (ValueError, KeyError) as e:
            self._reply(400, {"ok": False, "error": str(e)})

    def _receive_file(self):
        h = self.headers
        name_bytes = unb64(h["X-Scancade-Name"])
        size = int(h["X-Scancade-Size"])
        prefix = unb64(h["X-Scancade-Nonce"])
        if int(h.get("X-Scancade-Chunk", CHUNK)) != CHUNK or len(prefix) != 8:
            raise ValueError("unsupported chunking")
        if not 0 <= size <= MAX_FILE:
            raise ValueError("file too large")
        chunks = max(1, -(-size // CHUNK))
        if int(h["Content-Length"]) != size + chunks * TAG:
            raise ValueError("length mismatch")

        name = safe_name(name_bytes.decode("utf-8", "replace"))
        target = unique_path(self.out_dir, name)
        partial = target.with_name(target.name + ".part")
        aes = AESGCM(self.key)
        done = 0
        try:
            with open(partial, "wb") as f:
                for i in range(chunks):
                    plain_len = min(CHUNK, size - done)
                    data = self.rfile.read(plain_len + TAG)
                    if len(data) != plain_len + TAG:
                        raise ValueError("upload ended early")
                    nonce = prefix + i.to_bytes(4, "big")
                    aad = name_bytes + (b"\x01" if i == chunks - 1 else b"\x00")
                    f.write(aes.decrypt(nonce, data, aad))
                    done += plain_len
            os.replace(partial, target)
        except InvalidTag:
            partial.unlink(missing_ok=True)
            print(f"  REJECTED {name}: failed decryption (wrong key or tampered)")
            return self._reply(400, {"ok": False, "error": "decryption failed"})
        except Exception:
            partial.unlink(missing_ok=True)
            raise
        print(f"  saved: {target}  ({size:,} bytes)")
        self._reply(200, {"ok": True, "savedAs": target.name})


def main():
    parser = argparse.ArgumentParser(description="Receive scans from the Scancade phone app.")
    parser.add_argument("--port", type=int, default=48613)
    parser.add_argument("--out", type=Path, default=Path.home() / "Downloads" / "Scancade")
    parser.add_argument("--name", default=socket.gethostname())
    parser.add_argument("--trust", action="store_true", help="remember the phone across runs")
    args = parser.parse_args()

    args.out.mkdir(parents=True, exist_ok=True)
    pairing = load_pairing(args.trust)

    Receiver.token = pairing["token"]
    Receiver.key = unb64(pairing["key"])
    Receiver.name = args.name
    Receiver.trusted = args.trust
    Receiver.out_dir = args.out

    try:
        server = ThreadingHTTPServer(("0.0.0.0", args.port), Receiver)
    except OSError:
        server = ThreadingHTTPServer(("0.0.0.0", 0), Receiver)
    port = server.server_address[1]

    payload = json.dumps(
        {"app": "scancade", "v": 1, "name": args.name, "hosts": lan_addresses(), "port": port,
         "token": pairing["token"], "key": pairing["key"]},
        separators=(",", ":"),
    )

    print("\nScancade receiver: scan this with the Scancade app (document > computer icon)\n")
    if qrcode:
        qr = qrcode.QRCode(border=2, error_correction=qrcode.constants.ERROR_CORRECT_L)
        qr.add_data(payload)
        qr.print_ascii(invert=True)
    else:
        print("(pip install qrcode to show the QR here)\n" + payload)
    print(f"\nListening on port {port}; saving to {args.out}")
    print("Allow Python through the firewall on private networks if Windows asks. Ctrl+C to stop.\n")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nStopped.")


if __name__ == "__main__":
    main()
