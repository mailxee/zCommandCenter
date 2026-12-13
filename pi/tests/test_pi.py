"""Tests for the Pi service: python3 -m unittest discover -s pi/tests"""
import gzip
import io
import json
import os
import sys
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
import zipfile

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))


def copy_zip(title="An idea", app="Manage Everything"):
    b = io.BytesIO()
    with zipfile.ZipFile(b, "w") as z:
        z.writestr("manifest.json", json.dumps({"app": app, "format": 1}))
        z.writestr("database.sqlite", b"SQLite format 3\x00")
        z.writestr("settings.json", "{}")
        z.writestr("web.json", json.dumps({"format": 1, "made": 123, "app": "1.0", "index": [["IDEA", 1, title, None]]}))
    return b.getvalue()


class PiTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        os.environ["ME_CONFIG"] = os.path.join(self.tmp.name, "cfg.json")
        os.environ["ME_DATA"] = os.path.join(self.tmp.name, "data")
        web = os.path.join(self.tmp.name, "web")
        os.makedirs(web)
        with open(os.path.join(web, "index.html"), "w") as f:
            f.write("<p>web app</p>")
        with open(os.path.join(web, "app.wasm"), "wb") as f:
            f.write(b"\0asm")
        os.environ["ME_WEB"] = web
        import importlib
        import manage_everything_pi as pi
        self.pi = importlib.reload(pi)
        self.pi.save_config({"port": 0, "keep": 2, "code": "abcd-efgh-jkmn"})
        self.pi.Handler.cfg = self.pi.load_config()
        self.server = self.pi.ThreadingHTTPServer(("127.0.0.1", 0), self.pi.Handler)
        self.base = "http://127.0.0.1:%d" % self.server.server_address[1]
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.tmp.cleanup()

    def get(self, path, headers=None):
        return urllib.request.urlopen(urllib.request.Request(self.base + path, headers=headers or {}))

    def upload(self, body, code="abcd-efgh-jkmn"):
        req = urllib.request.Request(self.base + "/api/upload", data=body, method="POST", headers={"X-Upload-Code": code, "Content-Type": "application/zip"})
        return urllib.request.urlopen(req)

    def test_a_copy_becomes_the_web_data_and_old_ones_go(self):
        with self.assertRaises(urllib.error.HTTPError) as e:
            self.get("/api/web.json")
        self.assertEqual(404, e.exception.code)
        for i in range(3):
            r = json.load(self.upload(copy_zip("Idea %d" % i)))
            self.assertEqual("1.0", r["app"])
            import time; time.sleep(1.05)  # names are per second
        web = json.load(self.get("/api/web.json"))
        self.assertEqual("Idea 2", web["index"][0][2])
        zipped = self.get("/api/web.json", {"Accept-Encoding": "gzip"})
        self.assertEqual("gzip", zipped.headers["Content-Encoding"])
        self.assertEqual(web, json.loads(gzip.decompress(zipped.read())))
        s = json.load(self.get("/api/status"))
        self.assertEqual(2, s["copies"])
        self.assertEqual(123, s["made"])
        latest = self.get("/api/backup/latest").read()
        self.assertIn(b"web.json", latest)

    def test_wrong_code_and_wrong_files_are_refused(self):
        for body, code, want in [(copy_zip(), "nope", 403), (b"not a zip", "abcd-efgh-jkmn", 400), (copy_zip(app="Other"), "abcd-efgh-jkmn", 400)]:
            with self.assertRaises(urllib.error.HTTPError) as e:
                self.upload(body, code)
            self.assertEqual(want, e.exception.code)
        self.assertEqual(0, json.load(self.get("/api/status"))["copies"])

    def test_the_web_app_is_served_and_nothing_outside_it(self):
        self.assertIn(b"web app", self.get("/").read())
        self.assertEqual("application/wasm", self.get("/app.wasm").headers["Content-Type"])
        for bad in ["/../cfg.json", "/%2e%2e/cfg.json", "/nothing.html"]:
            with self.assertRaises(urllib.error.HTTPError) as e:
                self.get(bad)
            self.assertEqual(404, e.exception.code)


if __name__ == "__main__":
    unittest.main()
