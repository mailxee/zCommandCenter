#!/usr/bin/env python3
"""Manage Everything on the Raspberry Pi: keeps the copies the phone sends and serves the web app.

Standard library only. Runs as the `manage-everything` systemd service.

  POST /api/upload            a copy from the Manage Everything Pi app (header X-Upload-Code)
  GET  /api/status            when the last copy arrived, from which app version
  GET  /api/web.json          the web app's data from the last copy
  GET  /api/backup/latest     the last copy itself (a complete backup the phone app can restore)
  GET  /                      the web app

Commands:  run | code (print the upload code) | set-code CODE
"""
import gzip
import hashlib
import hmac
import json
import mimetypes
import os
import re
import secrets
import shutil
import sys
import tempfile
import threading
import time
import zipfile
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse

VERSION = "1"
CONFIG = os.environ.get("ME_CONFIG", "/etc/manage-everything.json")
DATA = os.environ.get("ME_DATA", "/var/lib/manage-everything")
WEB = os.environ.get("ME_WEB", os.path.join(os.path.dirname(os.path.abspath(__file__)), "web"))
DEFAULTS = {"port": 8020, "keep": 20, "code": ""}
MAX_UPLOAD = 300 * 1024 * 1024
APP = "Manage Everything"
NAME = re.compile(r"^copy-\d{8}-\d{6}\.zip$")

mimetypes.add_type("application/wasm", ".wasm")
mimetypes.add_type("text/javascript", ".mjs")


def load_config():
    cfg = dict(DEFAULTS)
    try:
        with open(CONFIG) as f:
            cfg.update(json.load(f))
    except FileNotFoundError:
        pass
    return cfg


def save_config(cfg):
    tmp = CONFIG + ".tmp"
    with open(os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w") as f:
        json.dump(cfg, f, indent=2)
    os.replace(tmp, CONFIG)


def new_code():
    a = "abcdefghjkmnpqrstuvwxyz23456789"
    return "-".join("".join(secrets.choice(a) for _ in range(4)) for _ in range(3))


def backups_dir():
    d = os.path.join(DATA, "copies")
    os.makedirs(d, exist_ok=True)
    return d


def copies():
    """The copies kept, oldest first."""
    return sorted(n for n in os.listdir(backups_dir()) if NAME.match(n))


def check_copy(path):
    """The copy's manifest and web.json, or ValueError when it isn't one from the app."""
    try:
        with zipfile.ZipFile(path) as z:
            names = set(z.namelist())
            if not {"manifest.json", "database.sqlite", "web.json"} <= names:
                raise ValueError("not a Manage Everything copy")
            manifest = json.loads(z.read("manifest.json"))
            if manifest.get("app") != APP:
                raise ValueError("not a Manage Everything copy")
            web = z.read("web.json")
            info = json.loads(web)
            if not isinstance(info, dict) or "format" not in info:
                raise ValueError("no web data in the copy")
            return manifest, web, info
    except zipfile.BadZipFile:
        raise ValueError("not a zip file")


_lock = threading.Lock()


def store(path, keep):
    """Keeps the uploaded copy at [path] and makes its web data current."""
    manifest, web, info = check_copy(path)
    with _lock:
        stamp = time.strftime("%Y%m%d-%H%M%S")
        name = f"copy-{stamp}.zip"
        final = os.path.join(backups_dir(), name)
        os.replace(path, final)
        os.chmod(final, 0o640)
        current = os.path.join(DATA, "web.json.gz")
        tmp = current + ".tmp"
        with gzip.open(tmp, "wb", compresslevel=6) as f:
            f.write(web)
        os.replace(tmp, current)
        status = {
            "received": int(time.time() * 1000),
            "made": info.get("made"),
            "app": info.get("app") or manifest.get("appVersion") or "",
            "copy": name,
            "bytes": os.path.getsize(final),
        }
        with open(os.path.join(DATA, "status.json"), "w") as f:
            json.dump(status, f)
        for old in copies()[:-max(1, keep)]:
            os.remove(os.path.join(backups_dir(), old))
        return status


def status():
    try:
        with open(os.path.join(DATA, "status.json")) as f:
            s = json.load(f)
    except FileNotFoundError:
        s = {}
    s["version"] = VERSION
    s["copies"] = len(copies())
    return s


class Handler(BaseHTTPRequestHandler):
    server_version = "ManageEverythingPi/" + VERSION
    cfg = DEFAULTS

    def log_message(self, fmt, *args):
        if not self.path.startswith("/api/status"):
            sys.stderr.write("%s %s\n" % (self.address_string(), fmt % args))

    def send(self, code, body=b"", ctype="text/plain; charset=utf-8", headers=None):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        for k, v in (headers or {}).items():
            self.send_header(k, v)
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def json(self, obj, code=200):
        self.send(code, json.dumps(obj).encode(), "application/json", {"Cache-Control": "no-store"})

    def send_file(self, path, ctype, gz_path=None, cache="no-cache"):
        accepts = "gzip" in self.headers.get("Accept-Encoding", "")
        use = gz_path if gz_path and accepts and os.path.exists(gz_path) else path
        if not os.path.exists(use):
            return self.send(404, b"Not found\n")
        headers = {"Cache-Control": cache}
        if use == gz_path:
            headers["Content-Encoding"] = "gzip"
        headers["Vary"] = "Accept-Encoding"
        size = os.path.getsize(use)
        self.send_response(200)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(size))
        for k, v in headers.items():
            self.send_header(k, v)
        self.end_headers()
        if self.command != "HEAD":
            with open(use, "rb") as f:
                shutil.copyfileobj(f, self.wfile)

    def do_HEAD(self):
        self.do_GET()

    def do_GET(self):
        path = urlparse(self.path).path
        if path == "/api/status":
            return self.json(status())
        if path == "/api/web.json":
            gz = os.path.join(DATA, "web.json.gz")
            if not os.path.exists(gz):
                return self.json({"error": "No copy has arrived yet. Switch on sending in the Manage Everything Pi app."}, 404)
            if "gzip" in self.headers.get("Accept-Encoding", ""):
                return self.send_file(gz, "application/json", gz, "no-store")
            with gzip.open(gz, "rb") as f:
                return self.send(200, f.read(), "application/json", {"Cache-Control": "no-store"})
        if path == "/api/backup/latest":
            names = copies()
            if not names:
                return self.send(404, b"No copy yet\n")
            p = os.path.join(backups_dir(), names[-1])
            self.send_response(200)
            self.send_header("Content-Type", "application/zip")
            self.send_header("Content-Length", str(os.path.getsize(p)))
            self.send_header("Content-Disposition", 'attachment; filename="Manage Everything complete %s.zip"' % names[-1][5:13])
            self.end_headers()
            if self.command != "HEAD":
                with open(p, "rb") as f:
                    shutil.copyfileobj(f, self.wfile)
            return
        # The web app: files under WEB only.
        rel = "index.html" if path in ("", "/") else path.lstrip("/")
        full = os.path.realpath(os.path.join(WEB, rel))
        if not full.startswith(os.path.realpath(WEB) + os.sep) or not os.path.isfile(full):
            return self.send(404, b"Not found\n")
        ctype = mimetypes.guess_type(full)[0] or "application/octet-stream"
        if ctype.startswith("text/") or ctype in ("application/json", "text/javascript"):
            ctype += "; charset=utf-8"
        return self.send_file(full, ctype, full + ".gz", "no-cache")

    def do_POST(self):
        if urlparse(self.path).path != "/api/upload":
            return self.send(404, b"Not found\n")
        code = self.cfg.get("code") or ""
        given = self.headers.get("X-Upload-Code", "")
        if not code or not hmac.compare_digest(code.encode(), given.encode()):
            return self.json({"error": "Wrong upload code. Check it in the Manage Everything Pi app."}, 403)
        try:
            length = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            length = 0
        if length <= 0 or length > MAX_UPLOAD:
            return self.json({"error": "The copy is missing or too large."}, 413 if length > MAX_UPLOAD else 400)
        fd, tmp = tempfile.mkstemp(dir=backups_dir(), suffix=".part")
        try:
            digest = hashlib.sha256()
            left = length
            with os.fdopen(fd, "wb") as f:
                while left > 0:
                    chunk = self.rfile.read(min(left, 1 << 16))
                    if not chunk:
                        raise ValueError("the upload stopped early")
                    digest.update(chunk)
                    f.write(chunk)
                    left -= len(chunk)
            want = self.headers.get("X-Sha256")
            if want and want.lower() != digest.hexdigest():
                raise ValueError("the copy arrived damaged")
            result = store(tmp, int(self.cfg.get("keep", 20)))
            return self.json(result)
        except ValueError as e:
            return self.json({"error": str(e)}, 400)
        finally:
            if os.path.exists(tmp):
                os.remove(tmp)


def serve():
    cfg = load_config()
    if not cfg.get("code"):
        cfg["code"] = new_code()
        save_config(cfg)
    os.makedirs(DATA, exist_ok=True)
    Handler.cfg = cfg
    server = ThreadingHTTPServer(("", int(cfg["port"])), Handler)
    server.daemon_threads = True
    print(f"Manage Everything on port {cfg['port']}, web app from {WEB}", flush=True)
    server.serve_forever()


def main(argv):
    cmd = argv[1] if len(argv) > 1 else "run"
    if cmd == "run":
        serve()
    elif cmd == "code":
        print(load_config().get("code") or "(none yet)")
    elif cmd == "set-code":
        if len(argv) < 3 or not re.fullmatch(r"[A-Za-z0-9-]{8,64}", argv[2]):
            sys.exit("Usage: set-code CODE (8 to 64 letters, digits or dashes)")
        cfg = load_config()
        cfg["code"] = argv[2]
        save_config(cfg)
        print("Upload code saved.")
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv)
