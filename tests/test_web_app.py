"""The iPhone Home Screen web app: push encryption, setup and reminder routing."""
import json, unittest
from unittest import mock
from urllib.error import HTTPError

import test_phone_api
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.asymmetric.utils import encode_dss_signature

A = test_phone_api.A
W = A.webpush
ago = test_phone_api.ago


def subscription(n=1, host="web.push.apple.com"):
    phone = ec.generate_private_key(ec.SECP256R1())
    return {"endpoint": f"https://{host}/Q{n}", "keys": {"p256dh": W.b64(W._raw(phone.public_key())), "auth": W.b64(b"a" * 16)}}


class Encryption(unittest.TestCase):
    def test_matches_the_example_in_rfc_8291(self):
        got = W.encrypt(b"When I grow up, I want to be a watermelon",
                        "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4", "BTBZMqHH6r4Tts7J_aSIgg",
                        salt=W.unb64("DGv6ra1nlYgDCS1FRnbzlw"), sender=W.load_key("yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw"))
        self.assertEqual(W.b64(got), "DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_"
                                     "yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN")

    def test_signature(self):
        key = W.new_key()
        head = W.authorization("https://web.push.apple.com/abc", key, "https://k.example.com")
        token, public = head[len("vapid t="):].split(", k=")
        signed, _, sig = token.rpartition(".")
        raw = W.unb64(sig)
        W._point(W.unb64(public)).verify(encode_dss_signature(int.from_bytes(raw[:32], "big"), int.from_bytes(raw[32:], "big")),
                                         signed.encode(), ec.ECDSA(hashes.SHA256()))
        self.assertEqual(json.loads(W.unb64(signed.split(".")[1]))["aud"], "https://web.push.apple.com")

    def test_only_real_push_services(self):
        self.assertIsNotNone(W.clean_subscription(subscription()))
        for host in ("192.168.1.1", "localhost", "evil.com", "push.apple.com.evil.com", "xpush.apple.com", "web.push.apple.com:8443", "a@web.push.apple.com"):
            self.assertIsNone(W.clean_subscription(subscription(host=host)), host)
        bad = subscription(); bad["endpoint"] = bad["endpoint"].replace("https", "http")
        self.assertIsNone(W.clean_subscription(bad))
        for junk in (None, [], {}, {"endpoint": 1}, {**subscription(), "keys": {"p256dh": "AAAA", "auth": "AAAA"}}):
            self.assertIsNone(W.clean_subscription(junk))


class WebApp(unittest.TestCase):
    card, post, code, pair = (getattr(test_phone_api.PhoneApi, n) for n in ("card", "post", "code", "pair"))

    def setUp(self):
        test_phone_api.PhoneApi.setUp(self)
        self.pushed, self.fail = [], None

        def send(sub, message, private, contact, topic=None):
            if self.fail:
                raise self.fail
            self.pushed.append((sub["endpoint"], message, topic))
        p = mock.patch.object(W, "send", send); p.start(); self.addCleanup(p.stop)
        A.set_setting("ntfy_url", "https://ntfy.sh/t")

    def web_post(self, **body):
        return self.web.post("/phones/web", json=body, headers={"X-CSRF-Token": "t"})

    def on(self, sub=None, remind="Ann", switch=True):
        r = self.web_post(subscription=sub or subscription(), remind=remind, name="Ann's iPhone", switch_via=switch)
        self.assertEqual((r.status_code, r.json), (200, {"known": True}))

    def devices(self):
        conn = A.db(); rows = conn.execute("SELECT * FROM devices").fetchall(); conn.close(); return rows

    def test_reminder_goes_to_the_iphone_instead_of_ntfy(self):
        cid = self.card("AnnCard", "Ann", ago(40)); self.card("BobCard", "Bob", ago(40)); self.on()
        s = A.run_check(force=True)
        self.assertEqual((s["sent"], s["failed"]), (2, 0))
        (endpoint, m, topic), = self.pushed
        self.assertEqual((m["title"], m["url"], m["due"], topic), ("Use AnnCard", f"/remind/{cid}", 2, f"card-{cid}"))
        self.assertEqual([x[2] for x in self.sent], [["BobCard"]])
        self.assertEqual(A.run_check()["due"], 0)  # not repeated the same day

    def test_falls_back_to_ntfy_when_it_cannot_be_sent(self):
        self.card("AnnCard", "Ann", ago(40)); self.on()
        self.fail = OSError("no internet")
        A.run_check(force=True)
        self.assertEqual([x[2] for x in self.sent], [["AnnCard"]]); self.assertEqual(len(self.devices()), 1)
        self.fail = W.Gone()  # web app deleted from the phone
        A.run_check(force=True)
        self.assertEqual(len(self.sent), 2); self.assertEqual(self.devices(), [])

    def test_several_phones_and_both_kinds(self):
        self.card("AnnCard", "Ann", ago(40)); self.on(subscription(1)); self.on(subscription(2), remind="*")
        _, h = self.pair(remind="Ann")
        A.run_check(force=True)
        self.assertEqual(len(self.pushed), 2); self.assertEqual(self.sent, [])
        self.assertEqual(len(self.phone.get("/api/v1/notices", headers=h).json["notices"]), 1)

    def test_opening_the_app(self):
        self.card(owner="Ann"); one, two = subscription(1), subscription(2)
        self.on(one)
        self.assertEqual(self.web_post(subscription=two, old=one["endpoint"]).json, {"known": True})  # the phone got a new address
        row, = self.devices()
        self.assertIn("/Q2", row["push"]); self.assertEqual((row["remind"], row["name"]), ("Ann", "Ann's iPhone"))
        self.post(f"/phones/{row['id']}/remove")
        self.assertEqual(self.web_post(subscription=two).json, {"known": False})  # removed stays removed
        self.assertEqual(self.devices(), [])

    def test_guards(self):
        r = self.web.post("/phones/web", json={"subscription": subscription(), "remind": "*"})
        self.assertEqual(r.status_code, 400)  # no CSRF token
        c = A.app.test_client()
        self.assertNotEqual(c.post("/phones/web", json={"subscription": subscription(), "remind": "*"}).status_code, 200)
        self.assertEqual(self.web_post(subscription=subscription(host="192.168.1.1"), remind="*").status_code, 400)
        self.assertEqual(self.web_post(subscription=subscription(), remind="Nobody").status_code, 400)
        self.assertEqual(self.devices(), [])
        self.on(remind="*")  # and its row can't be used as an Android key
        self.assertEqual(self.phone.get("/api/v1/sync", headers={"Authorization": "Bearer " + self.devices()[0]["key_hash"]}).status_code, 401)

    def test_test_button(self):
        self.on(remind="*"); d = self.devices()[0]["id"]
        self.post(f"/phones/{d}/test")
        self.assertEqual(self.pushed[0][1]["title"], "Test reminder")
        self.fail = OSError("the push service answered 403")
        self.post(f"/phones/{d}/test")
        self.assertIn("could not be sent", self.web.get("/phones").get_data(as_text=True))

    def test_files_and_pages(self):
        c = A.app.test_client()
        self.assertEqual(c.get("/manifest.webmanifest").json["display"], "standalone")
        for url in ("/sw.js", "/web-app.js", "/app-icon-180.png", "/app-icon-512.png"):
            self.assertEqual(c.get(url).status_code, 200, url)
        self.assertEqual(c.get("/app-icon-9999.png").status_code, 404)
        cid, auto = self.card("AnnCard", "Ann", ago(40)), self.card("Netflix", "Ann", ago(3), auto_charge=1)
        self.assertIn("Mark Used Today", self.web.get(f"/remind/{cid}").get_data(as_text=True))
        self.assertIn("Still Running", self.web.get(f"/remind/{auto}").get_data(as_text=True))
        self.assertEqual(self.web.get("/remind/999").status_code, 302)


class Sending(unittest.TestCase):
    def test_answers(self):
        sub = W.clean_subscription(subscription())
        for code, want in ((410, W.Gone), (404, W.Gone), (403, OSError), (500, OSError)):
            err = HTTPError(sub["endpoint"], code, "x", {}, __import__("io").BytesIO(b'{"reason":"x"}'))
            with mock.patch.object(W._opener, "open", side_effect=err), self.assertRaises(want):
                W.send(sub, {"title": "x"}, W.new_key(), "https://k.example.com")


if __name__ == "__main__":
    unittest.main()
