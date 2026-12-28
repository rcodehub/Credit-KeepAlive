"""Tests for the Android app's API. Run: python3 -m unittest discover tests"""
import hashlib, hmac, os, re, sys, tempfile, unittest
from datetime import date, datetime, timedelta

os.environ["DB_PATH"] = os.path.join(tempfile.mkdtemp(), "cards.db")
os.environ.pop("BASE_URL", None)
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import app as A  # noqa: E402

A._scheduler.shutdown(wait=False)
TODAY = date.today()


def ago(n):
    return (TODAY - timedelta(days=n)).isoformat()


class PhoneApi(unittest.TestCase):
    def setUp(self):
        conn = A.db()
        for t in ("cards", "usage_log", "people", "devices", "pair_codes", "notices"):
            conn.execute(f"DELETE FROM {t}")
        conn.execute("DELETE FROM settings WHERE key IN ('app_home_address','app_public_address','no_owner_via','ntfy_url','topic_mode')")
        conn.commit(); conn.close()
        for b in (A._pair_brake, A._login_brake):
            b.data.clear()
        A.set_setting("password_hash", "x")
        A.set_setting("session_epoch", "e")
        self.web = A.app.test_client()
        with self.web.session_transaction() as s:
            s.update(auth=True, epoch="e", csrf="t")
        self.phone = A.app.test_client()
        self.sent = []
        A.deliver = lambda ntfy, appr, cards, label: (self.sent.append((ntfy, appr, [c["nickname"] for c in cards])), (True, "ok"))[1]

    def post(self, url, **data):
        return self.web.post(url, data={"csrf_token": "t", **data})

    def card(self, name="Gold", owner="", used=None, **kw):
        A.ensure_person(owner)
        v = dict(nickname=name, issuer="Bank", owner=owner, last4="1234", theme="ocean", interval_days=30, notes="",
                 active=1, exact_day=0, last_used=used, auto_charge=0)
        v.update(kw)
        return A.insert_card(v)

    def code(self, remind="*", home="http://192.168.1.50:8686", public="", switch="1"):
        r = self.post("/phones/pair", remind=remind, home=home, public=public, **({"switch_via": switch} if switch else {}))
        m = re.search(r"([A-Z0-9]{4}-[A-Z0-9]{4})</code>", r.get_data(as_text=True))
        return m and m.group(1)

    def pair(self, **kw):
        r = self.phone.post("/api/v1/pair", json={"code": self.code(**kw), "name": "Pixel"})
        self.assertEqual(r.status_code, 200, r.get_data(as_text=True))
        return r.json, {"Authorization": "Bearer " + r.json["key"]}

    def test_every_route_needs_a_key(self):
        cid = self.card()
        for rule in A.app.url_map.iter_rules():
            if not rule.rule.startswith("/api/v1/") or rule.endpoint in A.API_OPEN:
                continue
            url = re.sub(r"<int:\w+>", str(cid), rule.rule).replace("<path:filename>", "x.png")
            for method in rule.methods - {"HEAD", "OPTIONS"}:
                A._pair_brake.data.clear()
                self.assertEqual(self.phone.open(url, method=method, json={}).status_code, 401, (method, url))
        # a web login is not a phone key, and a phone key is not a web login
        A._pair_brake.data.clear()
        self.assertEqual(self.web.get("/api/v1/sync").status_code, 401)
        _, h = self.pair()
        self.assertEqual(self.phone.get("/settings", headers=h).status_code, 302)

    def test_code_works_once_and_expires(self):
        code = self.code()
        self.assertEqual(self.phone.post("/api/v1/pair", json={"code": code.lower()}).status_code, 200)
        self.assertEqual(self.phone.post("/api/v1/pair", json={"code": code}).status_code, 403)
        code = self.code()
        conn = A.db(); conn.execute("UPDATE pair_codes SET expires=1"); conn.commit(); conn.close()
        self.assertEqual(self.phone.post("/api/v1/pair", json={"code": code}).status_code, 403)

    def test_guessing_is_blocked(self):
        good = self.code()
        for _ in range(10):
            self.phone.post("/api/v1/pair", json={"code": "WRONG"})
        self.assertEqual(self.phone.post("/api/v1/pair", json={"code": good}).status_code, 429)

    def test_key_is_not_stored(self):
        d, _ = self.pair()
        conn = A.db(); dump = "\n".join(conn.iterdump()); conn.close()
        self.assertNotIn(d["key"], dump)

    def test_hello_proves_the_server(self):
        d, h = self.pair()
        n = "n" * 24
        r = self.phone.get(f"/api/v1/hello?device={d['device_id']}&nonce={n}").json
        kh = hashlib.sha256(d["key"].encode()).hexdigest()
        self.assertEqual(r["proof"], hmac.new(kh.encode(), n.encode(), "sha256").hexdigest())
        self.post(f"/phones/{d['device_id']}/remove")
        self.assertFalse(self.phone.get(f"/api/v1/hello?device={d['device_id']}&nonce={n}").json["paired"])
        self.assertEqual(self.phone.get("/api/v1/sync", headers=h).status_code, 401)

    def test_addresses(self):
        self.assertIsNone(self.code(home="http://keepalive.example.com"))
        self.assertIsNone(self.code(public="http://keepalive.example.com"))
        self.assertIsNone(self.code(home="", public=""))
        self.assertIsNone(self.code(home="javascript:alert(1)"))
        d, _ = self.pair(public="https://keepalive.example.com/")
        self.assertEqual(d["addresses"], ["http://192.168.1.50:8686", "https://keepalive.example.com"])

    def test_save_addresses_without_a_code(self):
        _, h = self.pair()
        save = lambda public: self.post("/phones/pair", remind="*", home="http://192.168.1.50:8686", public=public, save_only="1")
        self.assertEqual(save("https://new.example.com").status_code, 302)
        for path in ("sync", "notices"):  # a paired phone learns the change either way
            self.assertEqual(self.phone.get("/api/v1/" + path, headers=h).json["addresses"],
                             ["http://192.168.1.50:8686", "https://new.example.com"])
        save("http://plain.example.com")  # refused, and the good one stays
        self.assertEqual(A.get_setting("app_public_address"), "https://new.example.com")
        conn = A.db(); codes = conn.execute("SELECT COUNT(*) FROM pair_codes").fetchone()[0]; conn.close()
        self.assertEqual(codes, 0)

    def test_android_download(self):
        root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
        r = A.android_release()
        data = open(os.path.join(A.ANDROID_DIR, "Credit-KeepAlive.apk"), "rb").read()
        self.assertEqual(r["sha256"], hashlib.sha256(data).hexdigest())
        gradle = open(os.path.join(root, "android", "app", "build.gradle.kts")).read()
        self.assertIn(f"versionCode = {r['code']}\n", gradle, "run android/release.sh after changing the version")
        self.assertIn(f'versionName = "{r["version"]}"', gradle)
        _, h = self.pair()
        self.assertEqual(self.phone.get("/api/v1/app.apk", headers=h).data, data)
        self.assertEqual(self.phone.get("/api/v1/notices", headers=h).json["android"], r)
        self.assertEqual(self.phone.get("/phones/Credit-KeepAlive.apk").status_code, 302)  # login needed
        web = self.web.get("/phones/Credit-KeepAlive.apk")
        self.assertEqual((web.data, web.mimetype), (data, A.APK_TYPE))
        self.assertIn('href="/phones/Credit-KeepAlive.apk"', self.web.get("/").get_data(as_text=True))

    def test_android_url_matches_the_build(self):
        with __import__("unittest.mock").mock.patch.object(A, "APP_VERSION", "2026.12.28-42-051e076"):
            self.assertTrue(A.android_url().endswith("/raw/051e076/android-app/Credit-KeepAlive.apk"))
        with __import__("unittest.mock").mock.patch.object(A, "APP_VERSION", "dev"):
            self.assertIn("/releases/latest/", A.android_url())

    def test_setting_a_date_plans_the_next_one(self):
        """However a use is set, the due date is planned again, counting from that day."""
        _, h = self.pair()
        body = dict(nickname="N", issuer="Bank", owner="", last4="", theme="ocean", interval_days=40, notes="", active=True, exact_day=False, auto_charge=False)
        for how in ("web", "app", "edit"):
            for was, picked in ((60, 3), (5, 20), (38, 0)):
                cid = self.card(f"{how}{was}", used=ago(was), interval_days=40)
                if how == "web":
                    self.assertEqual(self.post(f"/cards/{cid}/used", used_on=ago(picked)).status_code, 302)
                elif how == "app":
                    self.phone.post(f"/api/v1/cards/{cid}/used", json={"used_on": ago(picked), "request_id": str(cid), "replaces": ago(was)}, headers=h)
                else:
                    self.phone.put(f"/api/v1/cards/{cid}", json={**body, "last_used": ago(picked)}, headers=h)
                c = next(x for x in self.phone.get("/api/v1/sync", headers=h).json["cards"] if x["id"] == cid)
                self.assertEqual(c["last_used"], ago(picked))
                self.assertTrue(max(0, 30 - picked) <= c["days"] <= 40 - picked, (how, was, picked, c["days"]))
        self.assertIn("Next due", self.web.get("/").get_data(as_text=True))

    def test_card_upkeep(self):
        _, h = self.pair()
        new = {"nickname": "Venture", "issuer": "Capital One", "owner": "Ann", "last4": "9876", "interval_days": 60,
               "theme": "ember", "active": True, "exact_day": True, "auto_charge": False, "last_used": ago(10), "notes": "hi"}
        r = self.phone.post("/api/v1/cards", json=new, headers=h)
        self.assertEqual(r.status_code, 201)
        c = r.json["card"]
        self.assertEqual({k: c[k] for k in new}, new)
        self.assertEqual(c["next_due"], (TODAY + timedelta(days=50)).isoformat())
        self.assertIn("Ann", self.phone.get("/api/v1/sync", headers=h).json["people"])
        r = self.phone.put(f"/api/v1/cards/{c['id']}", json={**new, "auto_charge": True}, headers=h)
        self.assertEqual(r.json["card"]["status"], "auto")
        for bad in ({"nickname": ""}, {"last4": "123"}, {"last4": "4111111111111111"}, {"interval_days": 0},
                    {"interval_days": "x"}, {"last_used": "soon"}, {"last_used": (TODAY + timedelta(days=1)).isoformat()}):
            self.assertEqual(self.phone.post("/api/v1/cards", json={**new, **bad}, headers=h).status_code, 400, bad)
        self.assertEqual(self.phone.post("/api/v1/cards", data="nope", headers=h).status_code, 400)
        self.phone.delete(f"/api/v1/cards/{c['id']}", headers=h)
        self.assertEqual(self.phone.put(f"/api/v1/cards/{c['id']}", json=new, headers=h).status_code, 404)

    def test_used_twice_and_late(self):
        cid = self.card(used=ago(5)); _, h = self.pair()
        use = lambda day, rid: self.phone.post(f"/api/v1/cards/{cid}/used", json={"used_on": day, "request_id": rid}, headers=h).json["card"]
        self.assertEqual(use(ago(1), "a")["last_used"], ago(1))
        self.assertEqual(use(ago(1), "a")["last_used"], ago(1))
        self.assertEqual(use(ago(3), "b")["last_used"], ago(1))   # older use logged, newer date kept
        e = self.phone.get(f"/api/v1/history?card={cid}", headers=h).json["entries"]
        self.assertEqual([x["used_on"] for x in e], [ago(1), ago(3)])
        self.phone.delete(f"/api/v1/history/{e[0]['id']}", headers=h)
        self.assertEqual(self.phone.get("/api/v1/sync", headers=h).json["cards"][0]["last_used"], ago(3))

    def test_a_picked_date_counts_even_when_earlier(self):
        cid = self.card(used=ago(5)); _, h = self.pair()
        use = lambda day, rid, **kw: self.phone.post(f"/api/v1/cards/{cid}/used", json={"used_on": day, "request_id": rid, **kw}, headers=h).json["card"]
        c = use(ago(20), "a", replaces=ago(5))
        self.assertEqual(c["last_used"], ago(20))
        self.assertTrue(1 <= c["days"] <= 10, c["days"])  # the due date follows it
        self.assertEqual(use(ago(20), "a", replaces=ago(5))["last_used"], ago(20))
        use(ago(1), "b")  # used today-ish on another phone, then an offline phone's older pick arrives
        self.assertEqual(use(ago(9), "c", replaces=ago(20))["last_used"], ago(1))
        for bad in (None, 5, ["x"]):
            self.assertEqual(use(ago(9), f"d{bad}", replaces=bad)["last_used"], ago(1))
        never = self.card("New")
        r = self.phone.post(f"/api/v1/cards/{never}/used", json={"used_on": ago(3), "request_id": "n", "replaces": ""}, headers=h)
        self.assertEqual(r.json["card"]["last_used"], ago(3))

    def test_reminders_choose_app_or_ntfy(self):
        A.set_setting("ntfy_url", "https://ntfy.sh/t")
        self.card("AnnCard", "Ann", ago(40)); self.card("BobCard", "Bob", ago(40)); self.card("Free", "", ago(40))
        d, h = self.pair(remind="Ann")
        s = A.run_check(force=True)
        self.assertEqual((s["sent"], s["failed"], s["skipped"]), (3, 0, 0))
        self.assertEqual(sorted(self.sent[0][2]), ["BobCard", "Free"]); self.assertEqual(len(self.sent), 1)
        n = self.phone.get("/api/v1/notices", headers=h).json["notices"]
        self.assertEqual([x["title"] for x in n], ["Use AnnCard"])
        # stays until acknowledged, then isn't repeated the same day
        self.assertEqual(len(self.phone.get("/api/v1/notices", headers=h).json["notices"]), 1)
        self.phone.post("/api/v1/notices/ack", json={"ids": [n[0]["id"]]}, headers=h)
        self.assertEqual(A.run_check()["due"], 0)
        self.assertEqual(self.phone.get("/api/v1/notices", headers=h).json["notices"], [])

    def test_quiet_phone_falls_back_to_ntfy(self):
        A.set_setting("ntfy_url", "https://ntfy.sh/t")
        self.card("AnnCard", "Ann", ago(40)); self.pair(remind="Ann")
        conn = A.db(); conn.execute("UPDATE devices SET last_seen=?", (ago(5) + "T09:00",)); conn.commit(); conn.close()
        A.run_check(force=True)
        self.assertEqual(self.sent, [("https://ntfy.sh/t", "", ["AnnCard"])])

    def test_email_still_sent_with_app(self):
        A.set_setting("ntfy_url", "https://ntfy.sh/t")
        self.card("AnnCard", "Ann", ago(40))
        conn = A.db(); conn.execute("UPDATE people SET apprise_urls='mailto://x'"); conn.commit(); conn.close()
        self.pair(remind="Ann")
        self.assertEqual(A.run_check(force=True)["sent"], 1)
        self.assertEqual(self.sent, [("", "mailto://x", ["AnnCard"])])

    def test_both(self):
        A.set_setting("ntfy_url", "https://ntfy.sh/t")
        self.card("AnnCard", "Ann", ago(40)); _, h = self.pair(remind="Ann", switch="")
        conn = A.db(); pid = conn.execute("SELECT id FROM people").fetchone()[0]; conn.close()
        self.post("/phones/via", **{f"via_{pid}": "both", "via_none": "app"})
        A.run_check(force=True)
        self.assertEqual(len(self.sent), 1)
        self.assertEqual(len(self.phone.get("/api/v1/notices", headers=h).json["notices"]), 1)
        self.assertEqual(A.get_setting("no_owner_via"), "app")

    def test_used_on_the_web_clears_the_reminder(self):
        cid = self.card("AnnCard", "Ann", ago(40)); _, h = self.pair()
        A.run_check(force=True)
        self.post(f"/cards/{cid}/used")
        r = self.phone.get("/api/v1/notices", headers=h).json
        self.assertEqual((r["notices"], r["due"]), ([], []))

    def test_auto_charge_check_in(self):
        self.card("Netflix", "Ann", ago(5), auto_charge=1); _, h = self.pair()
        A.run_check(force=True)
        self.assertEqual(self.phone.get("/api/v1/notices", headers=h).json["notices"][0]["kind"], "check")

    def test_pages(self):
        self.card(owner="Ann <b>"); self.pair(); self.code()
        for url in ("/phones", "/people", "/history", "/", "/overview", "/cards/new"):
            r = self.web.get(url); self.assertEqual(r.status_code, 200, url)
            self.assertNotIn("Ann <b>", r.get_data(as_text=True))
        self.post("/cards/new", issuer="Bank", card_type="Fixed", interval_days="30", active="1", exact_day="1", last_used=ago(3))
        conn = A.db(); row = conn.execute("SELECT exact_day, due_on FROM cards WHERE nickname='Fixed'").fetchone(); conn.close()
        self.assertEqual((row["exact_day"], row["due_on"]), (1, (TODAY + timedelta(days=27)).isoformat()))


if __name__ == "__main__":
    unittest.main()
