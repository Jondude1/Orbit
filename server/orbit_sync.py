#!/usr/bin/env python3
"""Orbit's sync service on Nexus.

Keeps the master copy of Orbit's ideas, rooms and things so the Pixel, the
Tab S7+ and Jenna's phone see the same house. Devices reach it over Tailscale
and nothing else; it knows who is asking from Tailscale itself, so no device
holds a password or token. It also reads Home Assistant (read-only, with a
token that stays on Nexus) and turns its areas and devices into rooms and
things.

Python 3.9+ standard library only. See README.md beside this file.
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import re
import sqlite3
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Callable, Optional

TYPES = ("thought", "room", "thing", "note", "topic")
PHYSICAL_KINDS = {"HOUSE", "BUILD", "FIX", "GEAR"}
MEDIA_NAME = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
MAX_MEDIA_BYTES = 40 * 1024 * 1024
MAX_SYNC_BYTES = 20 * 1024 * 1024
BACKUPS_KEPT = 30


def now_ms() -> int:
    return int(time.time() * 1000)


class Person:
    def __init__(self, name: str, role: str):
        self.name = name
        self.role = role

    @property
    def owner(self) -> bool:
        return self.role == "owner"

    def as_json(self) -> dict:
        return {"name": self.name, "role": self.role}


# ---------------------------------------------------------------------------
# Records
# ---------------------------------------------------------------------------

class Store:
    """Every record is a set of fields, each with the time it was last set.
    The newest time wins, field by field, so two devices editing different
    parts of one idea both keep their edits. Deleting is a field too
    ("deleted", a time), so a delete reaches every device and is never lost.
    """

    def __init__(self, path: str):
        self.path = path
        self.lock = threading.Lock()
        self.db = sqlite3.connect(path, check_same_thread=False)
        self.db.execute("PRAGMA journal_mode=WAL")
        self.db.executescript(
            """
            CREATE TABLE IF NOT EXISTS records (
                type TEXT NOT NULL,
                uid TEXT NOT NULL,
                fields TEXT NOT NULL,
                times TEXT NOT NULL,
                seq INTEGER NOT NULL,
                created_by TEXT NOT NULL DEFAULT '',
                PRIMARY KEY (type, uid)
            );
            CREATE INDEX IF NOT EXISTS records_seq ON records(seq);
            CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
            """
        )
        self.db.commit()

    def _seq(self) -> int:
        row = self.db.execute("SELECT value FROM meta WHERE key='seq'").fetchone()
        return int(row[0]) if row else 0

    def _next_seq(self) -> int:
        seq = self._seq() + 1
        self.db.execute("INSERT OR REPLACE INTO meta(key, value) VALUES('seq', ?)", (str(seq),))
        return seq

    def get(self, typ: str, uid: str) -> Optional[dict]:
        row = self.db.execute(
            "SELECT fields, times, seq, created_by FROM records WHERE type=? AND uid=?", (typ, uid)
        ).fetchone()
        if not row:
            return None
        return {"type": typ, "uid": uid, "fields": json.loads(row[0]), "times": json.loads(row[1]),
                "seq": row[2], "createdBy": row[3]}

    def merge(self, typ: str, uid: str, fields: dict, times: dict, created_by: str = "") -> bool:
        """Applies the newer fields. Returns True if anything changed. Call under lock."""
        current = self.get(typ, uid)
        cur_fields = dict(current["fields"]) if current else {}
        cur_times = dict(current["times"]) if current else {}
        changed = False
        for key, value in fields.items():
            t = int(times.get(key, 0) or 0)
            if key not in cur_times or t > int(cur_times[key]) or (
                t == int(cur_times[key]) and json.dumps(value, sort_keys=True) > json.dumps(cur_fields.get(key), sort_keys=True)
            ):
                if cur_fields.get(key) != value or cur_times.get(key) != t:
                    cur_fields[key] = value
                    cur_times[key] = t
                    changed = True
        if not changed:
            return False
        seq = self._next_seq()
        self.db.execute(
            "INSERT OR REPLACE INTO records(type, uid, fields, times, seq, created_by) VALUES(?,?,?,?,?,?)",
            (typ, uid, json.dumps(cur_fields), json.dumps(cur_times), seq,
             current["createdBy"] if current else created_by),
        )
        return True

    def since(self, seq: int, visible: Callable[[dict], bool]) -> tuple[list, int]:
        rows = self.db.execute(
            "SELECT type, uid, fields, times, seq, created_by FROM records WHERE seq > ? ORDER BY seq", (seq,)
        ).fetchall()
        out = []
        for typ, uid, f, t, s, by in rows:
            rec = {"type": typ, "uid": uid, "fields": json.loads(f), "times": json.loads(t)}
            if visible(rec):
                out.append(rec)
        return out, self._seq()

    def backup(self, folder: str, today: Optional[str] = None) -> Optional[str]:
        """Copies the database to backups/orbit-YYYY-MM-DD.db once a day and keeps the last 30."""
        os.makedirs(folder, exist_ok=True)
        today = today or dt.date.today().isoformat()
        target = os.path.join(folder, f"orbit-{today}.db")
        if os.path.exists(target):
            return None
        with self.lock:
            dest = sqlite3.connect(target)
            try:
                self.db.backup(dest)
            finally:
                dest.close()
        old = sorted(n for n in os.listdir(folder) if n.startswith("orbit-") and n.endswith(".db"))
        for name in old[:-BACKUPS_KEPT]:
            os.remove(os.path.join(folder, name))
        return target


def guest_can_see(rec: dict) -> bool:
    """Jenna sees the house side only: rooms, things and House, Build, Fix and Gear ideas. Never Jon's notes."""
    if rec["type"] in ("room", "thing"):
        return True
    if rec["type"] != "thought":
        return False
    return rec["fields"].get("kind") in PHYSICAL_KINDS


# ---------------------------------------------------------------------------
# Sync
# ---------------------------------------------------------------------------

def sync(store: Store, person: Person, request: dict, clock: Callable[[], int] = now_ms) -> dict:
    """Pushes the device's changes, then returns everything newer than its last sync."""
    since = int(request.get("since", 0) or 0)
    accepted, rejected = [], []
    with store.lock:
        for ch in request.get("changes", []) or []:
            typ, uid = ch.get("type"), str(ch.get("uid", ""))
            fields, times = ch.get("fields") or {}, ch.get("times") or {}
            if typ not in TYPES or not uid or not isinstance(fields, dict) or not isinstance(times, dict):
                rejected.append({"type": typ, "uid": uid, "why": "not a record Orbit knows"})
                continue
            if not person.owner:
                why = guest_refusal(store, person, typ, uid)
                if why:
                    rejected.append({"type": typ, "uid": uid, "why": why})
                    continue
                fields = dict(fields)
                times = dict(times)
                # Only bump the time when something is actually corrected, so a
                # device that already says who wrote it doesn't get it echoed back.
                if fields.get("author") != person.name:
                    fields["author"] = person.name
                    times["author"] = clock()
                if fields.get("kind") not in PHYSICAL_KINDS:
                    fields["kind"] = "HOUSE"
                    times["kind"] = clock()
            store.merge(typ, uid, fields, times, created_by=person.name)
            accepted.append({"type": typ, "uid": uid})
        store.db.commit()
        visible = (lambda r: True) if person.owner else guest_can_see
        changes, seq = store.since(since, visible)
    return {"seq": seq, "changes": changes, "accepted": accepted, "rejected": rejected, "you": person.as_json()}


def guest_refusal(store: Store, person: Person, typ: str, uid: str) -> Optional[str]:
    """A guest may add new ideas, and keep editing the ones they added until the owner picks them up."""
    if typ != "thought":
        return "only ideas can be added from this device"
    existing = store.get(typ, uid)
    if existing is None:
        return None
    if existing["createdBy"] == person.name and existing["fields"].get("status") in (None, "INBOX"):
        return None
    return "this idea can only be changed by its owner"


# ---------------------------------------------------------------------------
# Home Assistant (read-only)
# ---------------------------------------------------------------------------

HA_TEMPLATE = """
{%- set ns = namespace(areas=[], devices=[]) -%}
{%- for a in areas() -%}
  {%- set f = floor_id(a) -%}
  {%- set ns.areas = ns.areas + [{"id": a, "name": area_name(a), "floor": (floor_name(f) if f else "")}] -%}
  {%- for d in area_devices(a) -%}
    {%- set ns.devices = ns.devices + [{"id": d, "area": a,
        "name": device_attr(d, "name_by_user") or device_attr(d, "name") or "",
        "model": device_attr(d, "model") or "", "maker": device_attr(d, "manufacturer") or ""}] -%}
  {%- endfor -%}
{%- endfor -%}
{{ {"areas": ns.areas, "devices": ns.devices} | tojson }}
"""

# Home Assistant before 2024.4 has no floors.
HA_TEMPLATE_NO_FLOORS = HA_TEMPLATE.replace(
    '{%- set f = floor_id(a) -%}', '{%- set f = "" -%}'
).replace('(floor_name(f) if f else "")', '""')


def ha_read(url: str, token: str, opener=urllib.request.urlopen) -> dict:
    """Renders a template through Home Assistant's REST API. Rendering changes nothing in the house."""
    last = None
    for template in (HA_TEMPLATE, HA_TEMPLATE_NO_FLOORS):
        req = urllib.request.Request(
            url.rstrip("/") + "/api/template",
            data=json.dumps({"template": template}).encode(),
            headers={"Authorization": f"Bearer {token}", "Content-Type": "application/json"},
            method="POST",
        )
        try:
            with opener(req, timeout=30) as res:
                return json.loads(res.read().decode())
        except urllib.error.HTTPError as e:
            last = e
            if e.code != 400:
                break
    raise last if last else RuntimeError("Home Assistant didn't answer")


def _merge_if_different(store: Store, typ: str, uid: str, fields: dict, t: int) -> bool:
    existing = store.get(typ, uid)
    old = existing["fields"] if existing else {}
    fresh = {k: v for k, v in fields.items() if k not in old or old[k] != v}
    return bool(fresh) and store.merge(typ, uid, fresh, {k: t for k in fresh}, created_by="Home Assistant")


def ha_import(store: Store, data: dict, clock: Callable[[], int] = now_ms) -> dict:
    """Areas become rooms and devices become things. Only Home Assistant's own fields are written;
    notes and anything typed in Orbit are left alone."""
    t = clock()
    rooms = things = 0
    with store.lock:
        for a in data.get("areas", []):
            uid = "ha-area-" + str(a.get("id"))
            fields = {"name": a.get("name") or a.get("id"), "floor": a.get("floor") or "", "haAreaId": a.get("id")}
            existing = store.get("room", uid)
            if existing is None:
                fields.update({"notes": "", "createdAt": t, "deleted": 0})
            if _merge_if_different(store, "room", uid, fields, t):
                rooms += 1
        for d in data.get("devices", []):
            if not d.get("name"):
                continue
            uid = "ha-device-" + str(d.get("id"))
            fields = {"name": d["name"], "model": d.get("model") or "", "maker": d.get("maker") or "",
                      "haDeviceId": d.get("id"), "roomUid": "ha-area-" + str(d.get("area"))}
            existing = store.get("thing", uid)
            if existing is None:
                fields.update({"system": "SMART_HOME", "notes": "", "createdAt": t, "deleted": 0})
            if _merge_if_different(store, "thing", uid, fields, t):
                things += 1
        store.db.commit()
    return {"rooms": rooms, "things": things}


# ---------------------------------------------------------------------------
# Who is asking
# ---------------------------------------------------------------------------

class People:
    """people.json lists who may use Orbit and as what. Each entry matches a
    Tailscale login (jon@example.com) or a device name (jennas-pixel)."""

    def __init__(self, path: str, whois: Optional[Callable[[str], Optional[dict]]] = None):
        self.path = path
        self.whois = whois or tailscale_whois

    def load(self) -> list:
        with open(self.path) as f:
            return json.load(f).get("people", [])

    def identify(self, ip: str) -> Optional[Person]:
        keys = {ip}
        info = self.whois(ip) if ip not in ("127.0.0.1", "::1") else None
        if info:
            login = ((info.get("UserProfile") or {}).get("LoginName") or "").lower()
            node = ((info.get("Node") or {}).get("Name") or "").lower().rstrip(".")
            keys |= {login, node, node.split(".")[0]}
        for p in self.load():
            if any(str(m).lower() in keys for m in p.get("match", [])):
                role = "owner" if p.get("role") == "owner" else "guest"
                return Person(p.get("name") or "Someone", role)
        return None


def tailscale_whois(ip: str) -> Optional[dict]:
    try:
        out = subprocess.run(["tailscale", "whois", "--json", ip], capture_output=True, text=True, timeout=5)
        return json.loads(out.stdout) if out.returncode == 0 else None
    except (OSError, ValueError, subprocess.SubprocessError):
        return None


# ---------------------------------------------------------------------------
# HTTP
# ---------------------------------------------------------------------------

class App:
    def __init__(self, data_dir: str, people: People, ha_url: str = "", ha_token: str = ""):
        self.data_dir = data_dir
        os.makedirs(os.path.join(data_dir, "media"), exist_ok=True)
        self.store = Store(os.path.join(data_dir, "orbit.db"))
        self.people = people
        self.ha_url = ha_url
        self.ha_token = ha_token
        self.ha_reader = ha_read

    def media_path(self, name: str) -> Optional[str]:
        if not MEDIA_NAME.match(name) or ".." in name:
            return None
        return os.path.join(self.data_dir, "media", name)


def make_handler(app: App):
    class Handler(BaseHTTPRequestHandler):
        server_version = "OrbitSync/1"

        def log_message(self, fmt, *args):  # keep journald quiet but useful
            sys.stderr.write("%s %s\n" % (self.address_string(), fmt % args))

        def send_json(self, code: int, body: dict):
            data = json.dumps(body).encode()
            self.send_response(code)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def fail(self, code: int, message: str):
            self.send_json(code, {"error": {"message": message}})

        def person(self) -> Optional[Person]:
            p = app.people.identify(self.client_address[0])
            if p is None:
                self.fail(403, "This device isn't on Orbit's list on Nexus yet.")
            return p

        def body(self, limit: int) -> Optional[bytes]:
            length = int(self.headers.get("Content-Length") or 0)
            if length > limit:
                self.fail(413, "That's too big to send.")
                return None
            return self.rfile.read(length) if length else b""

        def do_GET(self):
            if self.path == "/orbit/health":
                return self.send_json(200, {"ok": True})
            p = self.person()
            if p is None:
                return
            if self.path == "/orbit/me":
                return self.send_json(200, p.as_json())
            if self.path.startswith("/orbit/media/"):
                path = app.media_path(self.path[len("/orbit/media/"):])
                if path is None or not os.path.exists(path):
                    return self.fail(404, "No such photo.")
                with open(path, "rb") as f:
                    data = f.read()
                self.send_response(200)
                self.send_header("Content-Type", "application/octet-stream")
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)
                return
            self.fail(404, "Unknown address.")

        def do_HEAD(self):
            p = app.people.identify(self.client_address[0])
            path = app.media_path(self.path[len("/orbit/media/"):]) if self.path.startswith("/orbit/media/") else None
            code = 403 if p is None else (200 if path and os.path.exists(path) else 404)
            self.send_response(code)
            self.send_header("Content-Length", "0")
            self.end_headers()

        def do_PUT(self):
            p = self.person()
            if p is None:
                return
            if not self.path.startswith("/orbit/media/"):
                return self.fail(404, "Unknown address.")
            path = app.media_path(self.path[len("/orbit/media/"):])
            if path is None:
                return self.fail(400, "That photo name isn't allowed.")
            data = self.body(MAX_MEDIA_BYTES)
            if data is None:
                return
            if not os.path.exists(path):  # names are unique, so a file never changes once stored
                tmp = path + ".part"
                with open(tmp, "wb") as f:
                    f.write(data)
                os.replace(tmp, path)
            self.send_json(200, {"ok": True})

        def do_POST(self):
            p = self.person()
            if p is None:
                return
            if self.path == "/orbit/sync":
                raw = self.body(MAX_SYNC_BYTES)
                if raw is None:
                    return
                try:
                    req = json.loads(raw or b"{}")
                except ValueError:
                    return self.fail(400, "That wasn't readable JSON.")
                result = sync(app.store, p, req)
                try:
                    app.store.backup(os.path.join(app.data_dir, "backups"))
                except OSError as e:
                    sys.stderr.write(f"backup failed: {e}\n")
                return self.send_json(200, result)
            if self.path == "/orbit/ha/refresh":
                if not p.owner:
                    return self.fail(403, "Only the house's owner can refresh from Home Assistant.")
                if not app.ha_url or not app.ha_token:
                    return self.fail(503, "Home Assistant isn't set up on Nexus yet.")
                try:
                    data = app.ha_reader(app.ha_url, app.ha_token)
                except Exception as e:  # noqa: BLE001 - reported to the person in plain words
                    return self.fail(502, f"Couldn't read Home Assistant: {e}")
                return self.send_json(200, ha_import(app.store, data))
            self.fail(404, "Unknown address.")

    return Handler


def main(argv=None):
    ap = argparse.ArgumentParser(description="Orbit sync service")
    ap.add_argument("--data", default=os.environ.get("ORBIT_DATA", os.path.expanduser("~/orbit-sync")))
    ap.add_argument("--host", default=os.environ.get("ORBIT_HOST", "0.0.0.0"))
    ap.add_argument("--port", type=int, default=int(os.environ.get("ORBIT_PORT", "8766")))
    args = ap.parse_args(argv)
    people = People(os.path.join(args.data, "people.json"))
    app = App(args.data, people, os.environ.get("HA_URL", ""), os.environ.get("HA_TOKEN", ""))
    server = ThreadingHTTPServer((args.host, args.port), make_handler(app))
    print(f"Orbit sync on {args.host}:{args.port}, data in {args.data}", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
