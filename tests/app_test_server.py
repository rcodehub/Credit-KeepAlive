"""A throwaway server for the Android app's tests. Start it, then in android/ run: gradle :app:testDebugUnitTest"""
import os, sys, tempfile
from datetime import date, timedelta

os.environ["DB_PATH"] = os.path.join(tempfile.mkdtemp(), "cards.db")
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import app as A  # noqa: E402
from flask import request  # noqa: E402

PORT = 18686
CARDS = [  # name, issuer, owner, last 4, colour, days since last use, extra
    ("Gold Card", "American Express", "Ann", "1007", "gold", 48, {}),
    ("Sapphire Preferred", "Chase", "Ann", "4417", "ocean", 46, {}),
    ("Double Cash", "Citi", "Ann", "2290", "slate", 6, {"auto_charge": 1, "notes": "Pays for Netflix"}),
    ("it Cash Back", "Discover", "Bob", "8812", "ember", 45, {"exact_day": 1}),
    ("Venture X", "Capital One", "Bob", "3051", "graphite", 3, {"exact_day": 1}),
    ("Autograph", "Wells Fargo", "Bob", "6604", "rose", 90, {"active": 0}),
]


@A.app.post("/api/v1/test-reset")
def _reset():
    """Fresh cards and one new pairing code. Exists only in this test server."""
    conn = A.db()
    for t in ("cards", "usage_log", "devices", "pair_codes", "notices", "people"):
        conn.execute(f"DELETE FROM {t}")
    import time
    conn.execute("INSERT INTO pair_codes VALUES(?,?,?,?)", (A._sha("TESTCODE"), "*", 1, time.time() + 600))
    conn.commit(); conn.close()
    A.set_setting("app_home_address", f"http://127.0.0.1:{PORT}")
    A.set_setting("app_public_address", "")
    for name, issuer, owner, last4, theme, used, extra in CARDS:
        A.ensure_person(owner)
        A.insert_card({"nickname": name, "issuer": issuer, "owner": owner, "last4": last4, "theme": theme, "interval_days": 45,
                       "notes": "", "active": 1, "exact_day": 0, "auto_charge": 0,
                       "last_used": (date.today() - timedelta(days=used)).isoformat(), **extra})
    return "ok"


@A.app.post("/api/v1/test-remind")
def _remind():
    A.run_check(force=True)
    return "ok"


@A.app.post("/api/v1/test-release/<int:code>")
def _release(code):
    """Pretend this server carries another version of the app. 0 = none."""
    import hashlib, json
    A.ANDROID_DIR = tempfile.mkdtemp()
    if code:
        data = b"not a real app " * 1000
        open(os.path.join(A.ANDROID_DIR, "Credit-KeepAlive.apk"), "wb").write(data)
        json.dump({"code": code, "version": "9.9", "size": len(data), "sha256": hashlib.sha256(data).hexdigest()},
                  open(os.path.join(A.ANDROID_DIR, "version.json"), "w"))
    return "ok"


A.API_OPEN |= {"_reset", "_remind", "_release"}
if __name__ == "__main__":
    A.app.run(host="127.0.0.1", port=PORT, threaded=True)
