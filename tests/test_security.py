"""What a stranger on the internet can and can't do. Run: python3 -m unittest discover tests"""
import unittest
import test_phone_api

A = test_phone_api.A


class Security(unittest.TestCase):
    card, post, code, pair = (getattr(test_phone_api.PhoneApi, n) for n in ("card", "post", "code", "pair"))

    def setUp(self):
        test_phone_api.PhoneApi.setUp(self)
        A.set_setting("password_hash", A.generate_password_hash("right password"))
        A._outside_brake.data.clear()
        self.addCleanup(setattr, A, "TRUST_PROXY", A.TRUST_PROXY)
        A.TRUST_PROXY = True

    def guess(self, pw="wrong", **headers):
        c = A.app.test_client()
        with c.session_transaction() as s:
            s["csrf"] = "t"
        r = c.post("/login", data={"csrf_token": "t", "password": pw}, headers={k.replace("_", "-"): v for k, v in headers.items()})
        return "in" if r.status_code == 302 else "locked" if b"Too many attempts" in r.data else "wrong"

    def test_lockout_ignores_faked_addresses(self):
        for make in (lambda i: {"X_Forwarded_For": f"8.8.4.{i}, 45.33.32.1"},
                     lambda i: {"X_Forwarded_For": "45.33.32.2", "CF_Connecting_IP": f"8.8.4.{i}"},
                     lambda i: {"X_Forwarded_For": f"8.8.4.{i}, 45.33.32.3, 172.68.1.{i}, 192.168.1.9"},  # through Cloudflare and a home proxy
                     lambda i: {"X_Forwarded_For": f"2600:3c00:1:2::{i}"}):
            got = [self.guess(**make(i)) for i in range(1, 8)]
            self.assertEqual(got, ["wrong"] * 5 + ["locked"] * 2, make(1))

    def test_one_visitor_does_not_lock_out_another(self):
        for _ in range(6):
            self.guess(X_Forwarded_For="45.33.32.1")
        self.assertEqual(self.guess("right password", X_Forwarded_For="45.33.32.9"), "in")

    def test_spread_out_guessing_pauses_outside_logins_only(self):
        for i in range(50):
            self.guess(X_Forwarded_For=f"45.40.{i}.1")
        self.assertEqual(self.guess("right password", X_Forwarded_For="45.41.0.1"), "locked")
        self.assertEqual(self.guess("right password", X_Forwarded_For="192.168.1.5"), "in")

    def test_tailscale_is_never_treated_as_outside(self):
        for i in range(50):  # strangers have used up the outside guesses
            self.guess(X_Forwarded_For=f"45.40.{i}.1")
        serve = {"X_Forwarded_For": "100.101.1.2", "X_Forwarded_Proto": "https"}  # Tailscale Serve or TSDProxy
        self.assertEqual(self.guess("right password", **serve), "in")
        for peer in ("100.101.1.2", "fd7a:115c:a1e0::5", "127.0.0.1", "172.17.0.1"):  # straight to the container
            c = A.app.test_client()
            with c.session_transaction() as s:
                s["csrf"] = "t"
            r = c.post("/login", data={"csrf_token": "t", "password": "right password"}, environ_overrides={"REMOTE_ADDR": peer})
            self.assertEqual(r.status_code, 302, peer)
        for _ in range(6):
            self.guess(X_Forwarded_For="fd7a:115c:a1e0::5")
        self.assertEqual(self.guess("right password", X_Forwarded_For="fd7a:115c:a1e0::6"), "in")
        for home in ("http://100.101.1.2:8686", "http://tower:8686", "http://tower.tail1234.ts.net:8686", "https://keepalive.tail1234.ts.net"):
            self.assertTrue(self.code(home=home), home)
        for home in ("http://tower.ts.net.example.com", "http://fakets.net"):
            self.assertIsNone(self.code(home=home), home)

    def test_bad_keys_do_not_lock_out_a_paired_phone(self):
        A.TRUST_PROXY = False
        _, h = self.pair()
        for _ in range(12):
            r = self.phone.get("/api/v1/notices", headers={"Authorization": "Bearer nope"})
        self.assertEqual(r.status_code, 429)
        self.assertEqual(self.phone.get("/api/v1/notices", headers=h).status_code, 200)

    def test_strangers_cannot_send_big_bodies(self):
        big = b"x" * 20000
        for url in ("/login", "/cards/new", "/settings/restore", "/used/1/x"):
            self.assertEqual(A.app.test_client().post(url, data=big, content_type="application/x-www-form-urlencoded").status_code, 413, url)
        self.assertNotEqual(self.web.post("/cards/new", data={"csrf_token": "t", "notes": "x" * 20000}).status_code, 413)

    def test_setup_only_from_home(self):
        conn = A.db(); conn.execute("DELETE FROM settings WHERE key='password_hash'"); conn.commit(); conn.close()
        for trust in (True, False):
            A.TRUST_PROXY = trust
            self.assertEqual(A.app.test_client().get("/setup", headers={"X-Forwarded-For": "45.33.32.1"}).status_code, 403)
            self.assertEqual(A.app.test_client().get("/setup").status_code, 200)

    def test_headers(self):
        r = A.app.test_client().get("/login", headers={"X-Forwarded-Proto": "https"})
        self.assertIn("Secure", r.headers["Set-Cookie"]); self.assertIn("Strict-Transport-Security", r.headers)
        r = A.app.test_client().get("/login")
        self.assertNotIn("Secure", r.headers["Set-Cookie"]); self.assertNotIn("Strict-Transport-Security", r.headers)
        self.assertEqual(r.headers["Cache-Control"], "private, no-store")

    def test_every_page_needs_a_login(self):
        for rule in A.app.url_map.iter_rules():
            if rule.endpoint in A.PUBLIC_ENDPOINTS or rule.rule.startswith("/api/v1/") or "GET" not in rule.methods:
                continue
            url = rule.rule
            for a in rule.arguments:
                url = __import__("re").sub(r"<[^>]*\b%s>" % a, "1", url)
            r = A.app.test_client().get(url)
            self.assertEqual((r.status_code, "/login" in r.headers.get("Location", "")), (302, True), url)


if __name__ == "__main__":
    unittest.main()
