import json
import os
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer

import orbit_sync as o

OWNER = o.Person("Jon", "owner")
GUEST = o.Person("Jenna", "guest")


def change(typ, uid, t, **fields):
    return {"type": typ, "uid": uid, "fields": fields, "times": {k: t for k in fields}}


class StoreTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.store = o.Store(os.path.join(self.dir, "orbit.db"))

    def test_newest_edit_wins_field_by_field(self):
        o.sync(self.store, OWNER, {"changes": [change("thought", "a", 100, text="Shelf", notes="old", kind="BUILD")]})
        # The tablet changed the notes later; the phone changed the text even later.
        o.sync(self.store, OWNER, {"changes": [change("thought", "a", 200, notes="from tablet")]})
        o.sync(self.store, OWNER, {"changes": [change("thought", "a", 300, text="Garage shelf")]})
        # A stale edit to the notes loses.
        o.sync(self.store, OWNER, {"changes": [change("thought", "a", 150, notes="stale")]})
        rec = self.store.get("thought", "a")
        self.assertEqual(rec["fields"], {"text": "Garage shelf", "notes": "from tablet", "kind": "BUILD"})

    def test_pull_returns_only_what_is_new(self):
        first = o.sync(self.store, OWNER, {"changes": [change("room", "r1", 1, name="Living room")]})
        self.assertEqual(1, first["seq"])
        again = o.sync(self.store, OWNER, {"since": first["seq"]})
        self.assertEqual([], again["changes"])
        o.sync(self.store, OWNER, {"changes": [change("room", "r1", 2, name="Family room")]})
        later = o.sync(self.store, OWNER, {"since": first["seq"]})
        self.assertEqual(["Family room"], [c["fields"]["name"] for c in later["changes"]])

    def test_same_change_twice_is_not_news(self):
        o.sync(self.store, OWNER, {"changes": [change("room", "r1", 1, name="Den")]})
        seq = self.store._seq()
        o.sync(self.store, OWNER, {"changes": [change("room", "r1", 1, name="Den")]})
        self.assertEqual(seq, self.store._seq())

    def test_delete_travels_as_a_field(self):
        o.sync(self.store, OWNER, {"changes": [change("thought", "a", 1, text="x", deleted=0)]})
        o.sync(self.store, OWNER, {"changes": [change("thought", "a", 5, deleted=5)]})
        out = o.sync(self.store, OWNER, {"since": 0})
        self.assertEqual(5, out["changes"][0]["fields"]["deleted"])

    def test_unknown_types_are_refused(self):
        out = o.sync(self.store, OWNER, {"changes": [{"type": "lock", "uid": "front", "fields": {"open": True}, "times": {}}]})
        self.assertEqual(1, len(out["rejected"]))
        self.assertIsNone(self.store.get("lock", "front"))

    def test_guest_sees_only_the_house_side(self):
        o.sync(self.store, OWNER, {"changes": [
            change("thought", "app", 1, text="App idea", kind="APP"),
            change("thought", "fix", 1, text="Fix the gate", kind="FIX"),
            change("room", "r1", 1, name="Kitchen"),
            change("thing", "t1", 1, name="Fridge"),
        ]})
        out = o.sync(self.store, GUEST, {"since": 0})
        self.assertEqual({"fix", "r1", "t1"}, {c["uid"] for c in out["changes"]})
        self.assertEqual("guest", out["you"]["role"])

    def test_notes_and_topics_sync_for_the_owner_only(self):
        out = o.sync(self.store, OWNER, {"changes": [
            change("topic", "auto-n1", 1, name="Garage & shelf", nameFrom="AUTO", deleted=0),
            change("note", "n1", 1, text="Garage shelf needs brackets", topicUid="auto-n1", deleted=0),
        ]})
        self.assertEqual(2, len(out["accepted"]))
        self.assertEqual([], out["rejected"])
        self.assertEqual("Garage shelf needs brackets", self.store.get("note", "n1")["fields"]["text"])
        # Jenna's devices never see Jon's notes or topics, and can't write them.
        seen = o.sync(self.store, GUEST, {"since": 0, "changes": [change("note", "n2", 5, text="Hers")]})
        self.assertEqual([], [c for c in seen["changes"] if c["type"] in ("note", "topic")])
        self.assertEqual(["n2"], [r["uid"] for r in seen["rejected"]])
        self.assertIsNone(self.store.get("note", "n2"))

    def test_guest_can_add_ideas_but_not_change_others(self):
        o.sync(self.store, OWNER, {"changes": [change("thought", "jons", 1, text="Mine", kind="HOUSE", status="INBOX")]})
        out = o.sync(self.store, GUEST, {"changes": [
            change("thought", "hers", 10, text="Paint the hall", kind="APP", status="INBOX"),
            change("thought", "jons", 20, text="Changed"),
            change("room", "r9", 20, name="Her room"),
        ]}, clock=lambda: 50)
        self.assertEqual([{"type": "thought", "uid": "hers"}], out["accepted"])
        self.assertEqual({"jons", "r9"}, {r["uid"] for r in out["rejected"]})
        hers = self.store.get("thought", "hers")
        self.assertEqual("Jenna", hers["fields"]["author"])
        self.assertEqual("HOUSE", hers["fields"]["kind"])
        self.assertEqual("Mine", self.store.get("thought", "jons")["fields"]["text"])

        # She can fix a typo in her own new idea, but not once Jon has picked it up.
        o.sync(self.store, GUEST, {"changes": [change("thought", "hers", 60, text="Paint the hallway")]}, clock=lambda: 61)
        self.assertEqual("Paint the hallway", self.store.get("thought", "hers")["fields"]["text"])
        o.sync(self.store, OWNER, {"changes": [change("thought", "hers", 70, status="ORBITING")]})
        out = o.sync(self.store, GUEST, {"changes": [change("thought", "hers", 80, text="Nope")]})
        self.assertEqual(1, len(out["rejected"]))

    def test_guest_device_that_names_her_gets_no_echo(self):
        # Her phone already says she wrote it, so Nexus keeps her times and nothing bounces back.
        o.sync(self.store, GUEST, {"changes": [change("thought", "h2", 10, text="Shelf", kind="HOUSE", author="Jenna")]},
               clock=lambda: 99)
        self.assertEqual(10, self.store.get("thought", "h2")["times"]["author"])

    def test_daily_backup_keeps_thirty(self):
        folder = os.path.join(self.dir, "backups")
        o.sync(self.store, OWNER, {"changes": [change("room", "r1", 1, name="Den")]})
        for day in range(1, 35):
            self.store.backup(folder, today=f"2026-01-{day:02d}")
        self.assertIsNone(self.store.backup(folder, today="2026-01-34"))
        names = sorted(os.listdir(folder))
        self.assertEqual(30, len(names))
        self.assertEqual("orbit-2026-01-05.db", names[0])


class HomeAssistantTest(unittest.TestCase):
    def setUp(self):
        self.store = o.Store(os.path.join(tempfile.mkdtemp(), "orbit.db"))

    def test_areas_become_rooms_and_devices_become_things(self):
        data = {"areas": [{"id": "living_room", "name": "Living Room", "floor": "Ground"}],
                "devices": [{"id": "d1", "area": "living_room", "name": "Hue lamp", "model": "LCA001", "maker": "Signify"},
                            {"id": "d2", "area": "living_room", "name": ""}]}
        self.assertEqual({"rooms": 1, "things": 1}, o.ha_import(self.store, data, clock=lambda: 100))
        room = self.store.get("room", "ha-area-living_room")["fields"]
        self.assertEqual("Living Room", room["name"])
        self.assertEqual("Ground", room["floor"])
        thing = self.store.get("thing", "ha-device-d1")["fields"]
        self.assertEqual("ha-area-living_room", thing["roomUid"])
        self.assertEqual("SMART_HOME", thing["system"])

        # Notes typed in Orbit survive the next refresh, and nothing changed means nothing new.
        o.sync(self.store, OWNER, {"changes": [change("room", "ha-area-living_room", 200, notes="Couch faces TV")]})
        self.assertEqual({"rooms": 0, "things": 0}, o.ha_import(self.store, data, clock=lambda: 300))
        self.assertEqual("Couch faces TV", self.store.get("room", "ha-area-living_room")["fields"]["notes"])

    def test_reading_uses_a_template_and_falls_back_without_floors(self):
        sent = []

        class Res:
            def __init__(self, body):
                self.body = body

            def __enter__(self):
                return self

            def __exit__(self, *a):
                return False

            def read(self):
                return self.body

        def opener(req, timeout):
            body = json.loads(req.data)
            sent.append((req.full_url, req.get_method(), req.headers.get("Authorization"), body["template"]))
            if len(sent) == 1:
                raise urllib.error.HTTPError(req.full_url, 400, "floor_id undefined", {}, None)
            return Res(b'{"areas": [], "devices": []}')

        self.assertEqual({"areas": [], "devices": []}, o.ha_read("http://ha:8123/", "tok", opener=opener))
        self.assertEqual("http://ha:8123/api/template", sent[0][0])
        self.assertEqual("POST", sent[0][1])
        self.assertEqual("Bearer tok", sent[0][2])
        self.assertIn("floor_id", sent[0][3])
        self.assertNotIn("floor_id", sent[1][3])


class PeopleTest(unittest.TestCase):
    def test_matches_login_or_device_name(self):
        path = os.path.join(tempfile.mkdtemp(), "people.json")
        with open(path, "w") as f:
            json.dump({"people": [
                {"name": "Jon", "role": "owner", "match": ["jon@example.com"]},
                {"name": "Jenna", "role": "guest", "match": ["jennas-pixel"]},
            ]}, f)
        info = {
            "100.1.1.1": {"UserProfile": {"LoginName": "Jon@example.com"}, "Node": {"Name": "pixel-9.tail.ts.net."}},
            "100.1.1.2": {"UserProfile": {"LoginName": "shared@example.com"}, "Node": {"Name": "jennas-pixel.tail.ts.net."}},
        }
        people = o.People(path, whois=info.get)
        self.assertEqual(("Jon", "owner"), (people.identify("100.1.1.1").name, people.identify("100.1.1.1").role))
        self.assertEqual("guest", people.identify("100.1.1.2").role)
        self.assertIsNone(people.identify("100.9.9.9"))


class HttpTest(unittest.TestCase):
    """Runs the real server on a free port, as the app would talk to it."""

    def setUp(self):
        self.dir = tempfile.mkdtemp()
        with open(os.path.join(self.dir, "people.json"), "w") as f:
            json.dump({"people": [{"name": "Jon", "role": "owner", "match": ["127.0.0.1"]}]}, f)
        self.app = o.App(self.dir, o.People(os.path.join(self.dir, "people.json"), whois=lambda ip: None))
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), o.make_handler(self.app))
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.base = f"http://127.0.0.1:{self.server.server_address[1]}"

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()

    def call(self, method, path, body=None, raw=None):
        data = raw if raw is not None else (json.dumps(body).encode() if body is not None else None)
        req = urllib.request.Request(self.base + path, data=data, method=method)
        try:
            with urllib.request.urlopen(req, timeout=10) as res:
                return res.status, res.read()
        except urllib.error.HTTPError as e:
            return e.code, e.read()

    def test_round_trip(self):
        code, body = self.call("GET", "/orbit/me")
        self.assertEqual((200, {"name": "Jon", "role": "owner"}), (code, json.loads(body)))
        code, body = self.call("POST", "/orbit/sync", {"since": 0, "changes": [change("room", "r1", 1, name="Den")]})
        self.assertEqual(200, code)
        self.assertEqual("Den", json.loads(body)["changes"][0]["fields"]["name"])
        self.assertTrue(os.listdir(os.path.join(self.dir, "backups")))

    def test_photos(self):
        self.assertEqual(404, self.call("HEAD", "/orbit/media/p1.jpg")[0])
        self.assertEqual(200, self.call("PUT", "/orbit/media/p1.jpg", raw=b"\xff\xd8jpeg")[0])
        self.assertEqual(200, self.call("HEAD", "/orbit/media/p1.jpg")[0])
        self.assertEqual((200, b"\xff\xd8jpeg"), self.call("GET", "/orbit/media/p1.jpg"))
        self.assertEqual(400, self.call("PUT", "/orbit/media/..%2Fescape", raw=b"x")[0])
        self.assertEqual(404, self.call("GET", "/orbit/media/../orbit.db")[0])

    def test_strangers_are_turned_away(self):
        with open(os.path.join(self.dir, "people.json"), "w") as f:
            json.dump({"people": []}, f)
        code, body = self.call("GET", "/orbit/me")
        self.assertEqual(403, code)
        self.assertIn("isn't on Orbit's list", json.loads(body)["error"]["message"])
        self.assertEqual(200, self.call("GET", "/orbit/health")[0])

    def test_home_assistant_needs_setting_up(self):
        code, body = self.call("POST", "/orbit/ha/refresh", {})
        self.assertEqual(503, code)


if __name__ == "__main__":
    unittest.main()
