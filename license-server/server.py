"""Local online license server. Bind to loopback and put an HTTPS ingress in front."""

import argparse
import base64
import contextlib
import datetime
import getpass
import hashlib
import hmac
import html
import http.server
import json
import os
from pathlib import Path
import re
import secrets
import sqlite3
import time
from urllib.parse import parse_qs


DAY_MS = 86_400_000
CODE = re.compile(r"LPO-[A-Za-z0-9_-]{24}")
DEVICE = re.compile(r"[A-Za-z0-9_-]{16}")
REQUEST = re.compile(r"[A-Za-z0-9_-]{22}")
SEOUL = datetime.timezone(datetime.timedelta(hours=9))


def epoch():
    return time.time_ns() // 1_000_000


def digest(code):
    return hashlib.sha256(code.encode("ascii")).hexdigest()


class Licenses:
    def __init__(self, path):
        self.path = path
        path.parent.mkdir(parents=True, exist_ok=True)
        with self.db() as db:
            db.execute("""CREATE TABLE IF NOT EXISTS licenses (
                id INTEGER PRIMARY KEY, digest TEXT UNIQUE NOT NULL, hint TEXT NOT NULL,
                label TEXT NOT NULL, expiry INTEGER NOT NULL,
                paused INTEGER NOT NULL DEFAULT 0, device TEXT
            )""")
            db.execute("CREATE TABLE IF NOT EXISTS admin_requests (nonce TEXT PRIMARY KEY)")

    @contextlib.contextmanager
    def db(self):
        with contextlib.closing(sqlite3.connect(self.path, timeout=5)) as db:
            db.row_factory = sqlite3.Row
            with db:
                yield db

    @staticmethod
    def claim(db, nonce):
        return db.execute("INSERT OR IGNORE INTO admin_requests VALUES (?)", (nonce,)).rowcount == 1

    def issue(self, label, days, nonce):
        code = "LPO-" + secrets.token_urlsafe(18)
        with self.db() as db:
            if not self.claim(db, nonce):
                return None
            db.execute("INSERT INTO licenses (digest, hint, label, expiry) VALUES (?, ?, ?, ?)",
                       (digest(code), code[-6:], label, epoch() + days * DAY_MS))
        return code

    def manage(self, license_id, action, nonce, days=0):
        with self.db() as db:
            if not self.claim(db, nonce):
                return
            if action == "extend":
                result = db.execute("UPDATE licenses SET expiry = MAX(expiry, ?) + ? WHERE id = ?",
                                    (epoch(), days * DAY_MS, license_id))
            elif action in {"pause", "resume"}:
                result = db.execute("UPDATE licenses SET paused = ? WHERE id = ?",
                                    (action == "pause", license_id))
            else:
                raise ValueError("알 수 없는 작업입니다.")
            if result.rowcount != 1:
                raise ValueError("발급 내역을 찾지 못했습니다.")

    def status(self, code, device):
        with self.db() as db:
            db.execute("BEGIN IMMEDIATE")
            now = epoch()
            row = db.execute("SELECT * FROM licenses WHERE digest = ?", (digest(code),)).fetchone()
            if row is None or row["device"] not in (None, device):
                return {"state": "invalid", "expiry": 0, "serverTime": now}
            state = "paused" if row["paused"] else "expired" if row["expiry"] <= now else "active"
            if state == "active" and row["device"] is None:
                db.execute("UPDATE licenses SET device = ? WHERE id = ?", (device, row["id"]))
            return {"state": state, "expiry": row["expiry"], "serverTime": now}

    def recent(self):
        with self.db() as db:
            return db.execute("SELECT * FROM licenses ORDER BY id DESC").fetchall()


class Server(http.server.ThreadingHTTPServer):
    daemon_threads = True

    def __init__(self, port, store, password):
        self.store = store
        self.credentials = b"Basic " + base64.b64encode(("admin:" + password).encode("utf-8"))
        self.csrf = secrets.token_urlsafe(32)
        super().__init__(("127.0.0.1", port), Handler)


class Handler(http.server.BaseHTTPRequestHandler):
    server_version = "Lotte-License"
    timeout = 10

    def log_message(self, *_):
        pass

    def send(self, status, body, kind="text/plain; charset=utf-8", headers=()):
        encoded = body.encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(encoded)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("Content-Security-Policy",
                         "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'")
        for key, value in headers:
            self.send_header(key, value)
        self.end_headers()
        self.wfile.write(encoded)

    def admin(self):
        provided = self.headers.get("Authorization", "").encode("utf-8")
        if hmac.compare_digest(provided, self.server.credentials):
            return True
        self.send(401, "관리자 로그인이 필요합니다.",
                  headers=(("WWW-Authenticate", 'Basic realm="Lotte License", charset="UTF-8"'),))
        return False

    def do_GET(self):
        if self.path in ("/", "/admin"):
            if self.admin():
                self.page()
        else:
            self.send(404, "찾을 수 없습니다.")

    def do_POST(self):
        if self.path == "/admin" and not self.admin():
            return
        if self.path not in ("/admin", "/v1/license/status"):
            self.send(404, "찾을 수 없습니다.")
            return
        try:
            length = int(self.headers.get("Content-Length", "0"))
            if not 1 <= length <= 4096:
                raise ValueError("입력 크기가 올바르지 않습니다.")
            raw = self.rfile.read(length).decode("utf-8")
            if self.path == "/admin":
                fields = {field: values[0] for field, values in parse_qs(raw, max_num_fields=8).items()}
                self.mutate(fields)
            else:
                fields = json.loads(raw)
                code, device = fields.get("code"), fields.get("device")
                if not isinstance(code, str) or not isinstance(device, str) or not CODE.fullmatch(code) or not DEVICE.fullmatch(device):
                    raise ValueError("코드 또는 기기번호 형식이 올바르지 않습니다.")
                self.send(200, json.dumps(self.server.store.status(code, device)), "application/json")
        except (ValueError, KeyError, AttributeError):
            self.send(400, "입력값을 확인해 주세요.")
        except (sqlite3.Error, TimeoutError):
            self.send(503, "잠시 후 다시 시도해 주세요.")

    def mutate(self, fields):
        if not hmac.compare_digest(fields.get("csrf", "").encode("utf-8"), self.server.csrf.encode("ascii")):
            self.send(403, "페이지를 다시 열어 주세요.")
            return
        action = fields["action"]
        nonce = fields["request"]
        if not REQUEST.fullmatch(nonce):
            raise ValueError("요청 번호를 확인해 주세요.")
        days = 0
        if action in {"issue", "extend"}:
            days = int(fields["days"])
            if not 1 <= days <= 365:
                raise ValueError("사용 기간은 1~365일이어야 합니다.")
        if action == "issue":
            label = fields.get("label", "").strip()
            if not 1 <= len(label) <= 80:
                raise ValueError("별칭 길이를 확인해 주세요.")
            code = self.server.store.issue(label, days, nonce)
            if code is None:
                self.send(303, "", headers=(("Location", "/admin"),))
            else:
                self.page(code=code)
        else:
            self.server.store.manage(int(fields["id"]), action, nonce, days)
            self.send(303, "", headers=(("Location", "/admin"),))

    def page(self, code=None):
        csrf = f'<input type="hidden" name="csrf" value="{self.server.csrf}">'

        def request_field():
            return f'<input type="hidden" name="request" value="{secrets.token_urlsafe(16)}">'

        rows = []
        now = epoch()
        for row in self.server.store.recent():
            expiry = datetime.datetime.fromtimestamp(row["expiry"] / 1000, SEOUL).strftime("%Y-%m-%d %H:%M")
            state = "정지" if row["paused"] else "만료" if row["expiry"] <= now else "사용 가능"
            pause = "resume" if row["paused"] else "pause"
            toggle = "재개" if row["paused"] else "정지"
            pair = "기기 등록됨" if row["device"] else "첫 등록 대기"
            field = f'{csrf}<input type="hidden" name="id" value="{row["id"]}">'
            rows.append(f"""<article><strong>{html.escape(row["label"])}</strong><p>{state} · {pair}
                · 코드 끝 {row["hint"]}<br>만료 {expiry} (한국 시간)</p>
                <form action="/admin" method="post">{field}{request_field()}
                <input type="hidden" name="action" value="extend">
                <label>추가 일수 <input type="number" name="days" min="1" max="365" required value="5"></label>
                <button>기간 추가</button></form>
                <form action="/admin" method="post">{field}{request_field()}
                <button name="action" value="{pause}">{toggle}</button></form></article>""")
        issued = "" if code is None else (
            f'<p role="status">발급 코드 <code>{html.escape(code)}</code></p>'
            '<p>코드는 이 화면에서 한 번만 표시됩니다.</p>')
        self.send(200, f"""<!doctype html><html lang="ko"><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <title>온라인 사용 코드 관리</title>
            <style>
            body{{font:16px system-ui;background:#f7f8fa;color:#152634;margin:0 auto;padding:1rem;max-width:48rem}}
            form{{margin:.6rem 0}}input,button{{font:inherit;padding:.5rem;margin:.15rem;border:1px solid #dde3ea;border-radius:.5rem}}
            input[type=number]{{width:4rem}}button{{background:#152634;color:white;cursor:pointer}}
            article,section{{background:white;border:1px solid #dde3ea;border-radius:1rem;padding:1rem;margin:.65rem 0}}
            code{{overflow-wrap:anywhere}}
            </style><main><h1>온라인 사용 코드 관리</h1><section><h2>코드 발급</h2>
            <form action="/admin" method="post">{csrf}{request_field()}<input type="hidden" name="action" value="issue">
            <label>별칭 <input name="label" maxlength="80" required></label>
            <label>기간 <input name="days" type="number" min="1" max="365" value="5" required>일</label>
            <button>발급</button></form>{issued}</section><h2>발급 내역</h2>
            {''.join(rows) or '<p>발급된 코드가 없습니다.</p>'}</main></html>""", "text/html; charset=utf-8")


def main():
    default_dir = Path(os.environ.get("LOCALAPPDATA", Path.home() / ".local" / "share")) / "LotteDeliveryLicense"
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--database", type=Path, default=default_dir / "licenses.sqlite3")
    args = parser.parse_args()
    password = os.environ.get("LOTTE_LICENSE_ADMIN_PASSWORD") or getpass.getpass("관리자 비밀번호: ")
    if len(password) < 12:
        parser.error("관리자 비밀번호를 12자 이상으로 설정해 주세요.")
    with Server(args.port, Licenses(args.database), password) as server:
        print(f"관리 화면 http://127.0.0.1:{server.server_port}/admin  계정 admin", flush=True)
        server.serve_forever()


if __name__ == "__main__":
    main()
