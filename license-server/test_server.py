import base64
import html
import http.client
import json
from pathlib import Path
import re
import secrets
import tempfile
import threading
import unittest
from urllib.parse import urlencode

from server import DAY_MS, Licenses, Server


class LicenseTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.db = Path(self.directory.name) / "test.sqlite3"
        self.store = Licenses(self.db)
        password = secrets.token_urlsafe(18)
        self.auth = {"Authorization": "Basic " + base64.b64encode(f"admin:{password}".encode()).decode()}
        self.server = Server(0, self.store, password)
        self.addCleanup(self.server.server_close)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        self.addCleanup(self.server.shutdown)

    def request(self, method, path, body=None, headers=None):
        connection = http.client.HTTPConnection("127.0.0.1", self.server.server_port, timeout=5)
        try:
            connection.request(method, path, body, headers or {})
            response = connection.getresponse()
            return response.status, response.read().decode("utf-8")
        finally:
            connection.close()

    def admin_post(self, form):
        return self.request("POST", "/admin", urlencode(form), self.auth)

    def check(self, code, device):
        status, value = self.request("POST", "/v1/license/status", json.dumps({"code": code, "device": device}))
        self.assertEqual(status, 200)
        return json.loads(value)

    def test_online_lifecycle(self):
        self.assertEqual(self.request("GET", "/admin")[0], 401)
        status, page = self.request("GET", "/admin", headers=self.auth)
        self.assertEqual(status, 200)
        csrf = re.search(r'name="csrf" value="([^"]+)"', page)[1]
        request = re.search(r'name="request" value="([^"]+)"', page)[1]
        form = {"csrf": csrf, "request": request, "action": "issue", "days": "5", "label": "<가상>"}
        self.assertEqual(self.admin_post(dict(form, csrf="invalid"))[0], 403)
        status, issued = self.admin_post(form)
        self.assertEqual(status, 200)
        self.assertIn(html.escape(form["label"]), issued)
        self.assertNotIn(form["label"], issued)
        code = re.search(r"<code>(LPO-[A-Za-z0-9_-]{24})</code>", issued)[1]
        self.assertEqual(self.admin_post(form)[0], 303)
        self.assertEqual(len(self.store.recent()), 1)
        self.assertNotIn(code.encode(), self.db.read_bytes())
        device = "A" * 16
        first = self.check(code, device)
        self.assertEqual(first["state"], "active")
        self.assertEqual(self.check(code, "B" * 16)["state"], "invalid")
        license_id = self.store.recent()[0]["id"]
        base = {"csrf": csrf, "id": str(license_id)}
        extend = dict(base, action="extend", days="4", request=secrets.token_urlsafe(16))
        self.assertEqual(self.admin_post(extend)[0], 303)
        self.assertEqual(self.admin_post(extend)[0], 303)
        self.assertEqual(self.check(code, device)["expiry"], first["expiry"] + 4 * DAY_MS)
        self.assertEqual(self.admin_post(dict(base, action="pause", request=secrets.token_urlsafe(16)))[0], 303)
        self.assertEqual(self.check(code, device)["state"], "paused")
        self.assertEqual(self.admin_post(dict(base, action="resume", request=secrets.token_urlsafe(16)))[0], 303)
        self.assertEqual(self.check(code, device)["state"], "active")
        restarted = Licenses(self.db)
        self.assertEqual(restarted.status(code, device)["expiry"], first["expiry"] + 4 * DAY_MS)
        with self.store.db() as db:
            db.execute("UPDATE licenses SET expiry = 0 WHERE id = ?", (license_id,))
        self.assertEqual(self.check(code, device)["state"], "expired")
        self.assertEqual(self.admin_post(dict(base, action="extend", days="1", request=secrets.token_urlsafe(16)))[0], 303)
        self.assertEqual(self.check(code, device)["state"], "active")


if __name__ == "__main__":
    unittest.main()
